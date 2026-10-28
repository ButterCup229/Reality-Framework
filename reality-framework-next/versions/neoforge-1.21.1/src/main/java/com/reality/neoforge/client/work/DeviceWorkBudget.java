package com.reality.neoforge.client.work;

/** Small client-local admission policy. Processor count is logical capacity, not CPU affinity.
 * The OS and Sodium still own thread placement; this limits only our additional work. */
public final class DeviceWorkBudget {
    private final int ceiling;
    private int limit, badWindows, healthyWindows;
    private long started, samples, workNanos, slowFrames;
    private boolean rendererBusyObserved;

    public DeviceWorkBudget(int availableProcessors) {
        ceiling = availableProcessors >= 8 ? 2 : 1;
        limit = ceiling;
    }

    public int ceiling() { return ceiling; }
    public int compositionLimit() { return limit; }
    public int peekLimit(int workers, int busy, int queued) {
        return workers <= 1 || busy >= workers || queued >= workers ? 1 : limit;
    }

    /** MC uses 260 as its unlimited sentinel. This changes our admission target, never the FPS setting. */
    public static long targetFrameNanos(int configuredCap, boolean vsync, int monitorRefreshRate) {
        int targetFps = configuredCap > 0 && configuredCap < 260 ? Math.max(10, configuredCap) : 60;
        if (vsync && monitorRefreshRate > 0) targetFps = Math.min(targetFps, monitorRefreshRate);
        return 1_000_000_000L / targetFps;
    }

    /** Feedback uses completed render work plus frame cadence, not total-machine CPU percent.
     * Two bad half-second windows reduce contention; six healthy windows recover slowly. */
    public void observe(long now, long renderWork, long frameInterval, long targetFrame, boolean rendererBusy) {
        if (renderWork < 0 || frameInterval <= 0 || targetFrame <= 0 || frameInterval > 1_000_000_000L) {
            suspend(); return;
        }
        if (samples == 0) started = now;
        samples++;
        workNanos += renderWork;
        rendererBusyObserved |= rendererBusy;
        if (frameInterval > targetFrame * 1.35) slowFrames++;
        if (now - started < 500_000_000L) return;
        double meanWork = workNanos / (double) samples;
        // A low-rate instantaneous worker sample is not evidence that the entire window was
        // saturated. It may delay recovery, but cannot by itself lower the persistent limit.
        boolean bad = meanWork > targetFrame * .80
                || slowFrames >= Math.max(2L, (samples + 4) / 5);
        boolean healthy = !rendererBusyObserved && meanWork < targetFrame * .55 && slowFrames == 0;
        if (bad) {
            healthyWindows = 0;
            if (++badWindows >= 2) { limit = 1; badWindows = 0; }
        } else {
            badWindows = 0;
            if (healthy && ++healthyWindows >= 6) { limit = ceiling; healthyWindows = 0; }
            else if (!healthy) healthyWindows = 0;
        }
        resetWindow();
    }

    public void resetWindow() { started = samples = workNanos = slowFrames = 0; rendererBusyObserved = false; }
    /** Pauses/settings changes break consecutive feedback, without cancelling jobs or raising the limit. */
    public void suspend() { resetWindow(); badWindows = healthyWindows = 0; }
}
