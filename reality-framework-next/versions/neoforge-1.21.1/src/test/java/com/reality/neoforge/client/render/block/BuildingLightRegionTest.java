package com.reality.neoforge.client.render.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class BuildingLightRegionTest {
    @Test void incompleteNeighborsReplayOnlyTheirChangedInputsAndNewEditsAreNotLost() {
        var region = new BuildingLightRegion(2);
        var west = SectionPos.of(-5, 4, 1);
        var east = SectionPos.of(2, 4, 1);
        region.section(west.asLong()).set(0);
        region.section(east.asLong()).set(0);
        var edge = it.unimi.dsi.fastutil.longs.LongOpenHashSet.of(ChunkPos.asLong(-6, 1));
        var affected = region.newNativeInputs(edge);
        assertEquals(Set.of(ChunkPos.asLong(-5, 1)), affected);
        var visited = new HashSet<BlockPos>();
        region.visit(affected, p -> visited.add(p.immutable()));
        assertEquals(Set.of(west.origin()), visited);
        assertTrue(region.newNativeInputs(edge).isEmpty());
        region.section(east.asLong()).set(1);
        assertTrue(region.newNativeInputs(edge).isEmpty());
        region.section(west.asLong()).set(1);
        assertEquals(affected, region.newNativeInputs(edge));
    }
    @Test void negativeCoordinatesAndDifferentHeightsKeepTheirExactNativeCheck(){
        var region=new BuildingLightRegion(40);
        var a=SectionPos.of(-1,-4,8);
        var b=SectionPos.of(-1,15,8);
        region.section(a.asLong()).set((14<<8)|(9<<4)|3);
        region.section(b.asLong()).set((2<<8)|(1<<4)|15);
        var actual=new HashSet<BlockPos>();
        region.visit(pos->actual.add(pos.immutable()));
        assertEquals(Set.of(new BlockPos(-2,-61,137),new BlockPos(-14,255,129)),actual);
        assertEquals(1,region.columns.size());
        assertEquals(ChunkPos.asLong(-1,1),BuildingLightRegion.tile(-1,8));
    }

    @Test void bothBordersGrowWhenAnotherColumnArrivesAndContinuousEditsCanProceed(){
        var region=new BuildingLightRegion(40);
        region.section(SectionPos.asLong(7,-2,0)).set(0);
        assertEquals(9,region.output().size());
        assertEquals(25,region.read().size());
        var read=region.read();
        region.section(SectionPos.asLong(7,5,0));
        assertSame(read,region.read());
        region.section(SectionPos.asLong(6,5,0));
        assertNotSame(read,region.read());
        assertTrue(region.read().contains(ChunkPos.asLong(4,2)));
        assertTrue(region.canWait(41));
        region.lastTick=60;
        assertFalse(region.canWait(60));
    }

    @Test void workerPagesDisposeOfInterruptedWorkAndReuseTheSameOwnerQueues()throws Exception{
        var first=ClientLightWorkQueue.workerPair();
        for(int i=0;i<500000;i++)first[0].enqueue(i);
        first[1].enqueue(128);
        ClientLightWorkQueue.finishWorker();
        assertTrue(first[0].isEmpty()&&first[1].isEmpty());
        assertTrue(first[0].retainedCapacity()<=131072);
        assertSame(first,ClientLightWorkQueue.workerPair());
        try(var pool=java.util.concurrent.Executors.newSingleThreadExecutor()){
            assertNotSame(first,pool.submit(ClientLightWorkQueue::workerPair).get());
        }
    }
}
