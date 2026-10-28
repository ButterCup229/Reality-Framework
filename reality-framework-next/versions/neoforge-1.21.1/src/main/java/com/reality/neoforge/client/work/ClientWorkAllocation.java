package com.reality.neoforge.client.work;

import com.reality.neoforge.client.refresh.ClientRenderConfig;
import com.reality.neoforge.compat.sodium.SodiumMainWorld;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.glfw.GLFW;

/** No NVML, polling thread, GPU readback, processor pinning or renderer-pool resizing.
 * Idle clients do not sample. The feedback only admits our own snapshot/preview work. */
@EventBusSubscriber(modid = "reality", value = Dist.CLIENT)
public final class ClientWorkAllocation {
    private static final int PROCESSORS = Runtime.getRuntime().availableProcessors();
    private static DeviceWorkBudget budget = new DeviceWorkBudget(PROCESSORS);
    private static long activeUntil, frameStart, previousFrame, nextLoadSample, previousTarget;
    private static boolean rendererBusy;
    private static int monitorRefreshRate;

    private ClientWorkAllocation() {}

    public static boolean enabled() {
        String override = System.getProperty("reality.automaticWorkAllocation");
        return override == null ? ClientRenderConfig.automaticWorkAllocation() : Boolean.parseBoolean(override);
    }
    private static void active() { activeUntil = System.nanoTime() + 2_000_000_000L; }
    public static int compositionLimit() {
        if (!enabled()) return 1;
        active(); return budget.compositionLimit();
    }
    public static int peekLimit(int workers, int busy, int queued) {
        if (!enabled()) return 2;
        active(); return budget.peekLimit(workers, busy, queued);
    }
    public static void reset() {
        budget = new DeviceWorkBudget(PROCESSORS);
        activeUntil = frameStart = previousFrame = nextLoadSample = previousTarget = 0;
        rendererBusy = false;
        monitorRefreshRate = 0;
    }
    public static String status() {
        return enabled() ? "自动分配：逻辑处理器 " + PROCESSORS + "，组合任务额度 "
                + budget.compositionLimit() + "/" + budget.ceiling() : "固定分配：组合任务额度 1";
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beginFrame(RenderFrameEvent.Pre event) {
        long now = System.nanoTime();
        if (now > activeUntil || !enabled()) { frameStart = previousFrame = 0; budget.suspend(); return; }
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused() || mc.screen != null || mc.getOverlay() != null) {
            frameStart = previousFrame = 0; budget.suspend(); return;
        }
        frameStart = now;
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void endFrame(RenderFrameEvent.Post event) {
        if (frameStart == 0) return;
        long now = System.nanoTime(), work = now - frameStart;
        frameStart = 0;
        var mc = Minecraft.getInstance();
        boolean vsync = mc.options.enableVsync().get();
        if (now >= nextLoadSample) {
            var load = SodiumMainWorld.sample();
            rendererBusy = load.available() && (load.busy() >= load.workers()
                    || load.queued() >= load.workers() || load.uploads() >= Math.max(2, load.workers()));
            monitorRefreshRate = 0;
            if (vsync) {
                // Window.getRefreshRate() falls back to the PRIMARY monitor in windowed mode.
                // Choose the window's actual monitor, then read its CURRENT mode (fullscreen
                // mode changes need not have refreshed Monitor's cached desktop VideoMode).
                var monitor = mc.getWindow().findBestMonitor();
                var mode = monitor == null ? null : GLFW.glfwGetVideoMode(monitor.getMonitor());
                if (mode != null) monitorRefreshRate = mode.refreshRate();
            }
            nextLoadSample = now + 500_000_000L;
        }
        long target = DeviceWorkBudget.targetFrameNanos(mc.options.framerateLimit().get(), vsync, monitorRefreshRate);
        if (target != previousTarget) { budget.suspend(); previousFrame = 0; previousTarget = target; }
        if (previousFrame != 0) budget.observe(now, work, now - previousFrame, target, rendererBusy);
        previousFrame = now;
    }
}
