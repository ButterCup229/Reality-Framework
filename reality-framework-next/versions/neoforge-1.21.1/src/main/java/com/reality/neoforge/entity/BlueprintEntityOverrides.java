package com.reality.neoforge.entity;

import com.reality.common.creator.content.EntityAuthoringSourceStore;
import com.reality.common.creator.content.EntityInstanceOverrideStore;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.variable.VariableDefinition;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.item.blueprint.BlueprintBlockOverrides;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** World-owned authored configuration keyed by the original native entity UUID. A dimension
 * is an editor's loaded-target check, never part of the durable override identity. */
public final class BlueprintEntityOverrides {
    public record Snapshot(EntityInstanceOverrideStore.Locator locator, String dimension,
            long revision, String effectiveHash, String mode, EntityBlueprint template,
            EntityBlueprint effective, String warning) {
        public Snapshot(EntityInstanceOverrideStore.Locator locator, String dimension, long revision,
                String effectiveHash, String mode, EntityBlueprint template, EntityBlueprint effective) {
            this(locator, dimension, revision, effectiveHash, mode, template, effective, "");
        }
    }

    private record PreparedChange(LivingEntity entity, Snapshot accepted) {}
    private static MinecraftServer server;
    private static EntityInstanceOverrideStore store;

    private BlueprintEntityOverrides() {}

    public static void start(MinecraftServer current, Path data) throws IOException {
        stop();
        store = new EntityInstanceOverrideStore(data);
        server = current;
    }

    public static void stop() { server = null; store = null; }

    private static void ready(MinecraftServer current) {
        if (server != current || store == null)
            throw new IllegalStateException("实体实例覆盖库未就绪；禁止静默退回模板");
    }

    public static EntityInstanceOverrideStore.Locator locator(LivingEntity entity) {
        var template = BlueprintEntityRuntime.templateId(entity);
        if (template == null) throw new IllegalStateException("此生物没有可编辑的唯一内容模板");
        return new EntityInstanceOverrideStore.Locator(entity.getUUID(), template);
    }

    /** No entity/chunk lookup or holder initialization. Durable waits also use this after death. */
    public static Optional<EntityBlueprint> resolve(MinecraftServer current, UUID instance, UUID template) {
        if(!CreatorWorkbenchService.contentActive(current,template))return Optional.empty();
        if (server != current || store == null) return Optional.empty();
        return resolveStored(store, instance, template, () -> CreatorWorkbenchService.findEntity(current, template));
    }

    /** Pure resolver seam: an unavailable/corrupt store never becomes a template fallback. */
    static Optional<EntityBlueprint> resolveStored(EntityInstanceOverrideStore current, UUID instance,
            UUID template, Supplier<Optional<EntityBlueprint>> inherited) {
        if (current == null) return Optional.empty();
        var row = current.find(new EntityInstanceOverrideStore.Locator(instance, template)).orElse(null);
        if (row != null && row.overridden()) return Optional.of(row.definition());
        return inherited.get();
    }

    public static Set<VisualAssetReference> visualAssets() { return store == null ? Set.of() : store.visualAssets(); }

    public static Snapshot readLoaded(ServerPlayer actor, String dimension, UUID instance) {
        authorize(actor);
        return snapshot(loadedEntity(actor, dimension, instance));
    }

    private static Snapshot snapshot(LivingEntity entity) {
        var target = locator(entity);
        var inherited = CreatorWorkbenchService.findEntity(server, target.template()).orElse(null);
        var row = store.find(target).orElse(null);
        var effective = row != null && row.overridden() ? row.definition() : inherited;
        if (effective == null) throw new IllegalStateException("原生物模板不存在，未猜测或重建配置");
        return new Snapshot(target, entity.level().dimension().location().toString(), row == null ? 0 : row.revision(),
                fingerprint(effective), row != null && row.overridden() ? "override" : "inherited", inherited, effective);
    }

    /** Candidate variable definitions are validated, never imported or granted by a preflight. */
    public static void validateApply(ServerPlayer actor, EntityInstanceOverrideStore.Locator target,
            String dimension, long expectedRevision, String expectedHash, EntityBlueprint effective,
            List<VariableDefinition> definitions) throws IOException {
        prepareChange(actor, target, dimension, expectedRevision, expectedHash, Objects.requireNonNull(effective), definitions);
    }

    public static Snapshot apply(ServerPlayer actor, EntityInstanceOverrideStore.Locator target,
            String dimension, long expectedRevision, String expectedHash, EntityBlueprint effective) throws IOException {
        return change(actor, target, dimension, expectedRevision, expectedHash, Objects.requireNonNull(effective));
    }

    public static Snapshot restore(ServerPlayer actor, EntityInstanceOverrideStore.Locator target,
            String dimension, long expectedRevision, String expectedHash) throws IOException {
        return change(actor, target, dimension, expectedRevision, expectedHash, null);
    }

