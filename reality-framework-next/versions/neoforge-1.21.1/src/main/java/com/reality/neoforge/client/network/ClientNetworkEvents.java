package com.reality.neoforge.client.network;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientObserverStateCache;
import com.reality.neoforge.client.state.ClientCreatorPermissionState;
import com.reality.neoforge.client.state.ClientEditorTargetValueCache;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/**
 * Listens for client-side connection lifecycle events.
 */
@EventBusSubscriber(modid = RealityMod.MOD_ID, value = Dist.CLIENT)
public class ClientNetworkEvents {

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        com.reality.neoforge.client.refresh.ClientBuildingSchedule.clear();
        com.reality.neoforge.client.render.block.ClientLightScheduler.clear();
        com.reality.neoforge.client.refresh.BuildingRefreshBatch.clear();
        com.reality.neoforge.client.buildingcache.ClientBuildingCache.clear();
        com.reality.neoforge.client.state.ClientBudgetDisplays.clear();
        com.reality.neoforge.client.state.ClientPlayerViewCache.clear();
        com.reality.neoforge.client.render.player.ClientPlayerViewRenderer.clear();
        com.reality.neoforge.client.editor.ExternalEditorClient.close();
        com.reality.neoforge.client.state.ClientItemBlueprintCache.clear();
        com.reality.neoforge.client.state.ClientRealityItemCache.getInstance().clear();
        com.reality.neoforge.client.resource.NeoForgeClientResourceManager.getInstance().resetSession();
        com.reality.neoforge.client.state.ClientEntityProjectionCache.clear();
        com.reality.neoforge.client.resource.ClientPublishedEntityTextures.clearSession();
        com.reality.neoforge.client.state.ClientEntityEditorReplies.clear();
        com.reality.neoforge.client.render.entity.ClientEntityVisualManager.getInstance().clearAll();
        ClientObserverStateCache.getInstance().clear();
        com.reality.neoforge.client.render.block.ClientBuildingScenes.clear();
        com.reality.neoforge.client.state.ClientPublishedRuleCache.getInstance().clear();
        com.reality.neoforge.client.render.block.ClientBlockVisualManager.getInstance().clear();
        com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().clear();
        com.reality.neoforge.client.state.ClientVariableDefinitionCache.getInstance().resetToDefaults();
        ClientCreatorPermissionState.getInstance().clear();
        ClientEditorTargetValueCache.getInstance().clear();
        com.reality.neoforge.client.state.ClientDraftEventRulesCache.getInstance().clear();
        com.reality.neoforge.client.realityobject.ClientRealityObjectCache.getInstance().clear();
        com.reality.neoforge.client.collision.ClientCollisionManager.getInstance().clear();
        com.reality.neoforge.client.raycast.ClientRealityRaycastService.getInstance().clear();
        RealityMod.LOGGER.debug("[RealityFramework] Cleared client Reality caches on logout");
    }

    @SubscribeEvent public static void frame(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre event) {
        com.reality.neoforge.client.buildingcache.ClientBuildingCache.continueApplication();
    }

    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        com.reality.neoforge.client.refresh.ClientBuildingSchedule.tick();
        com.reality.neoforge.client.buildingcache.ClientBuildingCache.tick();
        com.reality.neoforge.client.state.ClientBudgetDisplays.tick();
        com.reality.neoforge.client.render.block.ClientBlockVisualManager.getInstance().syncLevel();
        com.reality.neoforge.client.resource.ClientPublishedItemAssets.tick();
        com.reality.neoforge.client.resource.ClientPublishedEntityTextures.tick();
        com.reality.neoforge.client.state.ClientPlayerViewCache.syncLevel();
        com.reality.neoforge.client.editor.ExternalEditorClient.tick();
        if (net.minecraft.client.Minecraft.getInstance().getConnection() != null)
            com.reality.neoforge.client.resource.NeoForgeClientResourceManager.getInstance().tickTransfers();
    }
}
