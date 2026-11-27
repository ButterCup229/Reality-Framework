package com.reality.common.creator.building;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingPaletteStorageTest {
    @TempDir Path data;
    private static final BuildingScene.Cell AIR=new BuildingScene.Cell("minecraft:air");
    private static final BuildingScene.Cell STONE=new BuildingScene.Cell("minecraft:stone");
    private static final BuildingScene.Cell GLOW=new BuildingScene.Cell("minecraft:glowstone");
    private static String key(int i,int sx,int sy,int sz){return (sx*16+(i>>8))+","+(sy*16+(i>>4&15))+","+(sz*16+(i&15));}

    @Test void completePaletteMatchesOrdinaryMapAtEveryPositionAndOwnsItsInputs(){
        var random=new Random(141126);
        for(int sy:List.of(-128,-1,127)){
            var palette=new ArrayList<>(List.of(AIR,STONE,GLOW));var values=new int[4096];
            var expected=new HashMap<String,BuildingScene.Cell>();
            for(int i=0;i<4096;i++){values[i]=random.nextInt(2);expected.put(key(i,-2,sy,1),palette.get(values[i]));}
            var actual=BuildingCellMap.paletteSection(-2,sy,1,palette,values);
            Arrays.fill(values,2);palette.clear();
            assertEquals(expected,actual);assertEquals(actual,expected);assertEquals(expected.hashCode(),actual.hashCode());
            assertEquals(expected.keySet(),actual.keySet());assertEquals(expected.values().stream().filter(STONE::equals).count(),actual.values().stream().filter(STONE::equals).count());
            expected.forEach((k,v)->assertEquals(v,actual.get(k)));
            assertEquals(Set.of(AIR,STONE),actual.kinds(),"Unused palette entries are not block kinds");
            var slice=actual.storageSlices().get("-2,"+sy+",1");
            assertTrue(slice.inSection(new BuildingScene.Pos(-2,sy,1)));assertFalse(slice.inSection(new BuildingScene.Pos(-1,sy,1)));
            assertEquals(4096,slice.positionMask().cardinality());var mask=slice.positionMask();mask.clear();assertEquals(4096,slice.positionMask().cardinality());
            for(Object invalid:Arrays.asList(null,42,"invalid","-032,0,16","+1,0,0","0,9999999999999,0"))assertNull(slice.get(invalid));
            assertNull(actual.get("-33,"+(sy*16)+",16"));
            assertThrows(UnsupportedOperationException.class,()->actual.entrySet().iterator().next().setValue(GLOW));
        }
    }
    @Test void randomizedEditsAndOnlyMissingPreserveOldAndNeighborSlices(){
        int[] values=new int[4096];for(int i=0;i<4096;i++)values[i]=i%2;
        var packed=BuildingCellMap.paletteSection(-1,-1,-1,List.of(AIR,STONE),values);
        var neighbor=BuildingCellMap.uniformSection(0,-1,-1,GLOW);
        var parts=new HashMap<>(packed.storageSlices());parts.putAll(neighbor.storageSlices());
        var original=BuildingCellMap.fromSlices(parts);var actual=original;var expected=new HashMap<String,BuildingScene.Cell>(original);
        assertSame(original,original.with(Map.of("-16,-16,-16",GLOW),true));
        assertSame(original,original.with(Map.of("-16,-16,-16",AIR),false));
        var random=new Random(141127);
        for(int round=0;round<40;round++){
            var edits=new HashMap<String,BuildingScene.Cell>();
            for(int n=0;n<24;n++)edits.put(key(random.nextInt(4096),-1,-1,-1),random.nextBoolean()?GLOW:AIR);
            boolean missing=round%4==0;edits.forEach((k,v)->{if(missing)expected.putIfAbsent(k,v);else expected.put(k,v);});
            actual=actual.with(edits,missing);assertEquals(expected,actual);
            assertSame(original.storageSlices().get("0,-1,-1"),actual.storageSlices().get("0,-1,-1"));
        }
        assertEquals(packed,BuildingCellMap.fromSlices(Map.of("-1,-1,-1",original.storageSlices().get("-1,-1,-1"))));
    }
    @Test void invalidCompletePaletteCannotCreateAnOutOfBoundsOrMutableSlice(){
        assertThrows(IllegalArgumentException.class,()->BuildingCellMap.paletteSection(0,0,0,List.of(AIR),new int[4095]));
        var bad=new int[4096];bad[4095]=-1;
        assertThrows(IllegalArgumentException.class,()->BuildingCellMap.paletteSection(0,0,0,List.of(AIR),bad));
        bad[4095]=1;assertThrows(IllegalArgumentException.class,()->BuildingCellMap.paletteSection(0,0,0,List.of(AIR),bad));
        assertThrows(IllegalArgumentException.class,()->BuildingCellMap.paletteSection(30_000_000>>4,0,0,List.of(AIR),new int[4096]));
    }
    private record Fixture(String id,Path directory,BuildingSceneStore.Entry expected,Path part){}
    private Fixture fixture(boolean runs)throws Exception{
        var directory=data.resolve(runs?"runs":"flat");String id=UUID.randomUUID().toString();
        var cfg=new BuildingScene.Config(id,"palette","minecraft:overworld",new BuildingScene.Box(new BuildingScene.Pos(-16,-16,-16),new BuildingScene.Pos(-1,-1,-1)),0,List.of());
        var original=new HashMap<String,BuildingScene.Cell>();var base=new HashMap<String,BuildingScene.Cell>();
        for(int i=0;i<4096;i++){String key=key(i,-1,-1,-1);original.put(key,AIR);base.put(key,(runs?i/1024:i)%2==0?STONE:GLOW);}
        BuildingSceneStore.Entry saved;
        try(var store=new BuildingSceneStore(directory)){saved=store.publish(BuildingScene.Recording.empty(cfg).capture("base",original,base),0);}
        var json=JsonParser.parseString(Files.readString(directory.resolve("building-scenes").resolve(id+".json"))).getAsJsonObject();
        String ref=json.getAsJsonObject("draft").getAsJsonObject("base").get("-1,-1,-1").getAsString();
        return new Fixture(id,directory,saved,directory.resolve("building-scenes").resolve(id+".slices").resolve(ref+".json"));
    }
    @Test void rawAndRleDiskSlicesRemainEqualAfterLoadEditAndSecondLoad()throws Exception{
        for(boolean runs:List.of(false,true)){
            var f=fixture(runs);var json=JsonParser.parseString(Files.readString(f.part)).getAsJsonObject();
            assertTrue(json.has(runs?"runs":"values"));assertEquals(1,json.get("sliceFormat").getAsInt());
            BuildingSceneStore.Entry changed;
            try(var store=new BuildingSceneStore(f.directory)){
                var loaded=store.get(f.id);assertEquals(f.expected,loaded);assertSame(loaded.draft(),loaded.published());
                var base=new HashMap<>(loaded.draft().base());base.put("-16,-16,-16",AIR);
                var next=loaded.draft().capture("base",loaded.draft().original(),base);
                changed=store.save(next,loaded.revision());
                assertEquals(STONE,loaded.draft().base().get("-16,-16,-16"));
            }
            try(var store=new BuildingSceneStore(f.directory)){assertEquals(changed,store.get(f.id));}
        }
    }
    @Test void corruptedRawAndRleIndicesStillFailAndPreserveFiles()throws Exception{
        for(boolean runs:List.of(false,true)){
            var f=fixture(runs);var json=JsonParser.parseString(Files.readString(f.part)).getAsJsonObject();
            json.getAsJsonArray(runs?"runs":"values").set(runs?1:4095,new JsonPrimitive(-1));
            String damaged=json.toString();Files.writeString(f.part,damaged);
            var error=assertThrows(IOException.class,()->new BuildingSceneStore(f.directory));
            assertTrue(error.getMessage().contains(runs?"建筑分片游程越界":"建筑分片索引无效"));
            assertEquals(damaged,Files.readString(f.part));
        }
    }
}
