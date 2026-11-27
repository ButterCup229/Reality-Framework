package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingUniformStorageTest {
    private static final BuildingScene.Cell AIR=new BuildingScene.Cell("minecraft:air");
    private static final BuildingScene.Cell STONE=new BuildingScene.Cell("minecraft:stone");

    @Test void everyCoordinateAndMapOperationMatchesMaterializedReference() {
        for(int sx:List.of(-3,0,2))for(int sy:List.of(-128,-1,127)){
            var expected=new HashMap<String,BuildingScene.Cell>();
            for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++)
                expected.put((sx*16+x)+","+(sy*16+y)+","+(-32+z),STONE);
            var actual=BuildingCellMap.uniformSection(sx,sy,-2,STONE);
            assertEquals(expected,actual);assertEquals(actual,expected);assertEquals(expected.hashCode(),actual.hashCode());
            assertEquals(expected.keySet(),actual.keySet());assertEquals(4096,actual.values().size());
            expected.forEach((k,v)->assertEquals(v,actual.get(k)));
            var slice=actual.storageSlices().get(sx+","+sy+",-2");
            assertEquals(Set.of(STONE),slice.kinds());assertTrue(slice.inSection(new BuildingScene.Pos(sx,sy,-2)));
            var mask=slice.positionMask();assertEquals(4096,mask.cardinality());mask.clear();assertEquals(4096,slice.positionMask().cardinality());
            for(Object key:Arrays.asList(null,42,"invalid","01,0,0","+1,0,0","0,9999999999999,0"))assertNull(slice.get(key));
            assertNull(actual.get((sx*16-1)+","+(sy*16)+",-32"));
        }
    }
    @Test void firstEditAndFurtherEditsPreserveOldSnapshotsAndOnlyMissingSemantics() {
        var original=BuildingCellMap.uniformSection(-1,0,0,AIR);
        var neighbor=BuildingCellMap.uniformSection(0,0,0,STONE);
        var parts=new HashMap<>(original.storageSlices());parts.putAll(neighbor.storageSlices());
        var before=BuildingCellMap.fromSlices(parts);
        assertSame(before,before.with(Map.of("-1,0,0",AIR),false));
        assertSame(before,before.with(Map.of("-1,0,0",STONE),true));
        var changed=before.with(Map.of("-1,0,0",STONE,"-16,15,15",STONE),false);
        assertEquals(AIR,before.get("-1,0,0"));assertEquals(STONE,changed.get("-1,0,0"));
        assertEquals(8192,changed.size());assertSame(before.storageSlices().get("0,0,0"),changed.storageSlices().get("0,0,0"));
        var restored=changed.with(Map.of("-1,0,0",AIR,"-16,15,15",AIR),false);assertEquals(before,restored);
        var extended=changed.with(Map.of("16,0,0",STONE,"-1,0,0",AIR),true);
        assertEquals(STONE,extended.get("-1,0,0"));assertEquals(STONE,extended.get("16,0,0"));assertEquals(8193,extended.size());
    }
    @Test void randomizedEditsAgreeWithOrdinaryMapWithoutMutatingTheInput() {
        var actual=BuildingCellMap.uniformSection(-1,-1,-1,AIR);
        var original=actual;var expected=new HashMap<String,BuildingScene.Cell>(actual);var random=new Random(89113);
        for(int round=0;round<50;round++){
            var changes=new HashMap<String,BuildingScene.Cell>();
            for(int n=0;n<32;n++)changes.put((-16+random.nextInt(20))+","+(-16+random.nextInt(16))+","+(-16+random.nextInt(16)),random.nextBoolean()?AIR:STONE);
            boolean missing=round%3==0;
            changes.forEach((k,v)->{if(missing)expected.putIfAbsent(k,v);else expected.put(k,v);});
            actual=actual.with(changes,missing);assertEquals(expected,actual);
        }
        assertEquals(4096,original.size());assertEquals(Set.of(AIR),original.kinds());
    }
    @Test void completeSectionMustFitCoordinateBoundsAndRemainImmutable() {
        assertThrows(IllegalArgumentException.class,()->BuildingCellMap.uniformSection(30_000_000>>4,0,0,AIR));
        assertThrows(IllegalArgumentException.class,()->BuildingCellMap.uniformSection(0,128,0,AIR));
        var map=BuildingCellMap.uniformSection(0,0,0,AIR);
        assertThrows(UnsupportedOperationException.class,()->map.put("0,0,0",STONE));
        assertThrows(UnsupportedOperationException.class,()->map.entrySet().iterator().next().setValue(STONE));
    }
}
