package com.reality.neoforge.creator.building;

import net.minecraft.core.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Small correctness fixtures only; the separate large-queue benchmarks are not part of this run. */
class BuildingSectionQueueTest {
    @Test void manifestConsumptionDoesNotMutateOtherViewersOrLeaveStaleChunkEntries(){
        var section=SectionPos.of(-2,3,-4);var source=new BuildingPendingSet();source.addSection(section);
        var next=SectionPos.of(-2,4,-4);source.add(next.relativeToBlockPos((short)21));
        var viewer=new BuildingPendingSet();viewer.addAll(source);
        assertEquals(4096,viewer.sectionSize(section));var mask=viewer.sectionMask(section);mask.clear();assertEquals(4096,viewer.sectionSize(section));
        viewer.removeSection(section);assertEquals(1,viewer.size());assertEquals(4097,source.size());
        viewer.removeSection(section);assertEquals(1,viewer.size());viewer.removeChunk(-2,-4);assertTrue(viewer.isEmpty());
        viewer.addAll(source);assertEquals(4097,viewer.size());
    }
}
