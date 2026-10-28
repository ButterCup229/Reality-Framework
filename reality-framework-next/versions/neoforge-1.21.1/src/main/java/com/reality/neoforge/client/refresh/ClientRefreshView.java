package com.reality.neoforge.client.refresh;

import com.reality.neoforge.RealityMod;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Read-only main-camera adapter; no rendering, world scans, GL calls or asynchronous access. */
@EventBusSubscriber(modid = RealityMod.MOD_ID, value = Dist.CLIENT)
public final class ClientRefreshView {
    private static final RefreshViewSnapshot SNAPSHOT = new RefreshViewSnapshot();

    private ClientRefreshView() {}

    static SectionRefreshOrder.View request(Minecraft minecraft) {
        var camera = minecraft.gameRenderer.getMainCamera().getPosition();
        return SNAPSHOT.request(minecraft.level, System.nanoTime(), camera.x, camera.y, camera.z);
    }

    static void clear() { SNAPSHOT.clear(); }

    @SubscribeEvent
    public static void afterLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (!SNAPSHOT.requested()) return;
        if (ClientRenderConfig.order() != ClientRenderConfig.RefreshOrder.VISIBLE_FIRST
                || BlockVisualRefreshService.getInstance().getQueueSize() == 0) {
            clear();
            return;
        }
        var minecraft = Minecraft.getInstance();
        if (event.getLevelRenderer() != minecraft.levelRenderer
                || event.getCamera() != minecraft.gameRenderer.getMainCamera()) return;
        var camera = event.getCamera().getPosition();
        SNAPSHOT.capture(minecraft.level, System.nanoTime(), camera.x, camera.y, camera.z, event.getFrustum());
    }
}
