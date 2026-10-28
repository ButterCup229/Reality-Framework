package com.reality.neoforge.client.raycast;

import com.reality.common.raycast.RaycastHit;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.realityobject.ServerboundInteractRealityObjectPayload;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Optional;

/**
 * Intercepts client input and block interaction events to prevent players from mining
 * or interacting with real blocks hidden behind active Reality Walls.
 */
@EventBusSubscriber(modid = RealityMod.MOD_ID, value = Dist.CLIENT)
public final class MiningInterceptionHandler {

    private MiningInterceptionHandler() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInteractionKeyMappingTriggered(InputEvent.InteractionKeyMappingTriggered event) {
        Optional<RaycastHit<RealityObjectDefinition>> hoveredOpt =
                ClientRealityRaycastService.getInstance().updateTargetPicking(1.0f);

        if (hoveredOpt.isEmpty()) {
            return;
        }

        RaycastHit<RealityObjectDefinition> hovered = hoveredOpt.get();

        // Cancel vanilla key action so the real block behind the wall is NOT attacked/mined/used
        event.setCanceled(true);

        Minecraft mc = Minecraft.getInstance();
        boolean isCreative = mc.player != null && mc.player.isCreative();

        // In survival mode, attack (mining) is handled incrementally by ClientRealityMiningManager
        if (event.isAttack() && !isCreative) {
            return;
        }

        // Send authoritative interaction request to server (instant attack in creative, or USE/PICK)
        String interactionType = event.isAttack() ? "ATTACK" : (event.isUseItem() ? "USE" : "PICK");
        PacketDistributor.sendToServer(new ServerboundInteractRealityObjectPayload(
                hovered.target().id(),
                interactionType,
                hovered.hitPoint(),
                hovered.hitFace()
        ));

        // Swing player hand client-side for immediate tactile feedback
        if (mc.player != null && event.shouldSwingHand()) {
            mc.player.swing(event.getHand());
        }

        RealityMod.LOGGER.debug("[RealityFramework] Intercepted interaction on Reality Object {}", hovered.target().id());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getLevel().isClientSide()) {
            if (ClientRealityMiningManager.getDestroyDelay() > 0 ||
                    ClientRealityRaycastService.getInstance().isRealityObjectBlockingBlock(event.getPos())) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide()) {
            if (ClientRealityRaycastService.getInstance().isRealityObjectBlockingBlock(event.getPos())) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onRenderHighlight(RenderHighlightEvent.Block event) {
        // If the player's crosshair is pointing at an active Reality Object, suppress the
        // vanilla selection bounding box around the hidden real block behind it
        if (ClientRealityRaycastService.getInstance().getCurrentHoveredObject().isPresent()) {
            event.setCanceled(true);
        }
    }
}
