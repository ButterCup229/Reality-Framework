package com.reality.neoforge.creator.building;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BuildingScheduleMotionTest {
    @Test void distanceFrontFollowsMovementWithoutSortingEveryTick(){
        for(var order:new BuildingUpdateOrder[]{BuildingUpdateOrder.NEAR_FIRST,BuildingUpdateOrder.FAR_FIRST}){
            var motion=new BuildingScheduleMotion();var origin=new BlockPos.MutableBlockPos(0,64,0);
            motion.sorted(origin,100);origin.set(100,64,0);
            assertFalse(motion.shouldReorder(order,origin,119));assertTrue(motion.shouldReorder(order,origin,120));
            motion.sorted(origin,120);origin.set(115,64,0);
            assertFalse(motion.shouldReorder(order,origin,140));origin.set(116,64,0);
            assertFalse(motion.shouldReorder(order,origin,159));assertTrue(motion.shouldReorder(order,origin,160));
        }
    }
    @Test void heightAndLegacyOrdersDoNotAddMovementSorts(){
        for(var order:new BuildingUpdateOrder[]{null,BuildingUpdateOrder.TOP_DOWN,BuildingUpdateOrder.BOTTOM_UP}){
            var motion=new BuildingScheduleMotion();motion.sorted(BlockPos.ZERO,0);
            assertFalse(motion.shouldReorder(order,new BlockPos(900,900,900),200));
        }
    }
}
