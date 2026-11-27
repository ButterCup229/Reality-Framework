package com.reality.common.creator.building.cache;

/** Structural writes during a tick and its frame callbacks share one section allowance. */
public final class TickWorkBudget {
    private long tick = Long.MIN_VALUE;
    private int configuredSections;
    private int remainingSections;
    private boolean unlimited;

    public void begin(long currentTick, int sections) {
        if (tick == currentTick) return;
        tick = currentTick;
        unlimited = sections == 0;
        configuredSections = unlimited ? Integer.MAX_VALUE : Math.max(0, sections);
        remainingSections = configuredSections;
    }

    public boolean opened(long currentTick) { return tick == currentTick; }
    public int sections() { return remainingSections; }

    /** A finite tick's writes can be presented over its existing render frames. The
     * current frame admits work up to the next expected frame. Two callbacks for
     * the same frame see the same cumulative allowance, even when content arrives late. */
    public int sectionsForFrame(float elapsedTick, float frameTicks) {
        if (remainingSections == 0 || unlimited || !Float.isFinite(elapsedTick) || !Float.isFinite(frameTicks) || frameTicks <= 0)
            return remainingSections;
        double fraction = Math.clamp((double)elapsedTick + frameTicks, 0.0, 1.0);
        int released = Math.max(1, (int)Math.ceil(configuredSections * fraction));
        return Math.max(0, remainingSections - (configuredSections - released));
    }
    public void spend(int sections) {
        if (!unlimited) remainingSections -= Math.min(remainingSections, Math.max(0, sections));
    }
    public void clear() {
        tick = Long.MIN_VALUE;
        unlimited = false;
        remainingSections = 0;
        configuredSections = 0;
    }
}
