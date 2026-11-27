package com.reality.neoforge.client.render.block;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LightBatchWindowTest {
    @Test void continuousWritesCannotPostponeThePendingDeadline() {
        var b = new LightBatchWindow(); b.changed(0);
        for (int now = 0; now < 100; now++) { b.changed(now); assertTrue(b.defer(now,true,100)); }
        b.changed(100); assertFalse(b.defer(100,true,100));
        assertTrue(b.defer(101,true,100));
        b.changed(200); assertFalse(b.defer(201,true,100));
    }
    @Test void ordinaryWorkAndDisabledPolicyRunImmediately() {
        var b = new LightBatchWindow(); assertFalse(b.defer(1,true,100));
        b.changed(1); assertFalse(b.defer(2,true,0));
        b.changed(3); assertTrue(b.defer(3,true,100));
        assertFalse(b.defer(103,true,100));
    }
    @Test void emptyQueuesAndWorldResetCannotLeaveWorkPermanentlyDeferred() {
        var b = new LightBatchWindow(); b.changed(0); assertTrue(b.defer(0,true,100));
        assertFalse(b.defer(50,false,100)); b.changed(60); assertTrue(b.defer(60,true,100));
        b.clear(); assertFalse(b.defer(61,true,100));
        b.changed(1000); assertTrue(b.defer(1000,true,100)); assertFalse(b.defer(1100,true,100));
    }
}
