package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasTimeWindow;
import com.reality.core.creator.trigger.CanvasTimer;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Uses the actual item clock-input gate without booting a client or constructing fake holders. */
class BlueprintIntervalWindowTest {
    private static CanvasEventProgram program(CanvasTimeWindow window,String mode,long completionWindow){
        var combination=new CanvasEventCombination(mode,List.of(EventType.ON_INTERACT,EventType.INTERVAL),completionWindow);
        var nodes=List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,true));
        return new CanvasEventProgram(UUID.randomUUID(),EventType.ON_INTERACT,nodes,UUID.randomUUID(),
                new CanvasTimer("interval","tick",20,0,0,0,0,23999),combination,null,null,null,window);
    }
    private static boolean due(CanvasEventProgram p,long elapsed,long dayTime){
        return BlueprintFunctionRuntime.timerInputDue(p,elapsed,dayTime,0,null,null);
    }

    @Test void requiresOwnRealPulseAsWellAsInclusiveDayWindow(){
        var p=program(new CanvasTimeWindow(100,200),"all",0);
        assertFalse(due(p,0,100));
        assertFalse(due(p,19,100));
        assertTrue(due(p,20,100));
        assertTrue(due(p,40,200));
        assertFalse(due(p,60,99));
        assertFalse(due(p,80,201));
        assertFalse(BlueprintFunctionRuntime.timerInputDue(p,20,150,1,20L,null));
    }

    @Test void openingWindowDoesNotCatchUpClosedOrUnobservedPulses(){
        var p=program(new CanvasTimeWindow(100,200),"any",0);
        assertFalse(due(p,20,90));
        assertFalse(due(p,21,100),"window opening is not a clock event");
        assertFalse(due(p,39,150));
        assertTrue(due(p,40,150));
        assertFalse(due(p,121,150),"return after a skipped due tick does not replay it");
        assertTrue(due(p,140,150));
    }

    @Test void overnightAndDayTimeChangesDoNotMovePhysicalPeriod(){
        var p=program(new CanvasTimeWindow(23000,1000),"ordered",0);
        for(long time:new long[]{23000,23999,0,1000,47000,-1})assertTrue(due(p,20,time));
        assertFalse(due(p,20,1001));
        assertFalse(due(p,20,22999));
        assertFalse(due(p,21,23000),"changing the world clock cannot produce an elapsed pulse");
    }

    @Test void closedWindowPreservesProgressButDoesNotPauseCombinationDeadline(){
        var p=program(new CanvasTimeWindow(100,200),"all",10);
        var first=BlueprintCombinationRuntime.advance(p.combination(),EventType.ON_INTERACT,1,"interact:1",CanvasEventCombination.State.empty());
        var previous=first.next();
        // Runtime skips prepare/advance entirely for the rejected input.
        if(due(p,20,201))fail("an outside pulse must not enter the accumulator");
        assertEquals(1L,previous.started());
        assertTrue(due(p,40,100));
        var next=BlueprintCombinationRuntime.advance(p.combination(),EventType.INTERVAL,40,"tick:40",previous);
        assertFalse(next.fire(),"the old action expired during closed-window elapsed time");
        assertEquals(40L,next.next().started());
    }

    @Test void legacyIndependentTimersKeepTheirOriginalScheduleSemantics(){
        for(String mode:List.of("interval","once","daily","window")){
            var timer=new CanvasTimer(mode,"tick",20,0,0,100,50,150);
            var p=new CanvasEventProgram(UUID.randomUUID(),EventType.INTERVAL,
                    List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of())),UUID.randomUUID(),timer);
            for(long elapsed:new long[]{0,1,20,21,40})for(long dayTime:new long[]{0,50,100,150,200})
                assertEquals(timer.due(elapsed,dayTime,0,null,null),due(p,elapsed,dayTime));
        }
    }

    @Test void singlePeriodicWindowUsesTheSameEarlyItemGateWithoutCombinationProgress(){
        var p=new CanvasEventProgram(UUID.randomUUID(),EventType.INTERVAL,
                List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,true)),UUID.randomUUID(),
                new CanvasTimer("interval","tick",7,0,0,0,0,23999),null,null,null,null,new CanvasTimeWindow(22000,2000));
        assertTrue(p.singlePeriodicWindow());assertFalse(due(p,7,21999));assertFalse(due(p,8,22000));assertTrue(due(p,14,22000));
        assertFalse(BlueprintFunctionRuntime.timerInputDue(p,14,0,1,14L,null));assertTrue(due(p,21,2000));assertFalse(due(p,28,2001));
    }
}