    private static PreparedChange prepareChange(ServerPlayer actor, EntityInstanceOverrideStore.Locator target,
            String dimension, long expectedRevision, String expectedHash, EntityBlueprint replacement,
            List<VariableDefinition> definitions) throws IOException {
        authorize(actor);
        Objects.requireNonNull(target);
        var entity = loadedEntity(actor, dimension, target.instance());
        if (!locator(entity).equals(target))
            throw new IllegalStateException("原实体的模板身份已改变，拒绝修改另一个对象");
        var before = snapshot(entity);
        if (before.revision() != expectedRevision || !before.effectiveHash().equals(expectedHash))
            throw new IllegalStateException("实体实例或继承模板已变化，请重新读取后编辑");
        var next = replacement == null ? before.template() : replacement;
        if (next == null) throw new IllegalStateException("继承的生物模板不存在，原覆盖保留");
        if (!next.id().equals(target.template()))
            throw new IllegalArgumentException("独立配置必须保留原生物模板 ID");
        CreatorWorkbenchService.validateExternalEntityDefinition(actor, next, definitions);
        var assets = new HashSet<>(store.visualAssetsAfter(target.instance(), replacement));
        assets.addAll(CreatorWorkbenchService.templateVisualAssets());
        assets.addAll(BlueprintBlockOverrides.visualAssets());
        assets.addAll(com.reality.neoforge.item.blueprint.BlueprintItemOverrides.visualAssets());
        com.reality.common.creator.assets.VisualAssetBudget.validateVisualAssetReferences(assets);
        store.validateReplace(target, expectedRevision, replacement);
        // Construct the receipt before the durable commit. None of the above touches native
        // health, variables, timers, combinations, waits, tags, UUID or the public template.
        var accepted = new Snapshot(target, before.dimension(), Math.addExact(expectedRevision, 1),
                fingerprint(next), replacement == null ? "inherited" : "override", before.template(), next);
        return new PreparedChange(entity, accepted);
    }

    private static Snapshot change(ServerPlayer actor, EntityInstanceOverrideStore.Locator target,
            String dimension, long expectedRevision, String expectedHash, EntityBlueprint replacement) throws IOException {
        var prepared = prepareChange(actor, target, dimension, expectedRevision, expectedHash, replacement, List.of());
        store.replace(target, expectedRevision, replacement);
        // Reuse the real body and progress. Existing runtime selection notices the immutable
        // definition change; never clear the global event/timer/combination registrations.
        return refreshCommitted(prepared.accepted(), () -> {
            BlueprintEntityBody.sync(prepared.entity());
            EntityProjectionTracker.definitionChanged(prepared.entity());
        }, failure -> RealityMod.LOGGER.error(
                "Entity instance configuration committed at revision {}; refresh failed. Do not replay the edit: {}",
                prepared.accepted().revision(), target, failure));
    }

    static Snapshot refreshCommitted(Snapshot accepted, Runnable refresh, Consumer<RuntimeException> diagnostic) {
        try { refresh.run(); return accepted; }
        catch (RuntimeException failure) {
            try { diagnostic.accept(failure); }
            catch (RuntimeException loggingFailure) { if (loggingFailure != failure) failure.addSuppressed(loggingFailure); }
            return new Snapshot(accepted.locator(), accepted.dimension(), accepted.revision(), accepted.effectiveHash(),
                    accepted.mode(), accepted.template(), accepted.effective(),
                    "配置已保存，但实体或客户端刷新失败；请重新追踪该实体或重连查看，勿重复提交。详情见服务端日志。");
        }
    }

    private static void authorize(ServerPlayer actor) {
        Objects.requireNonNull(actor);
        if (!actor.hasPermissions(2)) throw new IllegalStateException("需要创作权限");
        ready(actor.getServer());
    }

    private static LivingEntity loadedEntity(ServerPlayer actor, String dimension, UUID instance) {
        var id = dimension == null ? null : ResourceLocation.tryParse(dimension);
        if (id == null) throw new IllegalArgumentException("实体所在维度无效");
        var level = actor.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, id));
        // ServerLevel.getEntity(UUID) reads only the native loaded-entity index; no chunks load.
        var target = level == null ? null : level.getEntity(Objects.requireNonNull(instance));
        if (!(target instanceof LivingEntity entity) || entity instanceof Player || entity.isRemoved() || !entity.isAlive())
            throw new IllegalStateException("此维度没有仍存活且已加载的目标生物；不会为编辑加载区块，请重新读取目标");
        return entity;
    }

    public static String fingerprint(EntityBlueprint definition) { return EntityAuthoringSourceStore.fingerprint(definition); }
}
