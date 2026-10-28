package com.reality.neoforge.network.editor;

import com.reality.common.editor.entity.EntityRuleEditorService;
import com.reality.common.editor.entity.EntityRuleEditorService.Stage;
import com.reality.common.editor.variable.VariableEditorService;
import com.reality.core.entity.EntityAttitude;
import com.reality.core.rule.model.*;
import com.reality.core.target.EntityTargetIdentity;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** Bounded, validated, versioned transaction for only this entity editor's rules. */
public record ServerboundConfigureEntityTargetPayload(UUID requestId, long expectedVersion,
        UUID entityUuid, TargetKey entityTypeKey, TargetScope scope, boolean clearRules, List<Stage> stages)
        implements CustomPacketPayload {
    public static final Type<ServerboundConfigureEntityTargetPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "configure_entity_target"));
    public static final StreamCodec<FriendlyByteBuf, ServerboundConfigureEntityTargetPayload> STREAM_CODEC =
            StreamCodec.of(ServerboundConfigureEntityTargetPayload::write, ServerboundConfigureEntityTargetPayload::read);

    public ServerboundConfigureEntityTargetPayload {
        Objects.requireNonNull(requestId);
        Objects.requireNonNull(entityUuid);
        Objects.requireNonNull(entityTypeKey);
        Objects.requireNonNull(scope);
        if (expectedVersion < 0) throw new IllegalArgumentException("Invalid rule version");
        if (scope != TargetScope.INSTANCE && scope != TargetScope.TYPE) throw new IllegalArgumentException("Invalid entity scope");
        stages = List.copyOf(stages);
        if (stages.size() > EntityRuleEditorService.MAX_STAGES) throw new IllegalArgumentException("Too many entity stages");
    }

    public static void write(FriendlyByteBuf b, ServerboundConfigureEntityTargetPayload p) {
        b.writeUUID(p.requestId); b.writeVarLong(p.expectedVersion);
        b.writeUUID(p.entityUuid); b.writeUtf(p.entityTypeKey.asString(), 128);
        b.writeEnum(p.scope); b.writeBoolean(p.clearRules); b.writeVarInt(p.stages.size());
        for (Stage s : p.stages) {
            b.writeUtf(s.variable(), 128); b.writeUtf(s.operator(), 32); b.writeDouble(s.threshold());
            b.writeUtf(s.disguise(), 128); b.writeUtf(s.name(), 128); writeFlag(b, s.glowing());
            writeNumber(b, s.maxHealth()); writeNumber(b, s.damageMultiplier());
            b.writeUtf(s.attitude() == null ? "" : s.attitude().name(), 16);
            writeFlag(b, s.interaction()); b.writeInt(s.priority()); b.writeBoolean(s.enabled());
        }
    }

    public static ServerboundConfigureEntityTargetPayload read(FriendlyByteBuf b) {
        UUID request = b.readUUID(); long version = b.readVarLong();
        UUID uuid = b.readUUID(); TargetKey type = TargetKey.parse(b.readUtf(128));
        TargetScope scope = b.readEnum(TargetScope.class); boolean clear = b.readBoolean();
        int size = b.readVarInt();
        if (size < 0 || size > EntityRuleEditorService.MAX_STAGES) throw new IllegalArgumentException("Invalid entity stage count");
        List<Stage> stages = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            String variable = b.readUtf(128), op = b.readUtf(32);
            double threshold = b.readDouble();
            String disguise = b.readUtf(128), name = b.readUtf(128);
            Boolean glow = readFlag(b);
            Double health = readNumber(b), damage = readNumber(b);
            String attitude = b.readUtf(16);
            stages.add(new Stage(variable, op, threshold, disguise, name, glow, health, damage,
                    attitude.isEmpty() ? null : EntityAttitude.valueOf(attitude),
                    readFlag(b), b.readInt(), b.readBoolean()));
        }
        return new ServerboundConfigureEntityTargetPayload(request, version, uuid, type, scope, clear, stages);
    }

    private static void writeFlag(FriendlyByteBuf b, Boolean v) { b.writeByte(v == null ? 0 : v ? 2 : 1); }
    private static Boolean readFlag(FriendlyByteBuf b) {
        return switch (b.readByte()) { case 0 -> null; case 1 -> false; case 2 -> true;
            default -> throw new IllegalArgumentException("Invalid tri-state"); };
    }
    private static void writeNumber(FriendlyByteBuf b, Double v) { b.writeBoolean(v != null); if (v != null) b.writeDouble(v); }
    private static Double readNumber(FriendlyByteBuf b) { return b.readBoolean() ? b.readDouble() : null; }

    public static void handle(ServerboundConfigureEntityTargetPayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            try {
                if (!player.hasPermissions(VariableEditorService.CREATOR_PERMISSION_LEVEL)) {
                    throw new IllegalArgumentException("仅限创作者或管理员配置实体");
                }
                var mod = RealityMod.getInstance();
                if (mod == null || mod.getRuleLifecycleManager() == null) throw new IllegalArgumentException("世界服务尚未就绪");
                var service = mod.getRuleLifecycleManager().getPublishService().orElseThrow();
                ResourceLocation typeId = ResourceLocation.parse(p.entityTypeKey.asString());
                if (!BuiltInRegistries.ENTITY_TYPE.containsKey(typeId)) throw new IllegalArgumentException("实体类型不存在");
                if (p.scope == TargetScope.INSTANCE) {
                    var entity = player.serverLevel().getEntity(p.entityUuid);
                    if (!(entity instanceof net.minecraft.world.entity.LivingEntity)
                            || entity.distanceToSqr(player) > 64 * 64
                            || !BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).equals(typeId)) {
                        throw new IllegalArgumentException("目标已离开、距离过远或身份不匹配，请重新选择");
                    }
                }
                for (Stage stage : p.stages) {
                    var ref = EntityRuleEditorService.parseReference(stage.variable());
                    if (!Set.of(VariableTargetType.OBSERVER, VariableTargetType.PLAYER_SELF,
                            VariableTargetType.TARGET, VariableTargetType.HOLDER,
                            VariableTargetType.WORLD).contains(ref.targetType())) {
                        throw new IllegalArgumentException("实体状态条件支持 observer / player_self / target / holder / world");
                    }
                    if (mod.getPlayerStateManager().getVariableRegistry().find(ref.variableId()).isEmpty()) {
                        throw new IllegalArgumentException("变量未定义: " + ref.variableId());
                    }
                    if (!stage.disguise().isBlank() && !BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(stage.disguise()))) {
                        throw new IllegalArgumentException("伪装实体不存在: " + stage.disguise());
                    }
                }
                TargetSelector selector = p.scope == TargetScope.INSTANCE
                        ? TargetSelector.instance(EntityTargetIdentity.of(p.entityUuid, p.entityTypeKey).toInstanceKey())
                        : TargetSelector.type(p.entityTypeKey);
                // Protect advanced modifications made through the generic editor.
                EntityRuleEditorService.read(selector, service.getPublishedRuleSet().rules());
                var replacements = EntityRuleEditorService.compile(selector, p.clearRules ? List.of() : p.stages);
                var result = service.publishScoped(p.expectedVersion,
                        rule -> EntityRuleEditorService.owns(rule, selector), replacements, "Entity editor");
                reply(player, p.requestId, result.success(), result.success() ? result.version() : p.expectedVersion,
                        result.success() ? (result.errors().isEmpty() ? "已保存并应用当前范围的实体配置" : String.join("; ", result.errors()))
                                : String.join("; ", result.errors()));
            } catch (Exception error) {
                reply(player, p.requestId, false, p.expectedVersion,
                        error.getMessage() == null ? "实体配置处理失败" : error.getMessage());
            }
        });
    }

    private static void reply(ServerPlayer player, UUID request, boolean success, long version, String message) {
        PacketDistributor.sendToPlayer(player, new ClientboundEntityEditorResultPayload(request, success,
                version, message.length() > 1000 ? message.substring(0, 1000) : message));
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
