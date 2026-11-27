package com.reality.neoforge.client.render.player;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientPlayerViewCache;
import com.reality.neoforge.client.state.PlayerViewSelection;
import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Uses native outline/nameplate draw paths, without changing player flags, teams or attributes. */
@EventBusSubscriber(modid = RealityMod.MOD_ID, value = Dist.CLIENT)
public final class ClientPlayerViewRenderer {
    private static final Map<UUID, Map<String, Entry>> FRAME_SELECTIONS = new HashMap<>();
    private static ClientLevel frameLevel;
    private static Frustum frameFrustum;
    private static Vec3 cameraPosition;
    private static long revision;
    private static boolean inWorldFrame;
    private ClientPlayerViewRenderer() {}

    @SubscribeEvent public static void renderStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            frameLevel = Minecraft.getInstance().level;
            cameraPosition = event.getCamera().getPosition();
            // Build from the actual camera matrices, not a frozen debug/culling frustum.
            frameFrustum = new Frustum(event.getModelViewMatrix(), event.getProjectionMatrix());
            frameFrustum.prepare(cameraPosition.x, cameraPosition.y, cameraPosition.z);
            FRAME_SELECTIONS.clear();
            revision = ClientPlayerViewCache.revision();
            inWorldFrame = frameLevel != null;
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            inWorldFrame = false;
            FRAME_SELECTIONS.clear();
        }
    }

    public static Boolean glowOverride(Entity target) {
        var displays=selection(target);
        var hide=displays.get("hide");
        if(hide!=null&&hide.enabled())return false;
        var entry = displays.get("glow");
        return entry == null ? null : entry.enabled();
    }

    public static boolean hidden(Entity target) {
        var hide=selection(target).get("hide");
        return hide!=null&&hide.enabled();
    }

    /** Particles and sounds also arrive between frames, while the render-only selection is empty. */
    public static boolean hiddenFeedback(Entity target){
        var mc=Minecraft.getInstance();
        if(!(target instanceof Player)||target==mc.player||target.level()!=mc.level||mc.player==null)return false;
        var entries=ClientPlayerViewCache.get(target);
        if(entries.isEmpty())return false;
        var hide=PlayerViewSelection.select(entries,e->e.kind().equals("hide")&&eligible(e,target,mc)).get("hide");
        return hide!=null&&hide.enabled();
    }
    private static boolean eligible(Entry entry,Entity target,Minecraft mc){
        if(entry.range().equals("view")&&(frameLevel!=mc.level||frameFrustum==null||!frameFrustum.isVisible(target.getBoundingBoxForCulling())))return false;
        if(entry.range().equals("distance")&&target.distanceToSqr(mc.player)>entry.distance()*entry.distance())return false;
        if(!entry.requireSight())return true;
        var camera=mc.getCameraEntity()==null?mc.player:mc.getCameraEntity();
        var position=frameLevel==mc.level&&cameraPosition!=null?cameraPosition:camera.getEyePosition();
        return mc.level.clip(new ClipContext(position,target.getEyePosition(),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,camera)).getType()==HitResult.Type.MISS;
    }
    public static void feedback(com.reality.neoforge.network.entity.PlayerFeedbackPayload message){
        var mc=Minecraft.getInstance();var level=mc.level;var listener=mc.getConnection();
        if(level==null||listener==null||!message.dimension().equals(level.dimension().location()))return;
        var source=level.getEntity(message.entityId());
        if(source==null||!message.owner().equals(source.getUUID())||hiddenFeedback(source))return;
        if(message.feedback() instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket sound)listener.handleSoundEvent(sound);
        else if(message.feedback() instanceof net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket particles)listener.handleParticleEvent(particles);
    }

    public static Integer colorOverride(Entity target) {
        var entry = selection(target).get("glow");
        return entry == null || !entry.enabled() ? null : entry.color();
    }

    private static Map<String, Entry> selection(Entity target) {
        if(com.reality.neoforge.client.peek.PeekPlayerScope.active(target))return com.reality.neoforge.client.peek.PeekPlayerScope.entries(target);
        var mc = Minecraft.getInstance();
        if (!inWorldFrame || !(target instanceof Player) || mc.level != frameLevel
                || target.level() != frameLevel || target.isRemoved() || mc.player == null) return Map.of();
        long currentRevision = ClientPlayerViewCache.revision();
        if (currentRevision != revision) { FRAME_SELECTIONS.clear(); revision = currentRevision; }
        return FRAME_SELECTIONS.computeIfAbsent(target.getUUID(), ignored -> {
            var entries = ClientPlayerViewCache.get(target);
            if (entries.isEmpty()) return Map.of();
            boolean inView = frameFrustum.isVisible(target.getBoundingBoxForCulling());
            // The configured distance is measured from the observing player, as it is on the server.
            double distance = target.distanceTo(mc.player);
            Boolean[] sight = {null};
            return PlayerViewSelection.select(entries, entry -> {
                if (entry.range().equals("view") && !inView
                        || entry.range().equals("distance") && distance > entry.distance()) return false;
                if (!entry.requireSight()) return true;
                if (sight[0] == null) {
                    var camera = mc.getCameraEntity() == null ? mc.player : mc.getCameraEntity();
                    sight[0] = frameLevel.clip(new ClipContext(cameraPosition, target.getEyePosition(),
                            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, camera)).getType() == HitResult.Type.MISS;
                }
                return sight[0];
            });
        });
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void name(RenderNameTagEvent event) {
        var mc = Minecraft.getInstance();
        var target = event.getEntity();
        if (!(target instanceof Player) || mc.options.hideGui
                || target == mc.getCameraEntity() && !mc.gameRenderer.getMainCamera().isDetached()) return;
        var rows = selection(target).values().stream().filter(e -> e.enabled() && e.kind().equals("value"))
                .sorted(Comparator.comparing(Entry::key)).toList();
        if (rows.isEmpty()) return;
        var attachment = target.getAttachments().getNullable(EntityAttachment.NAME_TAG, 0,
                target.getViewYRot(event.getPartialTick()));
        if (attachment == null) return;
        var pose = event.getPoseStack();
        pose.pushPose();
        try {
            pose.translate(attachment.x, attachment.y + 0.5, attachment.z);
            pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            pose.scale(0.025F, -0.025F, 0.025F);
            var matrix = pose.last().pose();
            var font = event.getEntityRenderer().getFont();
            int background = (int) (mc.options.getBackgroundOpacity(0.25F) * 255) << 24;
            int line = 0;
            for (var entry : rows) {
                String label = entry.label().isBlank() ? entry.key().substring("value:".length()) : entry.label();
                var text = Component.literal(label + ": " + number(entry.value()));
                float x = -font.width(text) / 2.0F;
                float y = -((rows.size() - line++) * (font.lineHeight + 1));
                // Do not force the real nameplate visible or inherit vanilla's sneaking/64-block rule:
                // these separately authorized rows have their own distance and through-wall settings.
                if (!entry.requireSight()) font.drawInBatch(text, x, y, 0x66000000 | entry.color(), false,
                        matrix, event.getMultiBufferSource(), Font.DisplayMode.SEE_THROUGH, background, event.getPackedLight());
                font.drawInBatch(text, x, y, 0xff000000 | entry.color(), false, matrix,
                        event.getMultiBufferSource(), Font.DisplayMode.NORMAL,
                        entry.requireSight() ? background : 0, event.getPackedLight());
            }
        } finally { pose.popPose(); }
    }

    private static String number(double value) {
        String plain = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
        return plain.length() <= 20 ? plain : String.format(Locale.ROOT, "%.6g", value);
    }

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) return;
        ClientPlayerViewCache.remove(event.getEntity().getUUID());
        FRAME_SELECTIONS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        ClientPlayerViewCache.clear();
        clear();
    }

    public static void clear() {
        FRAME_SELECTIONS.clear(); frameLevel = null; frameFrustum = null;
        cameraPosition = null; inWorldFrame = false;
    }
}
