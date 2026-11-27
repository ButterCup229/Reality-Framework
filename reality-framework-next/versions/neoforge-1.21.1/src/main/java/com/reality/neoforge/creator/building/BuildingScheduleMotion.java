package com.reality.neoforge.creator.building;

import net.minecraft.core.BlockPos;

/** Server-thread observer anchor for an unfinished distance-ordered transfer.
 * Only section-sized movement can reorder descriptors, at most once per second.
 * Coverage changes and explicit edits keep their immediate existing path. */
final class BuildingScheduleMotion {
    private BlockPos anchor;
    private long nextCheck;
    void sorted(BlockPos origin,long tick){anchor=origin.immutable();nextCheck=tick+20;}
    boolean shouldReorder(BuildingUpdateOrder order,BlockPos origin,long tick){
        if((order!=BuildingUpdateOrder.NEAR_FIRST&&order!=BuildingUpdateOrder.FAR_FIRST)||tick<nextCheck)return false;
        nextCheck=tick+20;
        return anchor==null||anchor.distSqr(origin)>=16d*16d;
    }
}
