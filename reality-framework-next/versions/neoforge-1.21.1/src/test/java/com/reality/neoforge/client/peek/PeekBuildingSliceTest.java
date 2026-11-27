package com.reality.neoforge.client.peek;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

final class PeekBuildingSliceTest {
    @Test void uniform_small_full_and_overflow_palettes_preserve_every_cell_and_ordinary_terrain(){
        for(int distinct:new int[]{1,2,127,128,255,256,257,4096}){
            int[] values=new int[4096];
            for(int i=100;i<values.length;i++)values[i]=(i%distinct)*270;
            var section=PeekBuildingSlice.pack(values);
            assertTrue(section.matches(values));
            for(int i=0;i<values.length;i++)assertEquals(values[i],section.at(i));
            values[99]=21;
            assertFalse(section.matches(values));assertEquals(0,section.at(99));
        }
    }
}
