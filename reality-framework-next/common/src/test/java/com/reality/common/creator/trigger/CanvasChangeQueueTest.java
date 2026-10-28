package com.reality.common.creator.trigger;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
class CanvasChangeQueueTest {
    @Test void preCaptureSuppressionNeverConsumesIndependentInputsOrFalseConditions(){
        var q=new CanvasChangeQueue();var key=key("r","block/player");var other=key("r","block/other");var count=new AtomicInteger();
        assertFalse(q.suppresses(key));var task=new CanvasChangeQueue.Task(key,()->{assertTrue(q.suppresses(key));assertFalse(q.suppresses(other));count.incrementAndGet();return true;});
        q.submit(List.of(new CanvasChangeQueue.Task(key,()->false),task));assertFalse(q.suppresses(key));q.drain(1);assertFalse(q.suppresses(key));q.drain(5);assertEquals(1,count.get());assertFalse(q.suppresses(key));q.submit(List.of(task));q.drain(1);assertEquals(2,count.get());
    }
    @Test void fanInCanMarkSeveralBranchesWithoutReplayingThemAfterBudgetYield(){
        var q=new CanvasChangeQueue();var a=key("a","item");var b=key("b","item");var count=new AtomicInteger();
        var first=new CanvasChangeQueue.Task(a,()->{assertTrue(q.visited(a));assertFalse(q.visited(b));q.mark(List.of(a,b));count.incrementAndGet();return true;});
        var second=new CanvasChangeQueue.Task(b,()->{fail("already settled with the first branch");return true;});
        q.submit(List.of(first,second));q.drain(1);q.drain(1);assertEquals(1,count.get());assertEquals(1,q.suppressed());
        assertThrows(IllegalStateException.class,()->q.visited(a));assertThrows(IllegalStateException.class,()->q.mark(List.of(a)));
        q.submit(List.of(first,second));q.drain(10);assertEquals(2,count.get());
    }
    static CanvasChangeQueue.Key key(String name,String player){return new CanvasChangeQueue.Key(UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)),player);}
    @Test void circularRulesEachRunOnceButNextIndependentRootRunsAgain(){var q=new CanvasChangeQueue();var counts=new int[2];var tasks=new CanvasChangeQueue.Task[2];tasks[0]=new CanvasChangeQueue.Task(key("a","p"),()->{counts[0]++;q.submit(List.of(tasks[1]));return true;});tasks[1]=new CanvasChangeQueue.Task(key("b","p"),()->{counts[1]++;q.submit(List.of(tasks[0]));return true;});q.submit(List.of(tasks[0]));q.drain(100);assertArrayEquals(new int[]{1,1},counts);assertEquals(0,q.pending());q.submit(List.of(tasks[0]));q.drain(100);assertArrayEquals(new int[]{2,2},counts);assertEquals(2,q.suppressed());}
    @Test void budgetYieldRetainsChainWhileNewExternalRootIsSeparate(){var q=new CanvasChangeQueue();var count=new AtomicInteger();var task=new CanvasChangeQueue.Task[1];task[0]=new CanvasChangeQueue.Task(key("r","p"),()->{count.incrementAndGet();q.submit(List.of(task[0]));return true;});q.submit(List.of(task[0]));q.drain(1);q.submit(List.of(task[0]));q.drain(1);assertEquals(1,count.get());q.drain(10);assertEquals(2,count.get());}
    @Test void playerIdentityAndFalseConditionsAreNotConsumedGlobally(){var q=new CanvasChangeQueue();var count=new AtomicInteger();var k=key("r","a");q.submit(List.of(new CanvasChangeQueue.Task(k,()->false),new CanvasChangeQueue.Task(k,()->{count.incrementAndGet();return true;}),new CanvasChangeQueue.Task(key("r","b"),()->{count.incrementAndGet();return true;})));q.drain(10);assertEquals(2,count.get());}
    @Test void clearingFromWithinAnActionIsSafe(){var q=new CanvasChangeQueue();q.submit(List.of(new CanvasChangeQueue.Task(key("r","p"),()->{q.clear();return true;})));assertDoesNotThrow(()->q.drain(100));assertEquals(0,q.pending());}
}
