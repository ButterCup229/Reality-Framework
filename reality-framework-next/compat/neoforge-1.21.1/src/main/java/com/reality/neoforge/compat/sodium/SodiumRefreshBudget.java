package com.reality.neoforge.compat.sodium;

/** Bounds our notification supply only; never pauses Sodium's global workers/uploads. */
public final class SodiumRefreshBudget {
    private SodiumRefreshBudget() {}
    public static int limit(int configured,int workers,int queued,int uploads) {
        if(configured<=0)return 0;
        if(workers<=0||queued<0||uploads<0)return configured;
        int high=Math.max(16,Math.min(128,workers*4));
        // Always leave progress for the oldest/offscreen entry. The scheduler keeps its age.
        if(uploads>=high||queued>=high)return Math.min(configured,2);
        if(uploads>=high/2||queued>=high/2)return Math.min(configured,Math.max(2,workers));
        return configured;
    }
}
