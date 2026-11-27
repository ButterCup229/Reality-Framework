package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingProjectionLocalCellsTest {
    private static final BuildingScene.Cell AIR=new BuildingScene.Cell("minecraft:air");
    private static final BuildingScene.Cell STONE=new BuildingScene.Cell("minecraft:stone");
    private static final BuildingScene.Cell GLASS=new BuildingScene.Cell("minecraft:glass");
    private static Map<String,BuildingScene.Cell> slice(Map<String,BuildingScene.Cell> values,BuildingScene.Pos section){
        var result=BuildingCellMap.copyOf(values).storageSlices().get(section.key());return result==null?Map.of():result;
    }
    private static void equivalent(BuildingScene.ProjectionSlice source,BuildingScene.Pos section){
        var expected=new BuildingScene.Cell[4096];
        source.visit((pos,cell)->expected[(pos.x()&15)<<8|(pos.z()&15)<<4|(pos.y()&15)]=cell);
        var actual=source.localCells(section);assertNotNull(actual);assertArrayEquals(expected,actual);
        Arrays.fill(actual,null);assertArrayEquals(expected,source.localCells(section),"returned cells never mutate the descriptor");
    }
    @Test void clippedBlankStoredAndSelectedLayersMatchExistingVisitor(){
        var random=new Random(82194);var section=new BuildingScene.Pos(-2,-1,3);
        for(int round=0;round<24;round++){
            var originals=new HashMap<String,BuildingScene.Cell>();var first=new HashMap<String,BuildingScene.Cell>();var selected=new HashMap<String,BuildingScene.Cell>();
            for(int i=0;i<4096;i++)if(random.nextInt(8)==0){
                var pos=new BuildingScene.Pos(-32+(i>>8),-16+(i&15),48+((i>>4)&15));
                originals.put(pos.key(),STONE);if(random.nextBoolean())first.put(pos.key(),GLASS);if(random.nextBoolean())selected.put(pos.key(),random.nextBoolean()?AIR:STONE);
            }
            var a=new BuildingScene.Box(new BuildingScene.Pos(-36+random.nextInt(16),-20,44),new BuildingScene.Pos(-12,-3+random.nextInt(8),60));
            var b=new BuildingScene.Box(new BuildingScene.Pos(-29,-12,51),new BuildingScene.Pos(-18,-2,65));
            for(int flags=0;flags<8;flags++){
                boolean same=(flags&1)!=0,firstEmpty=(flags&2)!=0,empty=(flags&4)!=0;
                var original=slice(originals,section);
                var coverage=BuildingProjectionCells.cover(original,section,firstEmpty?a:null,!same&&empty?b:null);
                equivalent(new BuildingScene.ProjectionSlice(coverage,slice(first,section),slice(selected,section),a,b,same,firstEmpty,empty),section);
            }
        }
    }
    @Test void fullAirAndWorldBoundaryAndGenericFallback(){
        for(var pos:List.of(new BuildingScene.Pos(0,64,0),new BuildingScene.Pos(30_000_000,2047,-30_000_000))){
            var section=new BuildingScene.Pos(pos.x()>>4,pos.y()>>4,pos.z()>>4);var box=new BuildingScene.Box(pos,pos);
            var source=new BuildingScene.ProjectionSlice(BuildingProjectionCells.cover(Map.of(),section,box,null),Map.of(),Map.of(),box,box,true,true,true);
            equivalent(source,section);
        }
        var section=new BuildingScene.Pos(0,4,0);var box=new BuildingScene.Box(new BuildingScene.Pos(0,64,0),new BuildingScene.Pos(15,79,15));
        var source=new BuildingScene.ProjectionSlice(BuildingProjectionCells.cover(Map.of(),section,box,null),Map.of(),Map.of(),box,box,true,true,true);
        equivalent(source,section);assertEquals(4096,Arrays.stream(source.localCells(section)).filter(Objects::nonNull).count());
        var generic=new BuildingScene.ProjectionSlice(Map.of("0,64,0",STONE),Map.of(),Map.of(),box,box,true,false,false);
        assertNull(generic.localCells(section),"arbitrary maps keep generic visitor semantics");
    }
    @Test void oneAuthoredLayerClipsEdgesAndPreservesMissingVersusAir()throws Exception{
        var section=new BuildingScene.Pos(-2,-1,3);var cells=new BuildingScene.Cell[4096];
        for(int i=0;i<4096;i++)if(i%11!=0)cells[i]=i%7==0?AIR:i%3==0?GLASS:STONE;
        var original=BuildingCellMap.Slice.compact(new BuildingScene.Pos(-32,-16,48),cells);
        var stored=BuildingPreparedSlice.decode(section.key(),BuildingPreparedSlice.encode(original));
        var random=new Random(63344);
        for(int n=0;n<24;n++){
            var box=new BuildingScene.Box(new BuildingScene.Pos(-36+random.nextInt(14),-20+random.nextInt(14),44+random.nextInt(14)),new BuildingScene.Pos(-11,-1,67));
            equivalent(new BuildingScene.ProjectionSlice(stored,stored,stored,box,box,true,false,false),section);
            var cover=BuildingProjectionCells.cover(stored,section,box,null);
            equivalent(new BuildingScene.ProjectionSlice(cover,stored,stored,box,box,true,true,true),section);
        }
        var fullBox=new BuildingScene.Box(new BuildingScene.Pos(-32,-16,48),new BuildingScene.Pos(-17,-1,63));
        var airCells=new BuildingScene.Cell[4096];for(int i=0;i<4096;i+=3)airCells[i]=AIR;
        var air=BuildingCellMap.Slice.compact(fullBox.min(),airCells);
        air=BuildingPreparedSlice.decode(section.key(),BuildingPreparedSlice.encode(air));
        var covered=BuildingProjectionCells.cover(air,section,fullBox,null);
        var projection=new BuildingScene.ProjectionSlice(covered,air,air,fullBox,fullBox,true,true,true);
        equivalent(projection,section);BuildingDecodedCache.clear();
        assertTrue(Arrays.stream(projection.localCells(section)).allMatch(AIR::equals));assertEquals(0,BuildingDecodedCache.stats().decodes());
    }
}
