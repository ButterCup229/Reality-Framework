package com.reality.core.creator.trigger;

/** A current world-clock requirement, not an event, cooldown or consumable daily token. */
public record CanvasTimeWindow(int startTick,int endTick) {
    public CanvasTimeWindow {
        if(startTick<0||startTick>23999||endTick<0||endTick>23999)
            throw new IllegalArgumentException("时间窗需要 0–23999 的 Minecraft 日内 tick 坐标");
    }
    /** Inclusive endpoints; start > end crosses midnight. Every actual input checks anew. */
    public boolean contains(long worldDayTime){
        long clock=Math.floorMod(worldDayTime,24000);
        return startTick<=endTick?clock>=startTick&&clock<=endTick:clock>=startTick||clock<=endTick;
    }
}
