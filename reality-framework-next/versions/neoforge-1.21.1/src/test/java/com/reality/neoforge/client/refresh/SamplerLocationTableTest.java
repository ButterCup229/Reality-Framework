package com.reality.neoforge.client.refresh;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SamplerLocationTableTest {
    @Test void reusesTheResolvedLocationNotTheSamplerIndex() {
        var table = new SamplerLocationTable();
        var names = List.of("Sampler0", "Sampler2", "Custom");
        var locations = List.of(14, 0, 37);
        table.capture(7, names, locations);
        for (int i = 0; i < names.size(); i++)
            assertEquals((int) locations.get(i), table.lookup(7, names.get(i), i, names, locations));
    }

    @Test void wrongProgramIndexNameOrTableShapeFallsBack() {
        var table = new SamplerLocationTable();
        var names = List.of("Sampler0");
        var locations = List.of(99);
        table.capture(7, names, locations);
        assertEquals(SamplerLocationTable.MISS, table.lookup(8, "Sampler0", 0, names, locations));
        assertEquals(SamplerLocationTable.MISS, table.lookup(7, "Sampler0", -1, names, locations));
        assertEquals(SamplerLocationTable.MISS, table.lookup(7, "Sampler0", 1, names, locations));
        assertEquals(SamplerLocationTable.MISS, table.lookup(7, "Other", 0, names, locations));
        assertEquals(SamplerLocationTable.MISS, table.lookup(7, "Sampler0", 0, List.of(), locations));
        assertEquals(SamplerLocationTable.MISS, table.lookup(7, "Sampler0", 0, names, List.of()));
    }

    @Test void relinkOfSameProgramAndResourceReloadCannotUsePreviousLocations() {
        var table = new SamplerLocationTable();
        var names = List.of("Sampler0");
        table.capture(7, names, List.of(1));
        table.invalidate();
        assertEquals(SamplerLocationTable.MISS, table.lookup(7, "Sampler0", 0, names, List.of(1)));
        table.capture(7, names, List.of(8));
        assertEquals(8, table.lookup(7, "Sampler0", 0, names, List.of(8)));
        table.capture(8, names, List.of(12));
        assertEquals(SamplerLocationTable.MISS, table.lookup(7, "Sampler0", 0, names, List.of(8)));
        assertEquals(12, table.lookup(8, "Sampler0", 0, names, List.of(12)));
    }

    @Test void mutableListsAreNotTheSnapshotAndThirdPartyChangesFallBack() {
        var names = new ArrayList<>(List.of("A", "B"));
        var locations = new ArrayList<>(List.of(2, 3));
        var table = new SamplerLocationTable();
        table.capture(7, names, locations);
        names.set(0, "B");
        assertEquals(SamplerLocationTable.MISS, table.lookup(7, "B", 0, names, locations));
        names.set(0, "A");
        locations.set(0, 300);
        assertEquals(SamplerLocationTable.MISS, table.lookup(7, "A", 0, names, locations));
    }

    @Test void malformedRebuildInvalidatesPreviouslyUsableTable() {
        var table = new SamplerLocationTable();
        var names = List.of("A");
        for (var bad : List.of(List.<Integer>of(), List.of(-1), Arrays.asList((Integer) null))) {
            table.capture(7, names, List.of(4));
            table.capture(7, names, bad);
            assertEquals(SamplerLocationTable.MISS, table.lookup(7, "A", 0, names, List.of(4)));
        }
        table.capture(0, names, List.of(4));
        assertEquals(SamplerLocationTable.MISS, table.lookup(0, "A", 0, names, List.of(4)));
    }

    @Test void oneLookupDoesNotScanTheNameListOrQueryOtherIndices() {
        var table = new SamplerLocationTable();
        table.capture(7, List.of("A", "B"), List.of(2, 3));
        var names = new java.util.AbstractList<String>() {
            public int size() { return 2; }
            public String get(int index) { assertEquals(1, index); return "B"; }
        };
        var locations = new java.util.AbstractList<Integer>() {
            public int size() { return 2; }
            public Integer get(int index) { assertEquals(1, index); return 3; }
        };
        assertEquals(3, table.lookup(7, "B", 1, names, locations));
    }
}
