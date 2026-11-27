package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BuildingProjectionMaskTest {
    private static Map<String,BuildingScene.ProjectionSlice> source(BuildingScene.Box box){
        var config=new BuildingScene.Config(UUID.randomUUID().toString(),"mask","minecraft:overworld",box,0,
                List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        return BuildingScene.Recording.empty(config).projectionSlices("base",List.of(new BuildingScene.Pos(-2,0,-2)));
    }

    @Test void partialLayersMergeWithoutResolvingBlocksAndRemainIndependentOfQueues(){
        var first=source(new BuildingScene.Box(new BuildingScene.Pos(-32,4,-32),new BuildingScene.Pos(-25,8,-25)));
        var second=source(new BuildingScene.Box(new BuildingScene.Pos(-24,10,-24),new BuildingScene.Pos(-17,15,-17)));
        var projection=new BuildingProjectionMap(List.of(first,second),List.of(false,false),
                text->{throw new AssertionError("mask construction must not parse block states");},state->false);
        var chunks=projection.chunks();
        var mask=chunks.get(ChunkPos.asLong(-2,-2));
        assertEquals(704,mask.size());
        assertTrue(mask.contains(new BlockPos(-32,4,-32)));
        assertTrue(mask.contains(new BlockPos(-17,15,-17)));
        assertFalse(mask.contains(new BlockPos(-25,9,-25)));
        assertEquals(0,projection.resolvedSections());
        mask.pollFirst();
        assertEquals(704,projection.difference(null).size(),"queue consumption cannot alter cached layer masks");
        assertEquals(704,projection.chunks().get(ChunkPos.asLong(-2,-2)).size());
    }
}
