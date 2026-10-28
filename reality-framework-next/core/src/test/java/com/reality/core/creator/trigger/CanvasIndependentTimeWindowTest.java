package com.reality.core.creator.trigger;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasIndependentTimeWindowTest {
    private static CanvasTriggerMounts.Window window(boolean enabled){return new CanvasTriggerMounts.Window(enabled,22000,2000);}
    private static CanvasTriggerMounts delayed(){return new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"delay","tick",7,"continue"),window(true));}

    @Test void independentWindowCanBeDisabledAndCannotDoubleEnableLegacyWindow(){
        var independent=new CanvasTriggerMounts(null,null,window(true));
        assertEquals(new CanvasTimeWindow(22000,2000),independent.timeWindow());
        assertTrue(independent.acceptsTime(23999));assertFalse(independent.acceptsTime(5000));
        var disabled=new CanvasTriggerMounts(null,null,window(false));assertNull(disabled.timeWindow());assertTrue(disabled.acceptsTime(5000));
        var legacy=new CanvasTriggerMounts.Timer(true,"window","tick",20,"continue",1000,3000);
        assertThrows(IllegalArgumentException.class,()->new CanvasTriggerMounts(null,legacy,window(true)));
        assertEquals(new CanvasTimeWindow(1000,3000),new CanvasTriggerMounts(null,legacy,window(false)).timeWindow());
        assertThrows(IllegalArgumentException.class,()->new CanvasTriggerMounts.Window(false,-1,24000));
    }

    @Test void acceptedDelayMaturesOutsideWindowButOutsideInputCreatesNoNewWait(){
        var m=delayed();var accepted=m.step(true,null,10,1999,null);
        assertFalse(accepted.fire());assertEquals(17,accepted.next().due());
        var repeated=m.step(true,null,10,1999,accepted.next());assertEquals(accepted.next(),repeated.next());
        var matured=m.step(false,null,17,2006,accepted.next());assertTrue(matured.fire());assertNull(matured.next().due());
        var outside=m.step(true,null,18,2007,matured.next());assertFalse(outside.fire());assertNull(outside.next().due());
        assertNull(m.step(true,null,10,3000,null).next().due());
    }

    @Test void pureIndependentWindowDoesNotConsumeASameTickAction(){
        var m=new CanvasTriggerMounts(null,null,window(true));var first=m.step(true,null,10,1000,null);
        assertTrue(first.fire());assertNull(first.next().last());assertTrue(m.step(true,null,10,1000,first.next()).fire());
        assertFalse(m.step(false,null,10,1000,first.next()).fire());
        assertThrows(IllegalArgumentException.class,()->m.step(true,null,10,null));
    }

    @Test void spatialBaselinesStillAdvanceOutsideIndependentWindow(){
        var region=new CanvasRegion("actor","dimension","fixed","minecraft:overworld",0,0,0,0,0,0,0,0,0,0);
        var m=new CanvasTriggerMounts(new CanvasTriggerMounts.Range(true,"enter",region),null,window(true));
        var outside=m.step(true,false,10,21998,null).next();var crossed=m.step(true,true,11,21999,outside);
        assertFalse(crossed.fire());assertTrue(crossed.next().inside());
        assertFalse(m.step(true,true,12,22000,crossed.next()).fire());
        var left=m.step(true,false,13,22001,crossed.next()).next();assertTrue(m.step(true,true,14,22002,left).fire());
    }

    @Test void windowChecksOnlyAcceptedInputsWhileCombinationDeadlineUsesRealElapsedTime(){
        var m=new CanvasTriggerMounts(null,null,window(true));
        for(long deadline:new long[]{0,50}){
            var combination=new CanvasEventCombination("all",List.of(EventType.ON_EAT_COMPLETE,EventType.INTERVAL),deadline);
            var first=combination.step(EventType.ON_EAT_COMPLETE,1,"eat",null);assertFalse(first.fire());
            var outside=m.acceptsTime(3000)?combination.step(EventType.INTERVAL,40,"tick:40",first.next()):new CanvasEventCombination.Step(false,first.next());
            assertSame(first.next(),outside.next());assertFalse(outside.fire());
            assertTrue(m.acceptsTime(22000));var returned=combination.step(EventType.INTERVAL,80,"tick:80",outside.next());
            assertEquals(deadline==0,returned.fire());
            if(deadline>0){assertEquals(2,returned.next().mask());assertTrue(combination.step(EventType.ON_EAT_COMPLETE,81,"eat:81",returned.next()).fire());}
        }
    }

    @Test void periodicCombinationsMayAddGateAndCompletionDelayButStandaloneTickRemainsClosed(){
        var nodes=List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,true));
        var combo=new CanvasEventCombination("all",List.of(EventType.INTERVAL,EventType.ON_EAT_COMPLETE),0);
        var timer=new CanvasTimer("interval","tick",20,0,0,0,0,23999);var m=delayed();
        var program=new CanvasEventProgram(UUID.randomUUID(),EventType.INTERVAL,nodes,UUID.randomUUID(),timer,combo,m,null,null,m.timeWindow());
        assertTrue(program.periodicCombination());assertEquals(7,program.delay().timer().duration());
        assertFalse(program.acceptsTime(3000));assertFalse(timer.due(61,22000,0,null));assertTrue(timer.due(80,22000,0,null));
        assertThrows(IllegalArgumentException.class,()->CanvasTriggerMounts.validateEvent("tick",m));
        assertDoesNotThrow(()->CanvasTriggerMounts.validateEvent("tick",m,true));
        for(String event:List.of("change","sustain"))assertThrows(IllegalArgumentException.class,()->CanvasTriggerMounts.validateEvent(event,m,true));
        assertThrows(IllegalArgumentException.class,()->new CanvasEventProgram(UUID.randomUUID(),EventType.ON_EAT_COMPLETE,nodes,UUID.randomUUID(),null,null,m,null,null,null));
    }

    @Test void optionalFieldDoesNotRewriteLegacyWaitAndCombinationSignatures(){
        assertEquals("CanvasTriggerMounts[range=null, timer=null]",new CanvasTriggerMounts(null,null).toString());
        assertEquals("CanvasTriggerMounts[range=null, timer=Timer[enabled=true, mode=delay, unit=tick, ticks=7, exit=continue]]",
                new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"delay","tick",7,"continue")).toString());
        assertEquals("CanvasTriggerMounts[range=null, timer=Timer[enabled=true, mode=window, unit=tick, ticks=20, exit=cancel, windowStart=22000, windowEnd=2000]]",
                new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"window","tick",20,"cancel",22000,2000)).toString());
        assertTrue(delayed().toString().endsWith(", window=Window[enabled=true, startTick=22000, endTick=2000]]"));
    }
}
