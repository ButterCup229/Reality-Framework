package com.reality.common.creator.building.cache;

import org.junit.jupiter.api.Test;
import java.util.BitSet;
import static org.junit.jupiter.api.Assertions.*;

class BuildingCachePaletteAccessTest {
    @Test void immutablePaletteIndicesMatchPublicStatesAndWireRoundTrip() throws Exception {
        var states=new String[4096];
        for(int i=1;i<4096;i++)states[i]="example:block_"+(i%300);
        var original=new BuildingCacheBlob(states,new BitSet());
        var decoded=BuildingCacheBlob.decode(original.encode());
        assertThrows(UnsupportedOperationException.class,()->decoded.palette().clear());
        assertEquals(0,decoded.paletteIndex(0));
        for(int i=1;i<4096;i++) {
            assertEquals(states[i],decoded.palette().get(decoded.paletteIndex(i)-1));
            assertEquals(original.paletteIndex(i),decoded.paletteIndex(i));
        }
        assertArrayEquals(original.encode(),decoded.encode());
    }
}
