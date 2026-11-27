package com.reality.neoforge.client.render.block;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import org.junit.jupiter.api.Test;
import java.util.NoSuchElementException;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class ClientLightWorkQueueTest {
    @Test void emptyReuseFromEitherEndAndPageBoundaries(){
        var queue=new ClientLightWorkQueue();
        for(int round=0;round<4;round++){
            queue.enqueueFirst(17);assertEquals(17,queue.lastLong());assertEquals(17,queue.dequeueLastLong());
            queue.enqueue(23);assertEquals(23,queue.firstLong());assertEquals(23,queue.dequeueLong());
            for(int i=0;i<16385;i++)queue.enqueueFirst(i);
            for(int i=0;i<16385;i++)assertEquals(i,queue.dequeueLastLong());
            assertTrue(queue.isEmpty());queue.finishBatch();
        }
    }
    @Test void streamingPropagationReusesDrainedPagesWithoutGrowingRetention(){
        var queue=new ClientLightWorkQueue();
        for(int i=0;i<32768;i++)queue.enqueue(i);
        int capacity=queue.retainedCapacity();
        for(int i=0;i<1000000;i++){assertEquals(i,queue.dequeueLong());queue.enqueue(i+32768L);}
        assertTrue(queue.retainedCapacity()<=capacity+8192,"sliding window needs at most one spare page");
        for(long i=1000000;i<1032768;i++)assertEquals(i,queue.dequeueLong());
    }
    @Test void randomizedOperationsMatchExistingQueueAcrossWrapAndGrowth() {
        var expected = new LongArrayFIFOQueue();
        var actual = new ClientLightWorkQueue();
        var random = new Random(87193);
        for (int i=0;i<80000;i++) {
            int op=random.nextInt(9);
            if (op<3) { long value=random.nextLong();expected.enqueue(value);actual.enqueue(value); }
            else if (op==3) { long value=random.nextLong();expected.enqueueFirst(value);actual.enqueueFirst(value); }
            else if (op==4&&!expected.isEmpty()) assertEquals(expected.dequeueLong(),actual.dequeueLong());
            else if (op==5&&!expected.isEmpty()) assertEquals(expected.dequeueLastLong(),actual.dequeueLastLong());
            else if (op==6) actual.finishBatch();
            else if (op==7&&i%997==0) {expected.clear();actual.clear();actual.finishBatch();}
            else if (op==8&&i%251==0) {expected.trim();actual.trim();}
            assertEquals(expected.size(),actual.size());
            if (!expected.isEmpty()) {assertEquals(expected.firstLong(),actual.firstLong());assertEquals(expected.lastLong(),actual.lastLong());}
        }
        while(!expected.isEmpty())assertEquals(expected.dequeueLong(),actual.dequeueLong());
        assertThrows(NoSuchElementException.class,actual::dequeueLong);
        assertThrows(NoSuchElementException.class,actual::dequeueLastLong);
    }

    @Test void largeWavePreservesPairsAndOnlyReclaimsWhenEmpty() {
        var queue = new ClientLightWorkQueue();
        for(int i=0;i<400000;i++){queue.enqueue(i);queue.enqueue(~(long)i);}
        int capacity=queue.retainedCapacity();
        queue.finishBatch();
        assertEquals(capacity,queue.retainedCapacity());
        for(int i=0;i<400000;i++){assertEquals(i,queue.dequeueLong());assertEquals(~(long)i,queue.dequeueLong());}
        assertEquals(capacity,queue.retainedCapacity(),"no shrink/copy while draining a wave");
        queue.finishBatch();
        assertTrue(queue.retainedCapacity()<=131072);
        int retained=queue.retainedCapacity();
        for(int round=0;round<8;round++) {
            for(int i=0;i<50000;i++)queue.enqueue(i);
            for(int i=0;i<50000;i++)assertEquals(i,queue.dequeueLong());
            queue.finishBatch();assertEquals(retained,queue.retainedCapacity());
        }
    }
}
