package com.reality.neoforge.client.render.block;

import com.reality.neoforge.creator.building.BuildingPendingSet;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativeVisualLightingTest {
    @Test void actualClientUnloadKeepsOtherColumnsAndAllowsReentry() {
        NativeVisualLighting.clear();
        try {
            var source=new BuildingPendingSet();
            for(int x=-16;x<32;x++)for(int z=0;z<16;z++)for(int y=-16;y<16;y++)source.add(new BlockPos(x,y,z));
            NativeVisualLighting.enqueueAll(source);
            assertEquals("pending=24576, scanSections=0, processed=0",NativeVisualLighting.stats());
            NativeVisualLighting.unload(100,100); // An unloaded distant column must be a cheap no-op.
            NativeVisualLighting.unload(-1,0);
            assertEquals("pending=16384, scanSections=0, processed=0",NativeVisualLighting.stats());
            assertEquals(24576,source.size(),"client queue cannot mutate active building index");
            NativeVisualLighting.enqueueAll(source);
            NativeVisualLighting.enqueue(BlockPos.ZERO); // Duplicate light notifications coalesce.
            assertEquals("pending=24576, scanSections=0, processed=0",NativeVisualLighting.stats());
        } finally {NativeVisualLighting.clear();}
    }
}
