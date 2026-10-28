package com.reality.core.creator.trigger;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasTimeWindowTest {
    private CanvasTriggerMounts mounts(){return new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"window","tick",20,"cancel",1000,12000));}
    @Test void inclusiveClockCoordinatesRepeatEveryDayWithoutConsumption(){
        var window=new CanvasTimeWindow(1000,12000);
        for(long tick:new long[]{1000,1001,12000,25000,36000})assertTrue(window.contains(tick));
        for(long tick:new long[]{999,12001,24000})assertFalse(window.contains(tick));
        assertTrue(window.contains(1000));assertTrue(window.contains(1000));
        assertTrue(new CanvasTimeWindow(0,23999).contains(Long.MIN_VALUE));
    }
    @Test void crossingMidnightAndAnExactMomentHaveExplicitMeanings(){
        var night=new CanvasTimeWindow(22000,2000);
        for(long tick:new long[]{22000,23999,24000,26000,-1})assertTrue(night.contains(tick));
        assertFalse(night.contains(2001));assertFalse(night.contains(21999));
        var exact=new CanvasTimeWindow(6000,6000);assertTrue(exact.contains(30000));assertFalse(exact.contains(6001));
    }
    @Test void cannotSilentlyTreatElapsedTicksAsTheWorldClock(){
        var m=mounts();assertThrows(IllegalArgumentException.class,()->m.step(true,null,1000,null));
        assertFalse(m.step(true,null,1000,0,null).fire());assertTrue(m.step(true,null,0,1000,null).fire());
    }
    @Test void eachActualInputCanFireEvenWithinTheSameTickAndNoActionIsSynthesized(){
        var m=mounts();var first=m.step(true,null,5,1000,null);assertTrue(first.fire());assertNull(first.next().due());assertNull(first.next().last());
        assertTrue(m.step(true,null,5,1000,first.next()).fire());assertTrue(m.step(true,null,6,1001,first.next()).fire());
        assertFalse(m.step(false,null,6,1001,first.next()).fire());assertFalse(m.step(true,null,6,12001,first.next()).fire());
    }
    @Test void outsideWindowCrossingUpdatesBaselineWithoutReplayingOnWindowEntry(){
        var region=new CanvasRegion("actor","dimension","fixed","minecraft:overworld",0,0,0,0,0,0,0,0,0,0);
        var m=new CanvasTriggerMounts(new CanvasTriggerMounts.Range(true,"enter",region),mounts().timer());
        var state=m.step(true,false,1,998,null).next();var crossed=m.step(true,true,2,999,state);assertFalse(crossed.fire());
        assertFalse(m.step(true,true,3,1000,crossed.next()).fire());
        state=m.step(true,false,4,1001,crossed.next()).next();var actual=m.step(true,true,5,1002,state);assertTrue(actual.fire());
        assertFalse(m.step(true,true,5,1002,actual.next()).fire());
    }
    @Test void rejectsMissingFractionalAndOutOfDayCoordinatesAtTypedBoundary(){
        assertThrows(IllegalArgumentException.class,()->new CanvasTimeWindow(-1,0));assertThrows(IllegalArgumentException.class,()->new CanvasTimeWindow(0,24000));
        assertThrows(IllegalArgumentException.class,()->new CanvasTriggerMounts.Timer(true,"window","tick",20,"cancel"));
        assertThrows(IllegalArgumentException.class,()->new CanvasTriggerMounts.Timer(true,"delay","tick",20,"cancel",0,10));
        assertThrows(IllegalArgumentException.class,()->new CanvasTriggerMounts.Timer(true,"once","tick",20,"cancel"));
    }
    @Test void actualEventsAcceptTheGateButItCannotReplaceAnAutomaticSource(){
        assertDoesNotThrow(()->CanvasTriggerMounts.validateEvent("eat",mounts()));
        for(String event:List.of("tick","change","sustain"))assertThrows(IllegalArgumentException.class,()->CanvasTriggerMounts.validateEvent(event,mounts()));
        var disabled=new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(false,"window","tick",20,"cancel",0,10));
        assertNull(disabled.timeWindow());assertTrue(disabled.acceptsTime(12000));
    }
    @Test void programPreservesGateAndLegacySignaturesWithoutCreatingASchedule(){
        var nodes=List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,true));var owner=UUID.randomUUID();var id=UUID.randomUUID();
        var legacy=new CanvasEventProgram(owner,EventType.ON_EAT_COMPLETE,nodes,id,null,null,null,null,null);
        assertTrue(legacy.acceptsTime(0));assertFalse(legacy.toString().contains("timeWindow="));
        assertEquals("Timer[enabled=true, mode=delay, unit=tick, ticks=20, exit=cancel]",new CanvasTriggerMounts.Timer(true,"delay","tick",20,"cancel").toString());
        var window=new CanvasEventProgram(owner,EventType.ON_EAT_COMPLETE,nodes,id,null,null,null,null,null,new CanvasTimeWindow(1000,12000));
        assertFalse(window.acceptsTime(999));assertTrue(window.acceptsTime(1000));assertNull(window.schedule());assertNull(window.combination());assertTrue(window.toString().contains("timeWindow="));
        assertThrows(IllegalArgumentException.class,()->new CanvasEventProgram(owner,EventType.INTERVAL,nodes,id,null,null,null,null,null,new CanvasTimeWindow(0,10)));
    }
}
