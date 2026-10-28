package com.reality.core.creator.trigger;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class CanvasGlobalPeriodicWindowTest {
    private static CanvasTriggerMounts mounts(CanvasTriggerMounts.Timer timer){
        return new CanvasTriggerMounts(null,timer,new CanvasTriggerMounts.Window(true,22000,2000));
    }
    private static CanvasTriggerMounts.Timer interval(String unit,long ticks){return new CanvasTriggerMounts.Timer(true,"interval",unit,ticks,"cancel");}

    @Test void singleWindowAuthorizationIsLimitedToTheGlobalEnvelope(){
        for(var m:List.of(mounts(null),mounts(interval("second",2)))){
            assertDoesNotThrow(()->CanvasTriggerMounts.validateGlobalEvent("tick",m,null));
            assertThrows(IllegalArgumentException.class,()->CanvasTriggerMounts.validateEvent("tick",m));
            for(String event:List.of("change","sustain")){
                if(m.timer()==null)assertDoesNotThrow(()->CanvasTriggerMounts.validateGlobalEvent(event,m,null));
                else assertThrows(IllegalArgumentException.class,()->CanvasTriggerMounts.validateGlobalEvent(event,m,null));
            }
        }
        var delay=mounts(new CanvasTriggerMounts.Timer(true,"delay","tick",7,"continue"));
        assertDoesNotThrow(()->CanvasTriggerMounts.validateGlobalEvent("tick",delay,null));
        assertDoesNotThrow(()->CanvasTriggerMounts.validateObjectEvent("tick",delay,false));
        var legacy=new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"window","tick",20,"cancel",22000,2000));
        assertThrows(IllegalArgumentException.class,()->CanvasTriggerMounts.validateGlobalEvent("tick",legacy,null));
    }

    @Test void defaultCadenceNeverStartsAtZeroOrCatchesUpOnOpening(){
        var m=mounts(null);
        assertFalse(m.stepPeriodic(true,null,0,22000,20,null).fire());
        var closed=m.stepPeriodic(true,null,20,21999,20,null);
        assertFalse(closed.fire());assertNull(closed.next().last());assertNull(closed.next().due());
        assertFalse(m.stepPeriodic(true,null,21,22000,20,closed.next()).fire());
        var open=m.stepPeriodic(true,null,40,22000,20,closed.next());assertTrue(open.fire());
        assertFalse(m.stepPeriodic(true,null,40,22000,20,open.next()).fire());
        assertTrue(m.stepPeriodic(true,null,100,0,20,open.next()).fire());
        assertFalse(m.stepPeriodic(true,null,101,0,20,open.next()).fire());
        assertTrue(m.stepPeriodic(true,null,120,2000,20,open.next()).fire());
        assertFalse(m.stepPeriodic(true,null,140,2001,20,open.next()).fire());
    }

    @Test void explicitUnitsOverrideDefaultButDisabledTimerDoesNot(){
        for(String unit:List.of("tick","second","day")){
            var timer=interval(unit,3);var m=mounts(timer);long due=timer.duration();
            assertFalse(m.stepPeriodic(true,null,due-1,1000,7,null).fire());
            var fired=m.stepPeriodic(true,null,due,1000,7,null);assertTrue(fired.fire());
            assertFalse(m.stepPeriodic(true,null,due,1000,7,fired.next()).fire());
        }
        var m=mounts(new CanvasTriggerMounts.Timer(false,"delay","day",2,"continue"));
        assertDoesNotThrow(()->CanvasTriggerMounts.validateGlobalEvent("tick",m,null));
        assertTrue(m.stepPeriodic(true,null,7,1000,7,null).fire());
        assertFalse(m.stepPeriodic(true,null,20,1000,7,null).fire());
    }

    @Test void clockDedupDoesNotConsumeOtherRealActions(){
        var m=mounts(null);var one=m.stepPeriodic(true,null,20,1000,20,null);
        assertEquals(20,one.next().last());assertNull(one.next().due());
        assertFalse(m.stepPeriodic(true,null,20,1000,20,one.next()).fire());
        var action=m.step(true,null,20,1000,null);assertTrue(action.fire());assertNull(action.next().last());
        assertTrue(m.step(true,null,20,1000,action.next()).fire());
    }

    @Test void numericalAndRangeGuardsMustPassAndUnknownPositionCannotFire(){
        var region=new CanvasRegion("actor","dimension","fixed","minecraft:overworld",0,0,0,0,0,0,0,0,0,0);
        var m=new CanvasTriggerMounts(new CanvasTriggerMounts.Range(true,"inside",region),null,mounts(null).window());
        assertFalse(m.stepPeriodic(false,true,20,1000,20,null).fire());
        assertFalse(m.stepPeriodic(true,false,20,1000,20,null).fire());
        assertFalse(m.stepPeriodic(true,null,20,1000,20,null).fire());
        assertTrue(m.stepPeriodic(true,true,20,1000,20,null).fire());
        var crossing=new CanvasTriggerMounts(new CanvasTriggerMounts.Range(true,"enter",region),null,m.window());
        assertThrows(IllegalArgumentException.class,()->CanvasTriggerMounts.validateGlobalEvent("tick",crossing,null));
    }

    @Test void elapsedClockRewindResetsDedupWithoutTreatingDayTimeAsElapsed(){
        var m=mounts(null);var first=m.stepPeriodic(true,null,40,1000,20,null);
        var skipped=m.stepPeriodic(true,null,61,12000,20,first.next());
        assertTrue(m.stepPeriodic(true,null,40,23000,20,skipped.next()).fire());
        assertFalse(m.stepPeriodic(true,null,41,24000,20,skipped.next()).fire());
    }

    @Test void delayKeepsTheInputCadenceAndMaturesOutsideWindowBetweenPulses(){
        var delay=mounts(new CanvasTriggerMounts.Timer(true,"delay","tick",7,"continue"));
        assertNull(delay.stepPeriodic(true,null,7,1000,20,null).next().due());
        var accepted=delay.stepPeriodic(true,null,20,1000,20,null);
        assertFalse(accepted.fire());assertEquals(27,accepted.next().due());
        var waiting=delay.stepPeriodic(true,null,21,12000,20,accepted.next());
        assertFalse(waiting.fire());assertEquals(27,waiting.next().due());
        var fired=delay.stepPeriodic(false,null,27,12000,20,waiting.next());
        assertTrue(fired.fire());assertNull(fired.next().due());
        assertFalse(delay.stepPeriodic(true,null,27,1000,20,fired.next()).fire());
        assertNull(delay.stepPeriodic(true,null,28,1000,20,fired.next()).next().due());
        assertEquals(47,delay.stepPeriodic(true,null,40,1000,20,fired.next()).next().due());
    }

    @Test void periodicStepCannotUseLegacyWindowsOrInvalidIntervals(){
        var legacy=new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"window","tick",20,"cancel",0,23999));
        assertThrows(IllegalArgumentException.class,()->legacy.stepPeriodic(true,null,20,1000,20,null));
        assertThrows(IllegalArgumentException.class,()->mounts(null).stepPeriodic(true,null,20,1000,0,null));
    }
}
