package com.reality.core.creator.trigger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CanvasTimerTest {
    @Test void intervalDelayRepeatAndUnits(){var t=new CanvasTimer("interval","second",2,1,2,0,0,23999);assertFalse(t.due(0,0,0,null));assertTrue(t.due(20,20,0,null));assertFalse(t.due(21,21,0,null));assertTrue(t.due(60,60,1,20L));assertFalse(t.due(100,100,2,60L));assertFalse(t.due(60,60,1,60L));}
    @Test void onceAndCrossMidnightWindow(){var once=new CanvasTimer("once","tick",20,0,0,0,0,23999);assertTrue(once.due(0,0,0,null));assertFalse(once.due(100,0,1,0L));var t=new CanvasTimer("window","tick",1,0,0,0,23000,1000);assertTrue(t.due(1,23999,0,null));assertTrue(t.due(2,0,0,null));assertFalse(t.due(3,1001,0,null));}
    @Test void dailyIsWorldClockNotElapsed(){var t=new CanvasTimer("daily","tick",20,0,0,6000,0,23999);assertTrue(t.due(10,30000,0,null));assertFalse(t.due(6000,6001,0,null));}
    @Test void frozenWorldClockDoesNotRepeatDailyEffects(){var t=new CanvasTimer("daily","tick",20,0,0,6000,0,23999);assertFalse(t.due(11,30000,1,10L,1L));assertTrue(t.due(12,54000,1,10L,1L));assertEquals(13,t.nextCheck(12,1));}
    @Test void nextCheckSkipsIdleTicksAndSaturatesWithoutOverflow(){var t=new CanvasTimer("interval","second",2,1,2,0,0,23999);assertEquals(20,t.nextCheck(0,0));assertEquals(60,t.nextCheck(20,1));assertEquals(Long.MAX_VALUE,t.nextCheck(60,2));assertEquals(Long.MAX_VALUE,new CanvasTimer("interval","tick",Long.MAX_VALUE,0,0,0,0,23999).nextCheck(2,0));var once=new CanvasTimer("once","tick",1,10,0,0,0,23999);assertEquals(10,once.nextCheck(0,0));assertEquals(12,once.nextCheck(11,0));assertEquals(Long.MAX_VALUE,once.nextCheck(10,1));}
}
