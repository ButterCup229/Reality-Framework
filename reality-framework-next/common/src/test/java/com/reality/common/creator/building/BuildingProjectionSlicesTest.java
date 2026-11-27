package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingProjectionSlicesTest {
    @Test void cachedCoverageRetainsCoordinateValidationAndSnapshotOwnership(){
        var stone=new BuildingScene.Cell("minecraft:stone");
        var section=new BuildingScene.Pos(0,0,0);
        var first=new BuildingScene.Box(new BuildingScene.Pos(0,0,0),new BuildingScene.Pos(2,1,1));
        var second=new BuildingScene.Box(new BuildingScene.Pos(1,0,0),new BuildingScene.Pos(4,2,1));
        for(String key:List.of("+1,0,0","01,0,0","-0,0,0")){
            var invalid=Map.of(key,stone);
            assertThrowsExactly(IllegalArgumentException.class,()->BuildingCellMap.copyOf(invalid));
            assertThrowsExactly(IllegalArgumentException.class,()->BuildingProjectionCells.cover(invalid,section,first,second));
        }
        var stored=Map.of("2,0,0",stone,"15,15,15",stone);
        var original=BuildingCellMap.copyOf(stored);
        var slice=original.storageSlices().get(section.key());
        var expected=BuildingProjectionCells.cover(stored,section,first,second);

        for(int attempt=0;attempt<3;attempt++){
            var actual=BuildingProjectionCells.cover(slice,section,first,second);
            assertEquals(new HashMap<>(expected),new HashMap<>(actual));
            assertEquals(expected.size(),actual.size());
            assertEquals(actual.size(),actual.entrySet().stream().count());
            assertEquals("minecraft:air",actual.get("1,0,0").block());
            var positions=slice.positionMask(section);
            assertEquals(2,positions.cardinality());
            positions.clear();
            assertEquals(2,slice.positionMask().cardinality());
        }
        var updated=original.with(Map.of("1,0,0",stone),false).storageSlices().get(section.key());
        assertEquals(3,updated.positionMask(section).cardinality());
        assertEquals(2,slice.positionMask(section).cardinality());
        assertEquals(stored,slice);
    }

    @Test void cachedPartialCoverageMatchesGenericMapForClippedAndOverlappingBoxes(){
        var random=new Random(93411);
        var stone=new BuildingScene.Cell("minecraft:stone");
        var section=new BuildingScene.Pos(-2,-1,1);
        var stored=new LinkedHashMap<String,BuildingScene.Cell>();
        for(int x=-32;x<-16;x++)for(int y=-16;y<0;y++)for(int z=16;z<32;z++){
            if(random.nextInt(4)!=0)stored.put(new BuildingScene.Pos(x,y,z).key(),stone);
        }
        var slice=BuildingCellMap.copyOf(stored).storageSlices().get(section.key());
        for(int attempt=0;attempt<20;attempt++){
            var first=new BuildingScene.Box(new BuildingScene.Pos(-40+random.nextInt(20),-24+random.nextInt(20),8+random.nextInt(20)),new BuildingScene.Pos(-12,4,36));
            var second=attempt%3==0?null:new BuildingScene.Box(new BuildingScene.Pos(-30,-8,18),new BuildingScene.Pos(-25+random.nextInt(10),-2,25+random.nextInt(10)));
            var expected=BuildingProjectionCells.cover(stored,section,first,second);
            var actual=BuildingProjectionCells.cover(slice,section,first,second);
            assertEquals(expected.size(),actual.size());
            assertEquals(new HashMap<>(expected),new HashMap<>(actual));
        }
        var otherSection=new BuildingScene.Pos(-1,-1,1);
        var wide=new BuildingScene.Box(new BuildingScene.Pos(-40,-24,8),new BuildingScene.Pos(4,4,40));
        assertEquals(BuildingProjectionCells.cover(stored,otherSection,wide,null).size(),
                BuildingProjectionCells.cover(slice,otherSection,wide,null).size(),"mismatched caller section retains the generic counting behavior");
    }

    @Test void positionMasksMatchPartialCoverageAndOwnTheirReturnedBits(){
        var cell=new BuildingScene.Cell("minecraft:stone");
        var stored=Map.of("-32,0,-32",cell,"-20,7,-26",cell,"-17,15,-17",cell);
        var slice=BuildingCellMap.copyOf(stored).storageSlices().get("-2,0,-2");
        var first=new BuildingScene.Box(new BuildingScene.Pos(-31,4,-30),new BuildingScene.Pos(-21,12,-19));
        var second=new BuildingScene.Box(new BuildingScene.Pos(-25,8,-27),new BuildingScene.Pos(-17,15,-17));
        var covered=BuildingProjectionCells.cover(slice,new BuildingScene.Pos(-2,0,-2),first,second);
        var descriptor=new BuildingScene.ProjectionSlice(covered,slice,Map.of(),first,second,false,true,true);
        var expected=new BitSet(4096);
        for(String key:covered.keySet()){var pos=BuildingScene.Pos.parse(key);expected.set((pos.x()&15)<<8|(pos.z()&15)<<4|(pos.y()&15));}
        assertEquals(expected,descriptor.positionMask());
        var returned=descriptor.positionMask();returned.clear();
        assertEquals(expected,descriptor.positionMask(),"caller cannot alter descriptor coverage");
        var storedMask=slice.positionMask();storedMask.clear();
        assertEquals(3,slice.positionMask().cardinality(),"caller cannot alter shared stored mask");
        assertEquals(stored,slice);
        assertTrue(descriptor.positionMask().get(0),"stored point outside both boxes remains in the index");
        var recreated=new BuildingScene.ProjectionSlice(BuildingProjectionCells.cover(slice,new BuildingScene.Pos(-2,0,-2),first,second),slice,Map.of(),first,second,false,true,true);
        assertEquals(descriptor,recreated,"derived masks do not change source identity");
    }

    @Test void positionMaskClipsAtSupportedWorldLimits(){
        var point=new BuildingScene.Pos(30_000_000,2047,-30_000_000);
        var box=new BuildingScene.Box(point,point);
        var section=new BuildingScene.Pos(point.x()>>4,point.y()>>4,point.z()>>4);
        var cells=BuildingProjectionCells.cover(Map.of(),section,box,null);
        var descriptor=new BuildingScene.ProjectionSlice(cells,Map.of(),Map.of(),box,box,true,true,true);
        var mask=descriptor.positionMask();
        assertEquals(1,mask.cardinality());
        assertTrue(mask.get((point.x()&15)<<8|(point.z()&15)<<4|(point.y()&15)));
    }

    @Test void partialSliceMembershipAndBlankCoverageRetainStoredValues(){
        var stone=new BuildingScene.Cell("minecraft:stone");
        var stored=new LinkedHashMap<String,BuildingScene.Cell>();
        for(int x=-16;x<0;x++)for(int y=64;y<80;y++)for(int z=0;z<16;z++){
            if((x+y+z)%4!=0)stored.put(new BuildingScene.Pos(x,y,z).key(),stone);
        }
        var slice=BuildingCellMap.copyOf(stored).storageSlices().get("-1,4,0");
        assertTrue(slice.containsKey(new String("-16,64,1")));
        assertFalse(slice.containsKey("-16,64,0"));
        assertFalse(slice.containsKey("malformed"));
        assertFalse(slice.containsKey(null));
        assertFalse(slice.containsKey(3));
        var box=new BuildingScene.Box(new BuildingScene.Pos(-16,64,0),new BuildingScene.Pos(-1,79,15));
        var covered=BuildingProjectionCells.cover(slice,new BuildingScene.Pos(-1,4,0),box,null);
        var projected=new HashMap<String,BuildingScene.Cell>();
        var source=new BuildingScene.ProjectionSlice(covered,slice,Map.of(),box,box,true,true,true);
        source.visit((position,cell)->assertNull(projected.put(position.key(),cell),"each covered coordinate occurs once"));
        assertEquals(4096,projected.size());
        assertEquals(3072,slice.size());
        assertEquals(1024,projected.values().stream().filter(cell->cell.block().equals("minecraft:air")).count());
        stored.forEach((key,value)->assertEquals(value,projected.get(key)));
        assertEquals(stored,slice,"projection does not alter the captured original");
    }

    @Test void lazySectionsMatchOldSelectionForRangesAirAndNegativeCoordinates(){
        var box=new BuildingScene.Box(new BuildingScene.Pos(-20,-17,-2),new BuildingScene.Pos(20,17,2));
        String other=UUID.randomUUID().toString(),third=UUID.randomUUID().toString();
        var partial=new BuildingScene.Box(new BuildingScene.Pos(-4,0,-2),new BuildingScene.Pos(19,17,2));
        var c=new BuildingScene.Config(UUID.randomUUID().toString(),"sections","minecraft:overworld",box,0,List.of(new BuildingScene.Phase(other,"air",0,"all",List.of(),partial,true),new BuildingScene.Phase(third,"overlay",0,"all",List.of(),box,false)),new BuildingScene.Flow(List.of(),List.of()),false);
        var cells=new HashMap<String,BuildingScene.Cell>();for(int x=-20;x<=20;x++)for(int y=-17;y<=17;y++)for(int z=-2;z<=2;z++)cells.put(new BuildingScene.Pos(x,y,z).key(),new BuildingScene.Cell("minecraft:stone"));
        var r=BuildingScene.Recording.empty(c).capture("base",cells,cells).edit(other,new BuildingScene.Pos(0,0,0),"minecraft:stone","minecraft:glass").edit(third,new BuildingScene.Pos(0,0,0),"minecraft:stone","minecraft:glass");
        for(String phase:List.of("base",other,third)){
            var projected=new HashMap<String,BuildingScene.Cell>();r.projectionSlices(phase).values().forEach(s->s.visit((p,cell)->projected.put(p.key(),cell)));
            assertEquals(r.selectedCells(phase),projected);
        }
        var before=r.projectionSlices("base");var after=r.projectionSlices(third);
        assertEquals(1,before.keySet().stream().filter(k->!before.get(k).equals(after.get(k))).count());
        var edited=r.edit("base",new BuildingScene.Pos(0,0,0),"minecraft:stone","minecraft:glass").projectionSlices("base");
        assertEquals(1,before.keySet().stream().filter(k->!before.get(k).equals(edited.get(k))).count());
    }
}
