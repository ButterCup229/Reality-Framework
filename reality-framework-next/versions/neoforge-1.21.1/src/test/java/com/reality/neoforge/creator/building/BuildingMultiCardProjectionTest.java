package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import net.minecraft.core.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingMultiCardProjectionTest {
    private static BuildingScene.Box box(int min,int max){return new BuildingScene.Box(new BuildingScene.Pos(min,64,0),new BuildingScene.Pos(max,64,0));}
    @Test void highCardRankControlsEachSpatialOrderAndLowerRemovalRestoresCoverage(){
        String large=UUID.randomUUID().toString(),small=UUID.randomUUID().toString();var cfg=new BuildingScene.Config(UUID.randomUUID().toString(),"regions","minecraft:overworld",box(0,47),0,List.of(new BuildingScene.Phase(large,"large",10,"all",List.of(),box(0,31),true),new BuildingScene.Phase(small,"ship",20,"all",List.of(),box(32,47),true)),new BuildingScene.Flow(List.of(),List.of()),true);
        var data=BuildingScene.Recording.empty(cfg);var sections=List.of(new BuildingScene.Pos(0,4,0),new BuildingScene.Pos(1,4,0),new BuildingScene.Pos(2,4,0));
        var lower=data.cardProjectionSlices(large,sections);var high=data.cardProjectionSlices(small,sections);
        var combined=new BuildingProjectionMap(List.of(high,lower),List.of(false,false),s->{throw new AssertionError("ordering must not expand blocks");},s->false);
        for(var order:BuildingUpdateOrder.values()){var queue=combined.difference(null);queue.prioritize(new BlockPos(0,64,0),order,combined::rank);assertEquals(SectionPos.of(2,4,0),queue.firstSection());assertEquals(48,queue.size());}
        var remaining=new BuildingProjectionMap(List.of(lower),List.of(false),s->{throw new AssertionError();},s->false);
        var restore=remaining.difference(combined);assertTrue(restore.contains(new BlockPos(32,64,0)));assertFalse(restore.contains(new BlockPos(0,64,0)));assertEquals(0,combined.resolvedSections());
    }
    @Test void prioritiesBeyondOldBoardLimitRemainOrderedAndRestoreCorrectly(){
        var queue=new BuildingPendingSet();var low=SectionPos.of(0,4,0);var high=SectionPos.of(20,4,0);queue.addSection(low);queue.addSection(high);
        queue.prioritize(BlockPos.ZERO,BuildingUpdateOrder.NEAR_FIRST,s->s.equals(high)?65:100);assertEquals(high,queue.firstSection());
        queue.prioritize(BlockPos.ZERO,BuildingUpdateOrder.NEAR_FIRST,s->s.equals(low)?64:100);assertEquals(low,queue.firstSection());
        queue.prioritize(BlockPos.ZERO,BuildingUpdateOrder.NEAR_FIRST,s->com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST);assertEquals(64,queue.rank(low));
    }
}
