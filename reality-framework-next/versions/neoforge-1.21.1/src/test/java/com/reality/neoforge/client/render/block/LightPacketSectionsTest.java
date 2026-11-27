package com.reality.neoforge.client.render.block;

import java.util.*;
import com.reality.neoforge.creator.building.BuildingPendingSet;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LightPacketSectionsTest {
    private static BitSet bits(int... values){var result=new BitSet();for(int v:values)result.set(v);return result;}
    @Test void includesEmptyUpdatesAndBorderHaloWithoutMutatingPacket(){
        var sky=bits(0);var block=bits(5);var emptySky=bits(10);var emptyBlock=bits(25,40);
        var result=LightPacketSections.withHalo(26,sky,block,emptySky,emptyBlock);
        assertEquals(bits(0,1,4,5,6,9,10,11,24,25),result);
        assertEquals(bits(25,40),emptyBlock);
        assertTrue(LightPacketSections.withHalo(26,new BitSet()).isEmpty());
    }
    @Test void repairsOnlyOwnedCellsInAffectedSectionsAndRetainsNeighborColumns(){
        var ownership=new HashMap<Long,BuildingPendingSet>();
        for(int x=-1;x<=2;x++){
            var owned=new BuildingPendingSet();owned.addSection(SectionPos.of(x,-4,0));owned.addSection(SectionPos.of(x,0,0));
            ownership.put(ChunkPos.asLong(x,0),owned);
        }
        var seen=new HashSet<SectionPos>();
        ClientBuildingScenes.visitRepairs(ownership,0,0,-5,bits(1),(s,m)->{seen.add(s);assertEquals(4096,m.cardinality());m.clear();});
        assertEquals(Set.of(SectionPos.of(-1,-4,0),SectionPos.of(0,-4,0),SectionPos.of(1,-4,0)),seen);
        assertEquals(8192,ownership.get(ChunkPos.asLong(0,0)).size());
    }
}
