package com.reality.neoforge.entity;

import com.reality.common.entity.EntityRuleResolver;
import com.reality.core.entity.SharedEntityHealth;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.entity.ClientboundEntityProjectionPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Bounded round-robin updates for entities already tracked by each player. */
@EventBusSubscriber(modid = RealityMod.MOD_ID)
public final class EntityProjectionTracker {
    private static final class Tracking {
        final net.minecraft.resources.ResourceLocation dimension;
        Tracking(ServerPlayer player) { dimension = player.level().dimension().location(); }
        final ArrayDeque<UUID> queue = new ArrayDeque<>();
        final Map<UUID, ClientboundEntityProjectionPayload> sent = new HashMap<>();
    }
    private static final Map<UUID, Tracking> PLAYERS = new HashMap<>();
    /** Queue a fresh projection without evaluating values or modifying entity/event state
     * inside an editor commit. Only players already tracking this body are affected. */
    public static void definitionChanged(LivingEntity entity) {
        var id = entity.getUUID();
        var dimension = entity.level().dimension().location();
        for (var tracking : PLAYERS.values()) if (tracking.dimension.equals(dimension) && tracking.queue.remove(id)) {
            tracking.sent.remove(id);
            tracking.queue.addFirst(id);
        }
    }
    @SubscribeEvent public static void start(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !(event.getTarget() instanceof LivingEntity) || event.getTarget() instanceof Player) return;
        var tracked = PLAYERS.compute(player.getUUID(), (key, old) ->
                old != null && old.dimension.equals(player.level().dimension().location()) ? old : new Tracking(player));
        UUID id = event.getTarget().getUUID();
        if (!tracked.queue.contains(id)) tracked.queue.addLast(id);
    }
    @SubscribeEvent public static void stop(PlayerEvent.StopTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var tracked = PLAYERS.get(player.getUUID());
        if (tracked == null || !tracked.dimension.equals(event.getTarget().level().dimension().location())) return;
        UUID id = event.getTarget().getUUID();
        tracked.queue.remove(id);
        var old = tracked.sent.remove(id);
        if (old != null) PacketDistributor.sendToPlayer(player, new ClientboundEntityProjectionPayload(
                old.dimension(), id, true, "", "", false, (byte)0, 0, 1, false));
    }
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 5 != 0) return;
        var tracked = PLAYERS.get(player.getUUID());
        if (tracked == null) return;
        int count = Math.min(64, tracked.queue.size());
        for (int i = 0; i < count; i++) {
            UUID id = tracked.queue.removeFirst();
            var entity = player.serverLevel().getEntity(id);
            if (!(entity instanceof LivingEntity living) || living.isRemoved()) {
                if (tracked.sent.remove(id) != null) PacketDistributor.sendToPlayer(player,
                        new ClientboundEntityProjectionPayload(tracked.dimension, id, true, "", "", false, (byte)0, 0, 1, false));
                continue;
            }
            tracked.queue.addLast(id);
            var blueprint=BlueprintEntityRuntime.view(living,player);
            var props = EntityRealityService.resolve(living, player,blueprint);
            if (props.isEmpty() && !tracked.sent.containsKey(id)) continue;
            double max = EntityRuleResolver.maxHealth(props, living.getMaxHealth());
            String disguise = props.get("visual_entity") instanceof RulePropertyValue.Text t ? t.value() : "";
            String name = props.get("visual_name") instanceof RulePropertyValue.Text t ? t.value() : "";
            byte glow = props.get("visual_glowing") instanceof RulePropertyValue.Flag f ? (byte)(f.value() ? 2 : 1) : 0;
            var projection = new ClientboundEntityProjectionPayload(player.level().dimension().location(), id,
                    false, disguise, name, props.containsKey("visual_name"), glow,
                    SharedEntityHealth.displayed(living.getHealth(), living.getMaxHealth(), max), max,
                    props.containsKey(EntityRuleResolver.MAX_HEALTH),blueprint==null?null:blueprint.properties().visual(),blueprint==null||blueprint.properties().visible(),blueprint==null||blueprint.properties().interactable(),blueprint==null?null:blueprint.definition().sharedBody(),blueprint==null?null:blueprint.selected().visualAsset(),blueprint!=null&&blueprint.properties().passThrough());
            if (!projection.equals(tracked.sent.get(id))) {
                tracked.sent.put(id, projection);
                PacketDistributor.sendToPlayer(player, projection);
            }
        }
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { PLAYERS.remove(event.getEntity().getUUID()); }
    @SubscribeEvent public static void changeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        var old = PLAYERS.get(event.getEntity().getUUID());
        if (old != null && !old.dimension.equals(event.getEntity().level().dimension().location()))
            PLAYERS.remove(event.getEntity().getUUID());
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { PLAYERS.clear(); EntityRealityService.clear(); }
}
