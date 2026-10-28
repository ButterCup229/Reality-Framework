package com.reality.core.creator.trigger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasTriggerMountsTest {
    final CanvasRegion region=new CanvasRegion("actor","dimension","fixed","minecraft:overworld",0,0,0,16,256,16,0,64,0,16);
    CanvasTriggerMounts mounts(String range,String timer,String exit,long duration){return new CanvasTriggerMounts(new CanvasTriggerMounts.Range(true,range,region),new CanvasTriggerMounts.Timer(true,timer,"tick",duration,exit));}
    @Test void periodicRangeDeduplicatesAndDoesNotInventMissingPositions(){
        var m=mounts("inside","interval","cancel",20);var state=m.step(true,false,20,null).next();
        var step=m.step(true,true,40,state);assertTrue(step.fire());assertFalse(m.step(true,true,40,step.next()).fire());
        assertFalse(m.step(true,true,41,step.next()).fire());assertFalse(m.step(true,null,60,step.next()).fire());
    }
    @Test void enterNeedsBaselineAndDelayedEffectsCancelOrContinue(){
        var m=mounts("enter","delay","cancel",10);var state=m.step(false,true,0,null).next();assertNull(state.due());
        state=m.step(true,false,1,state).next();state=m.step(true,true,2,state).next();assertEquals(12L,state.due());
        assertTrue(m.step(false,true,12,state).fire());assertNull(m.step(false,false,5,state).next().due());
        var keep=mounts("enter","delay","continue",10);state=keep.step(false,false,5,state).next();assertTrue(keep.step(false,false,12,state).fire());
        assertFalse(keep.step(false,true,0,state).fire());
    }
    @Test void foodDelayCompletesFromTickAndCannotRetriggerSameTick(){
        var m=new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"delay","second",2,"cancel"));
        var state=m.step(true,null,10,null).next();assertEquals(50L,state.due());
        var done=m.step(false,null,50,state);assertTrue(done.fire());assertFalse(m.step(true,null,50,done.next()).fire());assertNull(m.step(true,null,50,done.next()).next().due());
    }
    @Test void rejectsOverflowAndInvalidCombinations(){assertThrows(IllegalArgumentException.class,()->mounts("leave","interval","cancel",20));assertThrows(RuntimeException.class,()->new CanvasTriggerMounts.Timer(true,"delay","day",Long.MAX_VALUE,"cancel"));}
    @Test void conditionsDoNotCreateCrossingsAndSamplingGapsResetBaseline(){
        var m=new CanvasTriggerMounts(new CanvasTriggerMounts.Range(true,"enter",region),null);
        var s=m.step(true,false,1,null).next();
        var crossing=m.step(false,true,2,s);assertFalse(crossing.fire());
        assertFalse(m.step(true,true,3,crossing.next()).fire(),"condition turning true is not entry");
        assertFalse(m.step(true,true,5,s).fire(),"unobserved interval is not entry");
        assertThrows(IllegalArgumentException.class,()->CanvasTriggerMounts.validateEvent("eat",m));
        assertThrows(IllegalArgumentException.class,()->CanvasTriggerMounts.validateEvent("leave_range",m));
        assertDoesNotThrow(()->CanvasTriggerMounts.validateEvent("enter_range",m));
    }
    @Test void leaveDelayWaitsOutsideAndReturningInsideCancels(){
        var m=mounts("leave","delay","cancel",5);var s=m.step(true,true,0,null).next();s=m.step(true,false,1,s).next();assertEquals(6L,s.due());
        assertTrue(m.step(false,false,6,s).fire());assertNull(m.step(false,true,2,s).next().due());
        var continued=mounts("leave","delay","continue",5);s=continued.step(false,true,2,s).next();assertTrue(continued.step(false,true,6,s).fire());
    }
}
