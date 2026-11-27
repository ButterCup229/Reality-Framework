package com.reality.core.creator.trigger;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasConditionalIntervalTest {
    @Test void fullWaitRegardlessOfWorldPhaseAndNoResetOnMoreTrueValues(){
        for(long start:new long[]{1,89,90,179,12345}){
            var state=CanvasConditionalInterval.observe(true,start,null);
            state=CanvasConditionalInterval.observe(true,start+30,state);
            assertFalse(CanvasConditionalInterval.sample(true,start+89,90,state).fire());
            var due=CanvasConditionalInterval.sample(true,start+90,90,state);assertTrue(due.fire());
            assertFalse(CanvasConditionalInterval.sample(true,start+90,90,due.next()).fire());
            assertFalse(CanvasConditionalInterval.sample(true,start+179,90,due.next()).fire());
            assertTrue(CanvasConditionalInterval.sample(true,start+180,90,due.next()).fire());
        }
    }
    @Test void closeReopenSameTickCancelsPreviousWait(){
        var s=CanvasConditionalInterval.observe(true,3,null);s=CanvasConditionalInterval.observe(false,60,s);s=CanvasConditionalInterval.observe(true,60,s);
        assertFalse(CanvasConditionalInterval.sample(true,93,90,s).fire());assertTrue(CanvasConditionalInterval.sample(true,150,90,s).fire());
    }
    @Test void playersHaveIndependentClocks(){
        var a=CanvasConditionalInterval.observe(true,11,null);var b=CanvasConditionalInterval.observe(true,52,null);
        assertTrue(CanvasConditionalInterval.sample(true,101,90,a).fire());assertFalse(CanvasConditionalInterval.sample(true,101,90,b).fire());assertTrue(CanvasConditionalInterval.sample(true,142,90,b).fire());
    }
    @Test void rollbackAndSessionRestartNeverShortenWait(){
        var s=CanvasConditionalInterval.observe(true,200,null);var back=CanvasConditionalInterval.sample(true,20,90,s);
        assertFalse(back.fire());assertFalse(CanvasConditionalInterval.sample(true,109,90,back.next()).fire());assertTrue(CanvasConditionalInterval.sample(true,110,90,back.next()).fire());
        assertFalse(CanvasConditionalInterval.sample(true,10000,90,null).fire());
    }
    @Test void lateSamplingFiresOnceWithoutCatchupBurst(){
        var s=CanvasConditionalInterval.observe(true,0,null);var due=CanvasConditionalInterval.sample(true,1000,90,s);assertTrue(due.fire());
        assertFalse(CanvasConditionalInterval.sample(true,1001,90,due.next()).fire());assertFalse(CanvasConditionalInterval.sample(false,1090,90,due.next()).fire());
    }
}
