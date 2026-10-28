package com.reality.neoforge.compat.sodium;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SodiumPeekMailboxTest {
    @Test void boundsPendingAndCompletedResults() {
        var disposed=new ArrayList<Integer>();var box=new SodiumPeekMailbox<String,Integer>(2,disposed::add);
        var a=box.reserve("a");var b=box.reserve("b");
        assertNull(box.reserve("a"));assertNull(box.reserve("c"));
        box.complete(a,1);assertNull(box.reserve("c"));
        assertEquals(1,box.poll().value());assertNotNull(box.reserve("c"));box.close();
        box.complete(b,2);assertEquals(List.of(2),disposed);
    }
    @Test void editsKeepCapacityUntilOldWorkFinishes() {
        var disposed=new ArrayList<Integer>();var box=new SodiumPeekMailbox<String,Integer>(1,disposed::add);
        var first=box.reserve("a");box.invalidate("a");
        for(int i=0;i<100;i++)assertNull(box.reserve("a"));
        box.complete(first,1);assertNull(box.poll());assertEquals(List.of(1),disposed);
        var latest=box.reserve("a");box.complete(latest,2);assertEquals(2,box.poll().value());box.close();
    }
    @Test void invalidationAlsoRejectsAlreadyQueuedResults() {
        var disposed=new ArrayList<Integer>();var box=new SodiumPeekMailbox<String,Integer>(2,disposed::add);
        box.complete(box.reserve("a"),1);box.complete(box.reserve("b"),2);box.invalidateAll();
        assertNull(box.poll());assertEquals(List.of(1,2),disposed);assertEquals(0,box.size());
    }
    @Test void closeCancelsAndDisposesExactlyOnceWithoutWaiting() {
        var disposed=new ArrayList<Integer>();var box=new SodiumPeekMailbox<String,Integer>(2,disposed::add);
        var a=box.reserve("a");var b=box.reserve("b");var cancels=new AtomicInteger();
        box.bind(a,cancels::incrementAndGet);box.bind(b,cancels::incrementAndGet);box.complete(a,1);
        box.close();box.close();box.complete(b,2);
        assertEquals(2,cancels.get());assertEquals(List.of(1,2),disposed);assertNull(box.poll());assertNull(box.reserve("c"));
    }
    @Test void lateBindCancelsTheJobAndLateOutputIsReleased() {
        var disposed=new ArrayList<Integer>();var box=new SodiumPeekMailbox<String,Integer>(1,disposed::add);
        var a=box.reserve("a");box.close();var cancels=new AtomicInteger();box.bind(a,cancels::incrementAndGet);box.complete(a,1);
        assertEquals(1,cancels.get());assertEquals(List.of(1),disposed);
    }
    @Test void closeRacingWorkerCompletionNeverLeaks() throws Exception {
        for(int i=0;i<100;i++) {
            var released=new AtomicInteger();var box=new SodiumPeekMailbox<String,Integer>(1,v->released.incrementAndGet());
            var ticket=box.reserve("a");var start=new CountDownLatch(1);
            var worker=new Thread(()->{try{start.await();box.complete(ticket,1);}catch(InterruptedException e){throw new AssertionError(e);}});
            worker.start();start.countDown();box.close();worker.join(1000);
            assertFalse(worker.isAlive());assertEquals(1,released.get());assertNull(box.poll());
        }
    }
}
