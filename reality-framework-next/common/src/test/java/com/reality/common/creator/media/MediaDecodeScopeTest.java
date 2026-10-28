package com.reality.common.creator.media;

import org.junit.jupiter.api.Test;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class MediaDecodeScopeTest {
    @Test void closingOnePlaybackImmediatelyFreesItsQueuedSlotWithoutCancellingOthers()throws Exception{
        var executor=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(2));
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var completed=new CountDownLatch(2);
        var old=new MediaDecodeScope(executor);var current=new MediaDecodeScope(executor);var cancelledCalls=new AtomicInteger();
        try{
            executor.execute(()->{entered.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}});
            assertTrue(entered.await(2,TimeUnit.SECONDS));old.execute(cancelledCalls::incrementAndGet);current.execute(completed::countDown);
            assertEquals(2,executor.getQueue().size());old.close();assertEquals(1,executor.getQueue().size());assertTrue(old.closed());
            current.execute(completed::countDown);assertEquals(2,executor.getQueue().size());release.countDown();assertTrue(completed.await(2,TimeUnit.SECONDS));
            assertEquals(0,cancelledCalls.get());assertThrows(RejectedExecutionException.class,()->old.execute(cancelledCalls::incrementAndGet));
        }finally{release.countDown();old.close();current.close();executor.shutdownNow();assertTrue(executor.awaitTermination(2,TimeUnit.SECONDS));}
    }
    @Test void runningDecoderCanSeeCancellationWithoutBeingInterrupted()throws Exception{
        var executor=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(1));var scope=new MediaDecodeScope(executor);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var finished=new CountDownLatch(1);var commits=new AtomicInteger();var interrupted=new AtomicInteger();
        try{
            scope.execute(()->{entered.countDown();try{release.await();if(!scope.closed())commits.incrementAndGet();}catch(InterruptedException e){interrupted.incrementAndGet();Thread.currentThread().interrupt();}finally{finished.countDown();}});
            assertTrue(entered.await(2,TimeUnit.SECONDS));scope.close();release.countDown();assertTrue(finished.await(2,TimeUnit.SECONDS));assertEquals(0,commits.get());assertEquals(0,interrupted.get());
        }finally{release.countDown();scope.close();executor.shutdownNow();assertTrue(executor.awaitTermination(2,TimeUnit.SECONDS));}
    }
    @Test void rejectedJobDoesNotLeaveTheOwnerUnableToClose(){
        var executor=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(1));executor.shutdown();var scope=new MediaDecodeScope(executor);
        assertThrows(RejectedExecutionException.class,()->scope.execute(()->fail("Rejected work must not run")));scope.close();scope.close();assertTrue(scope.closed());
    }
}
