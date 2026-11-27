package com.reality.neoforge.client.render.block;
import com.reality.neoforge.creator.building.BuildingPendingSet;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class ClientAirOwnershipTest {
    @Test void unchangedOwnershipDoesNothingAndLeavingCoveragePreservesOtherSections(){
        var map=new HashMap<Long,BuildingPendingSet>();var section=SectionPos.of(-3,4,6);var neighbor=SectionPos.of(-3,5,6);
        var empty=new BitSet(4096);var mask=new BitSet(4096);mask.set(7);mask.set(4095);
        assertFalse(ClientBuildingScenes.replaceSectionOwnershipIfChanged(map,section,empty));assertTrue(map.isEmpty());
        assertTrue(ClientBuildingScenes.replaceSectionOwnershipIfChanged(map,section,mask));
        ClientBuildingScenes.replaceSectionOwnership(map,neighbor,mask);
        var retained=map.get(ChunkPos.asLong(-3,6));
        assertFalse(ClientBuildingScenes.replaceSectionOwnershipIfChanged(map,section,mask));assertSame(retained,map.get(ChunkPos.asLong(-3,6)));
        assertTrue(ClientBuildingScenes.replaceSectionOwnershipIfChanged(map,section,empty));assertEquals(mask,retained.sectionMask(neighbor));
        assertFalse(ClientBuildingScenes.replaceSectionOwnershipIfChanged(map,section,empty));
        assertEquals(2,mask.cardinality());
        assertTrue(ClientBuildingScenes.replaceSectionOwnershipIfChanged(map,neighbor,empty));assertTrue(map.isEmpty());
    }
}
