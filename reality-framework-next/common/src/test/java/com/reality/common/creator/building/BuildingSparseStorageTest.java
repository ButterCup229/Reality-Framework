package com.reality.common.creator.building;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingSparseStorageTest {
    @TempDir Path root;
    static final BuildingScene.Cell AIR=new BuildingScene.Cell("minecraft:air"),STONE=new BuildingScene.Cell("minecraft:stone"),GLOW=new BuildingScene.Cell("minecraft:glowstone");
    static String key(int i){return (-16+(i>>8))+","+(-16+(i>>4&15))+","+(-16+(i&15));}
    @Test void sparseIndicesPreserveAbsentVersusExplicitAirMasksAndCopyOnWrite(){
        var random=new Random(141114);
        for(int n:List.of(1,127,128,1300,4095)){
            int[] positions=random.ints(0,4096).distinct().limit(n).toArray();var values=new int[n];
            var expected=new HashMap<String,BuildingScene.Cell>();var mask=new BitSet(4096);
            for(int i=0;i<n;i++){values[i]=i%2;expected.put(key(positions[i]),values[i]==0?AIR:STONE);int p=positions[i];mask.set((p&0xf00)|((p&15)<<4)|((p>>4)&15));}
            var cells=BuildingCellMap.sparseSection(-1,-1,-1,List.of(AIR,STONE,GLOW),positions,values);
            Arrays.fill(positions,0);Arrays.fill(values,2);
            assertEquals(expected,cells);assertEquals(cells,expected);assertEquals(expected.hashCode(),cells.hashCode());
            var slice=cells.storageSlices().get("-1,-1,-1");assertEquals(mask,slice.positionMask());
            slice.positionMask().clear();assertEquals(mask,slice.positionMask());assertFalse(cells.kinds().contains(GLOW));
            for(int i=0;i<4096;i++)assertEquals(expected.get(key(i)),cells.get(key(i)));
            int absent=0;while(expected.containsKey(key(absent)))absent++;
            var changed=cells.with(Map.of(key(absent),GLOW),true);assertEquals(n+1,changed.size());assertNull(cells.get(key(absent)));
            String existing=expected.keySet().iterator().next();assertSame(cells,cells.with(Map.of(existing,GLOW),true));
            assertEquals(GLOW,cells.with(Map.of(existing,GLOW),false).get(existing));assertEquals(expected,cells);
            assertThrows(UnsupportedOperationException.class,()->slice.entrySet().iterator().next().setValue(GLOW));
        }
    }
    @Test void edgeAndInvalidIndicesPreserveCoordinateAndIndexChecks(){
        assertEquals(1,BuildingCellMap.sparseSection(30_000_000>>4,0,0,List.of(AIR),new int[]{0},null).size());
        assertThrows(IllegalArgumentException.class,()->BuildingCellMap.sparseSection(30_000_000>>4,0,0,List.of(AIR),new int[]{256},null));
        for(int[] p:List.of(new int[]{1,1},new int[]{-1},new int[]{4096}))assertThrows(IllegalArgumentException.class,()->BuildingCellMap.sparseSection(0,0,0,List.of(AIR),p,null));
        assertThrows(IllegalArgumentException.class,()->BuildingCellMap.sparseSection(0,0,0,List.of(AIR),new int[]{0},new int[]{1}));
    }
    @Test void diskSparseRoundTripEditsAndDuplicatePositionRejection()throws Exception{
        var p=new BuildingScene.Pos(-16,-16,-16);String id=UUID.randomUUID().toString();
        var config=new BuildingScene.Config(id,"sparse","minecraft:overworld",new BuildingScene.Box(p,new BuildingScene.Pos(-1,-1,-1)),0,List.of());
        var original=new HashMap<String,BuildingScene.Cell>();var target=new HashMap<String,BuildingScene.Cell>();
        for(int i=0;i<3000;i+=2){original.put(key(i),AIR);target.put(key(i),i%4==0?STONE:AIR);}
        var data=BuildingScene.Recording.empty(config).capture("base",original,target);BuildingSceneStore.Entry saved;
        try(var store=new BuildingSceneStore(root)){saved=store.publish(data,0);}
        try(var store=new BuildingSceneStore(root)){
            assertEquals(saved,store.get(id));assertEquals(target,store.get(id).draft().base());
            var edited=store.get(id).draft().edit("base",p,"minecraft:air","minecraft:glowstone");store.recordLive(edited,saved.revision());store.flush();
        }
        try(var store=new BuildingSceneStore(root)){assertEquals(GLOW,store.get(id).draft().base().get(p.key()));}
        var dir=root.resolve("building-scenes");var manifest=JsonParser.parseString(Files.readString(dir.resolve(id+".json"))).getAsJsonObject();
        String ref=manifest.getAsJsonObject("draft").getAsJsonObject("base").get("-1,-1,-1").getAsString();var file=dir.resolve(id+".slices").resolve(ref+".json");
        var json=JsonParser.parseString(Files.readString(file)).getAsJsonObject();var positions=json.getAsJsonArray("positions");positions.set(1,positions.get(0));var damaged=json.toString();Files.writeString(file,damaged);
        assertTrue(assertThrows(IOException.class,()->new BuildingSceneStore(root)).getMessage().contains("建筑分片索引无效"));assertEquals(damaged,Files.readString(file));
    }
}
