package com.reality.neoforge.client.render.block;

import com.reality.neoforge.creator.building.BuildingPendingSet;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.BitSet;
import java.util.HashMap;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class ClientBuildingScenesTest {
    private static volatile long benchmarkChecksum;

    @Test void sectionOwnershipMatchesCellUpdatesAndMeasuresBothPaths() {
        var mask = new BitSet(4096);mask.set(0,4096);
        final int sections = 128;
        var oldTimes = new long[7];var newTimes = new long[7];
        var oldAllocations = new long[7];var newAllocations = new long[7];
        var allocationBean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        for(int round=-2;round<7;round++) {
            var scalar = new HashMap<Long,BuildingPendingSet>();
            var bulk = new HashMap<Long,BuildingPendingSet>();
            long beforeBytes=allocationBean.getThreadAllocatedBytes(thread),started=System.nanoTime();
            for(int x=0;x<sections;x++) {
                var section=SectionPos.of(x,4,0);
                for(int cell=0;cell<4096;cell++)
                    ClientBuildingScenes.updateCellOwnership(scalar,section.relativeToBlockPos((short)cell),true);
            }
            long scalarNanos=System.nanoTime()-started;
            long scalarBytes=allocationBean.getThreadAllocatedBytes(thread)-beforeBytes;
            beforeBytes=allocationBean.getThreadAllocatedBytes(thread);started=System.nanoTime();
            for(int x=0;x<sections;x++)
                ClientBuildingScenes.replaceSectionOwnership(bulk,SectionPos.of(x,4,0),mask);
            long bulkNanos=System.nanoTime()-started;
            long bulkBytes=allocationBean.getThreadAllocatedBytes(thread)-beforeBytes;
            for(int x=0;x<sections;x++) {
                long column=ChunkPos.asLong(x,0);var section=SectionPos.of(x,4,0);
                assertEquals(scalar.get(column).sectionMask(section),bulk.get(column).sectionMask(section));
                benchmarkChecksum+=scalar.get(column).size()+bulk.get(column).size();
            }
            if(round>=0){oldTimes[round]=scalarNanos;newTimes[round]=bulkNanos;
                oldAllocations[round]=scalarBytes;newAllocations[round]=bulkBytes;}
        }
        System.out.println("CACHE_OWNERSHIP_BENCHMARK sections="+sections+" cells="+(sections*4096)
                +" oldNanos="+Arrays.toString(oldTimes)+" bulkNanos="+Arrays.toString(newTimes)
                +" oldAllocatedBytes="+Arrays.toString(oldAllocations)+" bulkAllocatedBytes="+Arrays.toString(newAllocations)
                +" checksum="+benchmarkChecksum);
    }

    @Test void fullReplacementRemovesOldOwnershipAndPreservesOtherSections() {
        var ownership = new HashMap<Long,BuildingPendingSet>();
        var section = SectionPos.of(-2,3,4);
        var neighbor = SectionPos.of(-2,4,4);
        long column = ChunkPos.asLong(-2,4);
        var original = new BitSet(4096);
        original.set(0,4096);
        ClientBuildingScenes.replaceSectionOwnership(ownership,section,original);
        ClientBuildingScenes.replaceSectionOwnership(ownership,neighbor,original);
        var replacement = new BitSet(4096);
        replacement.set(3);replacement.set(4095);
        ClientBuildingScenes.replaceSectionOwnership(ownership,section,replacement);
        replacement.clear();
        assertEquals(4098,ownership.get(column).size());
        assertFalse(ownership.get(column).contains(section.relativeToBlockPos((short)0)));
        assertTrue(ownership.get(column).contains(section.relativeToBlockPos((short)3)));
        assertTrue(ownership.get(column).contains(section.relativeToBlockPos((short)4095)));
        assertEquals(4096,ownership.get(column).sectionSize(neighbor));
        ClientBuildingScenes.replaceSectionOwnership(ownership,section,new BitSet());
        assertEquals(4096,ownership.get(column).size());
        ClientBuildingScenes.replaceSectionOwnership(ownership,neighbor,new BitSet());
        assertTrue(ownership.isEmpty());
    }

    @Test void replacementDoesNotMutateSharedMasksAndRejectsInvalidInputBeforeChangingState() {
        var section = SectionPos.of(1,2,3);
        long column = ChunkPos.asLong(1,3);
        var source = new BuildingPendingSet();source.addSection(section);
        var shared = new BuildingPendingSet();shared.addAll(source);
        var ownership = new HashMap<Long,BuildingPendingSet>();ownership.put(column,shared);
        var one = new BitSet(4096);one.set(17);
        ClientBuildingScenes.replaceSectionOwnership(ownership,section,one);
        assertEquals(4096,source.size());
        assertEquals(1,shared.size());
        var invalid = new BitSet();invalid.set(4096);
        assertThrows(IllegalArgumentException.class,
                ()->ClientBuildingScenes.replaceSectionOwnership(ownership,section,invalid));
        assertEquals(1,shared.size());
        assertTrue(shared.contains(section.relativeToBlockPos((short)17)));
    }
}
