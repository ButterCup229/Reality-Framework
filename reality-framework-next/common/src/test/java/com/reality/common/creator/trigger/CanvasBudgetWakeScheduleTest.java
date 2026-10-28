package com.reality.common.creator.trigger;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasBudgetWakeScheduleTest {
    @Test void idleSourcesNeverEnterTheWakeIndex(){
        var q=new CanvasBudgetWakeSchedule<Integer>();for(int i=0;i<4096;i++)q.schedule(UUID.randomUUID(),i,Long.MAX_VALUE);
        assertEquals(0,q.size());assertEquals(Long.MAX_VALUE,q.nextWake());assertTrue(q.poll(100,64).isEmpty());
    }
    @Test void changingOneSourceDoesNotWakeSleepingRulesOrAccumulateStaleEntries(){
        var q=new CanvasBudgetWakeSchedule<Integer>();for(int i=0;i<1024;i++)q.schedule(UUID.randomUUID(),i,10000);
        var active=UUID.randomUUID();for(int i=0;i<5000;i++)q.schedule(active,-1,10+i);
        assertEquals(1025,q.size());assertTrue(q.poll(5008,64).isEmpty());assertEquals(List.of(-1),q.poll(5009,64));assertEquals(1024,q.size());assertEquals(10000,q.nextWake());
    }
    @Test void cancellationReplacementAndClearNeverReturnOldGenerations(){
        var q=new CanvasBudgetWakeSchedule<String>();var id=UUID.randomUUID();q.schedule(id,"old",10);q.schedule(id,"new",15);
        assertTrue(q.poll(10,64).isEmpty());assertEquals(List.of("new"),q.poll(15,64));q.schedule(id,"cancel",16);q.remove(id);assertTrue(q.poll(20,64).isEmpty());
        q.schedule(id,"later",30);q.clear();assertEquals(0,q.size());assertEquals(Long.MAX_VALUE,q.nextWake());
    }
    @Test void boundedBatchesKeepFifoAndRetriesCannotStarveTheRemainingSources(){
        var q=new CanvasBudgetWakeSchedule<Integer>();var first=UUID.randomUUID();q.schedule(first,0,1);
        for(int i=1;i<=129;i++)q.schedule(UUID.randomUUID(),i,1);
        assertEquals(64,q.poll(1,64).size());q.schedule(first,0,21);
        var next=q.poll(1,64);assertEquals(64,next.getFirst());assertEquals(127,next.getLast());assertEquals(List.of(128,129),q.poll(1,64));assertTrue(q.poll(20,64).isEmpty());assertEquals(List.of(0),q.poll(21,64));
    }
    @Test void invalidReplacementPreservesTheOriginalSchedule(){
        var q=new CanvasBudgetWakeSchedule<String>();var id=UUID.randomUUID();q.schedule(id,"kept",10);
        assertThrows(IllegalArgumentException.class,()->q.schedule(id,"bad",-1));assertThrows(NullPointerException.class,()->q.schedule(id,null,0));assertThrows(IllegalArgumentException.class,()->q.poll(10,0));assertEquals(List.of("kept"),q.poll(10,1));
    }
}
