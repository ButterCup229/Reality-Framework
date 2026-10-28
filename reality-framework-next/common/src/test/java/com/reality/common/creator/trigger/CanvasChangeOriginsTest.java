package com.reality.common.creator.trigger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasChangeOriginsTest {
    @TempDir Path data;
    private CanvasChangeQueue queue()throws Exception{var queue=new CanvasChangeQueue();queue.origins(new CanvasChangeOrigins(data));return queue;}
    private CanvasChangeQueue.Task task(String name,Runnable action){return new CanvasChangeQueue.Task(CanvasChangeQueueTest.key(name,"original-item/player"),()->{action.run();return true;});}
    @Test void ordinaryChangesDoNotCreateLedgerAndMissingHistoryNeverBecomesNewRoot()throws Exception{
        var queue=queue();queue.submit(List.of(task("normal",()->{})));queue.drain(10);assertFalse(Files.exists(data.resolve("change-origins")));
        assertThrows(IllegalStateException.class,()->queue.enter(new CanvasChangeOrigins.Trace(Set.of(UUID.randomUUID()))));
    }
    @Test void siblingsShareVisitedHistoryAcrossWaitsAndReload()throws Exception{
        var queue=queue();var trace=new AtomicReference<CanvasChangeOrigins.Trace>();var count=new AtomicInteger();
        queue.submit(List.of(task("a",()->trace.set(queue.capture()))));queue.drain(10);
        try(var ignored=queue.enter(trace.get())){queue.submit(List.of(task("a",count::incrementAndGet),task("b",count::incrementAndGet)));}queue.drain(10);assertEquals(1,count.get());
        var loaded=queue();try(var ignored=loaded.enter(trace.get())){loaded.submit(List.of(task("a",count::incrementAndGet),task("b",count::incrementAndGet)));}loaded.drain(10);assertEquals(1,count.get(),"stale sibling IDs read the current authoritative history");
        loaded.submit(List.of(task("a",count::incrementAndGet)));loaded.drain(10);assertEquals(2,count.get(),"independent action has a fresh chain");
    }
    @Test void aFalseGuardDoesNotBecomePermanentEvenAfterCapturingProgress()throws Exception{
        var queue=queue();var trace=new AtomicReference<CanvasChangeOrigins.Trace>();var key=CanvasChangeQueueTest.key("check","player");
        queue.submit(List.of(new CanvasChangeQueue.Task(key,()->{trace.set(queue.capture());return false;})));queue.drain(10);
        var loaded=queue();var count=new AtomicInteger();try(var ignored=loaded.enter(trace.get())){loaded.submit(List.of(new CanvasChangeQueue.Task(key,()->{count.incrementAndGet();return true;})));}loaded.drain(10);assertEquals(1,count.get());
    }
    @Test void combiningOriginsKeepsBothLimitsAndQueuedChildrenRetainScope()throws Exception{
        var queue=queue();var a=new AtomicReference<CanvasChangeOrigins.Trace>();var b=new AtomicReference<CanvasChangeOrigins.Trace>();
        queue.submit(List.of(task("a",()->a.set(queue.capture()))));queue.submit(List.of(task("b",()->b.set(queue.capture()))));queue.drain(10);
        var count=new AtomicInteger();var merged=new AtomicReference<CanvasChangeOrigins.Trace>();
        try(var outer=queue.enter(a.get());var inner=queue.enter(b.get())){merged.set(queue.capture());queue.submit(List.of(task("a",count::incrementAndGet),task("b",count::incrementAndGet),task("c",count::incrementAndGet)));}
        queue.drain(10);assertEquals(1,count.get());assertEquals(2,merged.get().roots().size());
        var loaded=queue();try(var ignored=loaded.enter(a.get())){loaded.submit(List.of(task("c",count::incrementAndGet)));}loaded.drain(10);assertEquals(1,count.get(),"completion marks every contributing root");
    }
    @Test void corruptOrDeletedLedgerNeverAllowsReplay()throws Exception{
        var queue=queue();var trace=new AtomicReference<CanvasChangeOrigins.Trace>();queue.submit(List.of(task("a",()->trace.set(queue.capture()))));queue.drain(10);
        var file=data.resolve("change-origins").resolve(trace.get().roots().iterator().next()+".json");Files.writeString(file,"{broken");
        assertThrows(IllegalStateException.class,()->queue().enter(trace.get()));Files.delete(file);assertThrows(IllegalStateException.class,()->queue().enter(trace.get()));
    }
    @Test void currentProvisionalVisitIsNotAnEarlierCompletion()throws Exception{
        var queue=queue();var key=CanvasChangeQueueTest.key("step","player");var saved=new AtomicReference<CanvasChangeOrigins.Trace>();
        queue.submit(List.of(new CanvasChangeQueue.Task(key,()->{
            saved.set(queue.capture());assertFalse(queue.suppresses(saved.get(),key));return false;
        })));queue.drain(10);assertFalse(queue.suppresses(saved.get(),key));
        try(var scope=queue.enter(saved.get())){queue.submit(List.of(new CanvasChangeQueue.Task(key,()->{
            assertFalse(queue.suppresses(saved.get(),key));queue.mark(List.of(key));assertTrue(queue.suppresses(saved.get(),key));return false;
        })));}queue.drain(10);assertTrue(queue.suppresses(saved.get(),key));
    }
    @Test void failedCurrentCommitReleasesOnlyNewMarksAndAllowsRetryAfterReload()throws Exception{
        var queue=queue();var key=CanvasChangeQueueTest.key("current","player");var past=CanvasChangeQueueTest.key("paid-past","player");var sibling=CanvasChangeQueueTest.key("sibling","player");
        var saved=new AtomicReference<CanvasChangeOrigins.Trace>();
        queue.submit(List.of(new CanvasChangeQueue.Task(key,()->{
            queue.mark(Set.of(past));saved.set(queue.capture());
            assertThrows(IllegalStateException.class,()->queue.commit(Set.of(key,past,sibling),()->{throw new IllegalStateException("current commit rolled back");}));
            assertTrue(queue.suppresses(saved.get(),past));assertFalse(queue.suppresses(saved.get(),key));assertFalse(queue.suppresses(saved.get(),sibling));return false;
        })));queue.drain(10);
        var loaded=queue();assertTrue(loaded.suppresses(saved.get(),past));assertFalse(loaded.suppresses(saved.get(),key));
        try(var scope=loaded.enter(saved.get())){loaded.commit(Set.of(key,sibling),()->{});}
        assertTrue(queue().suppresses(saved.get(),key));assertTrue(queue().suppresses(saved.get(),sibling));
    }
    @Test void uncertainCurrentCommitKeepsMarksInsteadOfReplaying()throws Exception{
        var queue=queue();var key=CanvasChangeQueueTest.key("uncertain","player");var saved=new AtomicReference<CanvasChangeOrigins.Trace>();
        queue.submit(List.of(task("source",()->saved.set(queue.capture()))));queue.drain(5);
        try(var scope=queue.enter(saved.get())){var failure=new IllegalStateException("apply failed");failure.addSuppressed(new IllegalStateException("rollback failed"));
            assertSame(failure,assertThrows(IllegalStateException.class,()->queue.commit(Set.of(key),()->{throw failure;})));}
        assertTrue(queue().suppresses(saved.get(),key));
    }
}
