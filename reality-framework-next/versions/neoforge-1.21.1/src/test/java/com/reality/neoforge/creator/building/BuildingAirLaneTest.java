package com.reality.neoforge.creator.building;

import org.junit.jupiter.api.Test;
import java.util.BitSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class BuildingAirLaneTest {
    @Test void mixedWindowHasOneBoundAndNeverTreatsOrdinaryWorkAsCheap() {
        assertTrue(BuildingBulkSection.windowAllows(127,0,false));
        assertTrue(BuildingBulkSection.windowAllows(128,0,true));
        assertFalse(BuildingBulkSection.windowAllows(128,0,false));
        assertTrue(BuildingBulkSection.windowAllows(191,191,true));
        assertFalse(BuildingBulkSection.windowAllows(192,192,true));
        assertTrue(BuildingBulkSection.windowAllows(191,63,true));
        assertFalse(BuildingBulkSection.windowAllows(191,63,false));
        assertFalse(BuildingBulkSection.windowAllows(1,2,true));
    }

    @Test void onlyExactUniformAirStatesQualify() {
        for(String state:Set.of("minecraft:air","minecraft:cave_air","minecraft:void_air"))
            assertTrue(BuildingBulkSection.air(prepared(Set.of(state))));
        assertFalse(BuildingBulkSection.air(prepared(Set.of("minecraft:air","minecraft:stone"))));
        assertFalse(BuildingBulkSection.air(prepared(Set.of("example:air"))));
        assertFalse(BuildingBulkSection.air(prepared(Set.of())));
    }

    private static BuildingBulkSection.Prepared prepared(Set<String> palette) {
        return new BuildingBulkSection.Prepared("",new byte[0],new BitSet(),palette);
    }
}
