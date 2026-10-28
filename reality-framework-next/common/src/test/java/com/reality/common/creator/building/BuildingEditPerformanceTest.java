package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingEditPerformanceTest {
    @Test void repeatedEditsKeepPublishedSnapshotIndependent(){
        var box=new BuildingScene.Box(new BuildingScene.Pos(0,0,0),new BuildingScene.Pos(15,255,15));
        var config=new BuildingScene.Config(UUID.randomUUID().toString(),"编辑性能","minecraft:overworld",box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var cells=new HashMap<String,BuildingScene.Cell>();var air=new BuildingScene.Cell("minecraft:air");
        for(int x=0;x<16;x++)for(int z=0;z<16;z++)for(int y=0;y<256;y++)cells.put(new BuildingScene.Pos(x,y,z).key(),air);
        var published=BuildingScene.Recording.empty(config).capture("base",cells,cells).markInitialized("base");
        var draft=published;long begin=System.nanoTime();
        for(int i=0;i<128;i++)draft=draft.edit("base",new BuildingScene.Pos(i%16,64,i/16),"minecraft:air","minecraft:stone");
        long elapsed=System.nanoTime()-begin;
        assertTrue(published.base().values().stream().allMatch(air::equals));assertEquals(128,draft.base().values().stream().filter(c->c.block().equals("minecraft:stone")).count());
        System.out.println("BUILDING_EDIT_BENCH cells=65536 edits=128 elapsedMs="+elapsed/1_000_000+" averageUs="+elapsed/128/1000);
    }
}
