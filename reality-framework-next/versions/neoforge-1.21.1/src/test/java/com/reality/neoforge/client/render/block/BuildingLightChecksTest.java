package com.reality.neoforge.client.render.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BuildingLightChecksTest {
    @Test void nativeInputsShareOneLeasePerSection(){
        var checks=new BuildingLightChecks();var a=new BlockPos(1,32,1);var b=new BlockPos(2,33,2);
        assertTrue(checks.add(a));assertFalse(checks.add(a));assertFalse(checks.add(b));
        var wave=checks.take();assertEquals(1,wave.sections().size());assertEquals(3,wave.checkCount());assertTrue(checks.isEmpty());
    }
    @Test void newChecksCannotMutateAnActiveWaveAndRequireANewLease(){
        var checks=new BuildingLightChecks();var p=new BlockPos(-1,-17,-33);
        assertTrue(checks.add(p));var active=checks.take();assertTrue(checks.add(p));
        active.sections().clear();assertEquals(1,checks.sectionCount());
        var next=checks.take();assertEquals(SectionPos.of(p).asLong(),next.sections().iterator().nextLong());
        assertEquals(1,next.checkCount());assertTrue(checks.isEmpty());
    }
    @Test void wideNativeWaveHasExactlyItsChangedSectionsAtNegativeAndPositiveCoordinates(){
        var checks=new BuildingLightChecks();
        for(int x=-1000;x<1000;x++)checks.add(new BlockPos(x*16,80,x*32));
        var wave=checks.take();assertEquals(2000,wave.sections().size());assertEquals(2000,wave.checkCount());
        for(int x=-1000;x<1000;x++)assertTrue(wave.sections().contains(SectionPos.of(new BlockPos(x*16,80,x*32)).asLong()));
        assertTrue(checks.isEmpty());assertEquals(0,checks.take().checkCount());
    }
}
