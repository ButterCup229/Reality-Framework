package com.reality.core.creator.trigger;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasObjectPeriodicWindowTest {
    private static CanvasEventProgram program(CanvasTimer timer,CanvasTimeWindow window){
        return new CanvasEventProgram(UUID.randomUUID(),EventType.INTERVAL,
                List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,true)),UUID.randomUUID(),timer,null,null,null,null,window);
    }
    private static CanvasTimer timer(){return new CanvasTimer("interval","tick",20,0,0,0,0,23999);}
    private static CanvasTimeWindow night(){return new CanvasTimeWindow(22000,2000);}

    @Test void directObjectClockRequiresExplicitValidationAndIndependentWindow(){
        var mounts=new CanvasTriggerMounts(null,null,new CanvasTriggerMounts.Window(true,22000,2000));
        assertDoesNotThrow(()->CanvasTriggerMounts.validateObjectEvent("tick",mounts,false));
        assertThrows(IllegalArgumentException.class,()->CanvasTriggerMounts.validateEvent("tick",mounts));
        for(String event:List.of("change","sustain"))assertDoesNotThrow(()->CanvasTriggerMounts.validateObjectEvent(event,mounts,false));
        var legacy=new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"window","tick",20,"cancel",22000,2000));
        assertThrows(IllegalArgumentException.class,()->CanvasTriggerMounts.validateObjectEvent("tick",legacy,false));
        var wait=new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"delay","tick",20,"continue"),mounts.window());
        assertDoesNotThrow(()->CanvasTriggerMounts.validateObjectEvent("tick",wait,false));
    }

    @Test void commonClockGatePreservesLocalCadenceAndNeverReplaysWindowOpening(){
        var p=program(timer(),night());assertTrue(p.singlePeriodicWindow());assertNull(p.combination());
        assertFalse(p.timerInputDue(0,22000,0,null,null));assertFalse(p.timerInputDue(20,21999,0,null,null));
        assertFalse(p.timerInputDue(21,22000,0,null,null));assertTrue(p.timerInputDue(40,22000,0,null,null));
        assertFalse(p.timerInputDue(40,0,1,40L,null));assertTrue(p.timerInputDue(60,2000,1,40L,null));
        assertFalse(p.timerInputDue(80,2001,2,60L,null));assertFalse(p.timerInputDue(121,23000,2,60L,null));
        assertTrue(p.timerInputDue(140,23000,2,60L,null));
    }

    @Test void changingOnlyTheWindowNeverChangesTimerPersistenceSignature(){
        var old=program(timer(),null);var gate=program(timer(),night());
        assertEquals(old.schedule(),gate.schedule());assertEquals(old.schedule().toString(),gate.schedule().toString());
        assertFalse(old.singlePeriodicWindow());assertTrue(gate.singlePeriodicWindow());
        assertTrue(old.timerInputDue(40,10000,1,20L,null));assertFalse(gate.timerInputDue(40,10000,1,20L,null));
    }

    @Test void windowCannotSmuggleOtherTimerModesOrNoncanonicalExtraSettings(){
        assertThrows(IllegalArgumentException.class,()->program(null,night()));
        for(String mode:List.of("once","daily","window"))assertThrows(IllegalArgumentException.class,()->program(new CanvasTimer(mode,"tick",20,0,0,0,0,23999),night()));
        for(var t:List.of(new CanvasTimer("interval","second",1,0,0,0,0,23999),new CanvasTimer("interval","tick",20,3,0,0,0,23999),
                new CanvasTimer("interval","tick",20,0,2,0,0,23999),new CanvasTimer("interval","tick",20,0,0,4,0,23999)))
            assertThrows(IllegalArgumentException.class,()->program(t,night()));
        assertDoesNotThrow(()->program(new CanvasTimer("interval","tick",9_007_199_254_740_991L,0,0,0,0,23999),night()));
        assertThrows(IllegalArgumentException.class,()->program(new CanvasTimer("interval","tick",9_007_199_254_740_992L,0,0,0,0,23999),night()));
    }

    @Test void ungatedFunctionTimersKeepTheirOriginalFourModes(){
        for(String mode:List.of("interval","once","daily","window")){
            var t=new CanvasTimer(mode,"second",3,1,2,100,50,150);var p=program(t,null);
            for(long elapsed:new long[]{0,1,20,80,81})for(long dayTime:new long[]{0,50,100,150,200})
                assertEquals(t.due(elapsed,dayTime,0,null,null),p.timerInputDue(elapsed,dayTime,0,null,null));
        }
    }
    @Test void delayWaitsBetweenPulsesAndDoesNotResetAtTheNextPulseOrWindowClose(){
        var mounts=new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"delay","tick",15,"continue"),new CanvasTriggerMounts.Window(true,22000,2000));
        var p=new CanvasEventProgram(UUID.randomUUID(),EventType.INTERVAL,List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,true)),UUID.randomUUID(),timer(),null,mounts,null,null,night());
        assertTrue(p.singlePeriodicDelay());
        var state=mounts.stepPeriodic(true,null,20,23000,20,null);assertEquals(35L,state.next().due());assertFalse(state.fire());
        state=mounts.stepPeriodic(false,null,21,12000,20,state.next());assertEquals(35L,state.next().due());
        state=mounts.stepPeriodic(false,null,35,12000,20,state.next());assertTrue(state.fire());assertNull(state.next().due());
        assertFalse(mounts.stepPeriodic(true,null,35,23000,20,state.next()).fire());
        var longWait=new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"delay","tick",45,"continue"));
        var pending=longWait.stepPeriodic(true,null,20,0,20,null).next();assertEquals(65L,pending.due());
        pending=longWait.stepPeriodic(true,null,40,0,20,pending).next();assertEquals(65L,pending.due());
        pending=longWait.stepPeriodic(true,null,60,0,20,pending).next();assertEquals(65L,pending.due());
        assertTrue(longWait.stepPeriodic(true,null,65,0,20,pending).fire());
    }
}
