package com.reality.neoforge.client.work;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeviceWorkBudgetTest {
    private long clock;
    private void window(DeviceWorkBudget budget, long work, long interval, boolean busy) {
        window(budget,work,interval,busy,16_666_667L);
    }
    private void window(DeviceWorkBudget budget, long work, long interval, boolean busy, long targetFrame) {
        // Exactly one 500 ms observation window when beginning with no pending samples.
        // Do not leave pressure samples behind to contaminate the next recovery window.
        for (int i=0;i<=50;i++) { clock += 10_000_000L; budget.observe(clock, work, interval, targetFrame, busy); }
    }
    @Test void deviceCeilingDoesNotTreatLogicalProcessorsAsDedicatedCores() {
        for (int n : new int[]{1,2,4,6}) assertEquals(1, new DeviceWorkBudget(n).ceiling());
        for (int n : new int[]{8,12,24,128}) assertEquals(2, new DeviceWorkBudget(n).ceiling());
    }
    @Test void pressureReducesAdmissionWithoutCancellingExistingJobs() {
        var b = new DeviceWorkBudget(24);
        window(b, 20_000_000, 25_000_000, false); assertEquals(2, b.compositionLimit());
        window(b, 20_000_000, 25_000_000, false); assertEquals(1, b.compositionLimit());
    }
    @Test void recoveryRequiresSustainedHeadroom() {
        var b = new DeviceWorkBudget(24);
        for (int i=0;i<2;i++) window(b, 20_000_000, 25_000_000, false);
        assertEquals(1,b.compositionLimit());
        for (int i=0;i<4;i++) window(b, 1_000_000, 16_666_667, false);
        assertEquals(1,b.compositionLimit());
        for (int i=0;i<2;i++) window(b, 1_000_000, 16_666_667, false);
        assertEquals(2,b.compositionLimit());
    }
    @Test void isolatedSlowFrameDoesNotOscillate() {
        var b = new DeviceWorkBudget(24);
        b.observe(1, 100_000_000,100_000_000,16_666_667,false);
        for(int i=0;i<10;i++)window(b,1_000_000,16_666_667,false);
        assertEquals(2,b.compositionLimit());
    }
    @Test void sharedRendererSaturationStillAllowsOneOwnedJob() {
        var b = new DeviceWorkBudget(24);
        assertEquals(1,b.peekLimit(10,10,0));
        assertEquals(1,b.peekLimit(10,0,10));
        assertEquals(1,b.peekLimit(1,0,0));
        assertEquals(2,b.peekLimit(10,2,0));
    }
    @Test void longPauseDoesNotTurnIntoPermanentPressure() {
        var b = new DeviceWorkBudget(24);
        b.observe(5_000_000_000L,5_000_000_000L,5_000_000_000L,16_666_667,false);
        assertEquals(2,b.compositionLimit());
        for(int i=0;i<10;i++)window(b,1_000_000,16_666_667,false);
        assertEquals(2,b.compositionLimit());
    }
    @Test void lowCoreMachineNeverExpandsPastItsCeiling() {
        var b=new DeviceWorkBudget(4);
        for(int i=0;i<10;i++)window(b,1_000_000,16_666_667,false);
        assertEquals(1,b.compositionLimit()); assertEquals(1,b.peekLimit(10,0,0));
    }
    @Test void targetHonorsExplicitHighAndLowCapsAndActualVsyncMonitor() {
        assertEquals(1_000_000_000L/144,DeviceWorkBudget.targetFrameNanos(144,false,60));
        assertEquals(1_000_000_000L/240,DeviceWorkBudget.targetFrameNanos(240,false,60));
        assertEquals(1_000_000_000L/30,DeviceWorkBudget.targetFrameNanos(30,false,144));
        assertEquals(1_000_000_000L/10,DeviceWorkBudget.targetFrameNanos(10,false,144));
        assertEquals(1_000_000_000L/60,DeviceWorkBudget.targetFrameNanos(144,true,60));
        assertEquals(1_000_000_000L/144,DeviceWorkBudget.targetFrameNanos(240,true,144));
        assertEquals(1_000_000_000L/60,DeviceWorkBudget.targetFrameNanos(260,false,240));
        assertEquals(1_000_000_000L/30,DeviceWorkBudget.targetFrameNanos(260,true,30));
        assertEquals(1_000_000_000L/144,DeviceWorkBudget.targetFrameNanos(144,true,0));
    }
    @Test void highRefreshDoesNotMisreadSixMillisecondsAsAbundantHeadroom() {
        var b=new DeviceWorkBudget(24);
        long target=DeviceWorkBudget.targetFrameNanos(144,false,0);
        for(int i=0;i<2;i++)window(b,6_000_000,target,false,target);
        assertEquals(1,b.compositionLimit());
    }
    @Test void intentionalLowFrameRateDoesNotCauseSlowFramePressure() {
        var b=new DeviceWorkBudget(24);
        long target=DeviceWorkBudget.targetFrameNanos(30,false,0);
        for(int i=0;i<8;i++)window(b,6_000_000,target,false,target);
        assertEquals(2,b.compositionLimit());
    }
    @Test void busyObservationsAloneDoNotLowerPersistentLimit() {
        var b=new DeviceWorkBudget(24);
        for(int i=0;i<8;i++)window(b,1_000_000,16_666_667,true);
        assertEquals(2,b.compositionLimit());
        assertEquals(1,b.peekLimit(10,10,0));
    }
    @Test void singleBusyObservationBlocksOnlyRecoveryForItsWindow() {
        var b=new DeviceWorkBudget(24);
        for(int i=0;i<2;i++)window(b,20_000_000,25_000_000,false);
        assertEquals(1,b.compositionLimit());
        for(int i=0;i<5;i++)window(b,1_000_000,16_666_667,false);
        clock+=10_000_000;
        b.observe(clock,1_000_000,16_666_667,16_666_667,true);
        window(b,1_000_000,16_666_667,false);
        assertEquals(1,b.compositionLimit());
        for(int i=0;i<6;i++)window(b,1_000_000,16_666_667,false);
        assertEquals(2,b.compositionLimit());
    }
    @Test void pauseBreaksConsecutiveBadWindowsWithoutRaisingLimit() {
        var b=new DeviceWorkBudget(24);
        window(b,20_000_000,25_000_000,false);
        b.suspend();
        window(b,20_000_000,25_000_000,false);
        assertEquals(2,b.compositionLimit());
        window(b,20_000_000,25_000_000,false);
        assertEquals(1,b.compositionLimit());
        b.suspend();
        assertEquals(1,b.compositionLimit());
    }
}
