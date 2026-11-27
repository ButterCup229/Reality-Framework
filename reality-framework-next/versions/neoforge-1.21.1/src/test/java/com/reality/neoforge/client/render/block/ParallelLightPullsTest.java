package com.reality.neoforge.client.render.block;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LightEngine;
import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class ParallelLightPullsTest {
    @Test void nativeIncreasePairsMatchInOrderIncludingRepeatedRequestsAndSectionEdges() {
        var random = new Random(13821);
        var live = new Long2ObjectOpenHashMap<DataLayer>();
        for (int x=-2; x<=1; x++) for (int y=-2; y<=1; y++) for (int z=-2; z<=1; z++) {
            if (random.nextInt(4)==0) continue;
            var layer = new DataLayer(random.nextInt(16));
            if (random.nextBoolean()) random.nextBytes(layer.getData());
            live.put(SectionPos.asLong(x,y,z),layer);
        }
        long[] positions = new long[3103];
        for (int i=0;i<positions.length;i++)
            positions[i] = i%13==0 ? BlockPos.asLong(-16,-16,15)
                    : BlockPos.asLong(random.nextInt(65)-32,random.nextInt(65)-32,random.nextInt(65)-32);
        var snap = ParallelLightPulls.snapshot(positions,positions.length,live::get);
        assertTrue(ParallelLightPulls.matches(snap,live::get));
        int[] solved = new int[positions.length];
        java.util.stream.IntStream.range(0,4).parallel().forEach(i ->
                ParallelLightPulls.solve(snap,positions,solved,positions.length*i/4,positions.length*(i+1)/4));
        var expected = new LongArrayList(); var actual = new LongArrayList();
        for (int i=0;i<positions.length;i++) {
            for (var d : Direction.values()) {
                long neighbour=BlockPos.offset(positions[i],d);
                var layer=live.get(SectionPos.blockToSection(neighbour));
                if (layer==null) continue;
                int k=layer.get(BlockPos.getX(neighbour)&15,BlockPos.getY(neighbour)&15,BlockPos.getZ(neighbour)&15);
                if (k!=0) { expected.add(neighbour);expected.add(LightEngine.QueueEntry.increaseOnlyOneDirection(k,false,d.getOpposite())); }
            }
            ParallelLightPulls.emit(positions[i],solved[i],(pos,entry)->{actual.add(pos);actual.add(entry);});
        }
        assertEquals(expected,actual);
        long section=SectionPos.asLong(-1,-1,0);
        var changed=new DataLayer(1);live.put(section,changed);
        changed.set(0,0,0,2);
        assertFalse(ParallelLightPulls.matches(snap,live::get));
    }

    @Test void queuedPairsSurvivePageBoundaryAndStopAtFirstWritableEntry() {
        var queue = new ClientLightWorkQueue();
        queue.enqueue(7); // An odd offset forces a position/entry to straddle pages.
        for(int i=0;i<9000;i++){queue.enqueue(i);queue.enqueue(i==8193?2:1);}
        queue.dequeueLong();
        long[] positions=new long[9200];
        assertEquals(8193,queue.copyMatchingPrefix(1,positions));
        assertEquals(18000,queue.size());
        for(int i=0;i<8193;i++){assertEquals(i,positions[i]);assertEquals(i,queue.dequeueLong());assertEquals(1,queue.dequeueLong());}
        assertEquals(0,queue.copyMatchingPrefix(1,positions));
    }

    @Test void validatesRemainingOrderedPairsAfterNativeWorkAdvanced() {
        var queue=new ClientLightWorkQueue();
        long[] original={11,12,12,13}, scratch=new long[8];
        for(long pos:original){queue.enqueue(pos);queue.enqueue(1);}
        queue.dequeueLong();queue.dequeueLong();
        assertTrue(ParallelLightPulls.remainingMatches(queue,1,scratch,original,1));
        assertFalse(ParallelLightPulls.remainingMatches(queue,1,scratch,original,0));
        queue.dequeueLastLong();queue.enqueue(2);
        assertFalse(ParallelLightPulls.remainingMatches(queue,1,scratch,original,1));
        assertEquals(6,queue.size());
    }
}
