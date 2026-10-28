package com.reality.neoforge.client.refresh;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RefreshRateGateTest {
    @Test void endlessChangesProduceBoundedUpdatesAndFinalStateCanStillRun(){
        var gate=new RefreshRateGate<String>();int dispatches=0;
        for(int tick=0;tick<100;tick++){
            gate.advance();
            if(gate.ready("section")){gate.dispatched("section",4);dispatches++;}
        }
        assertEquals(25,dispatches);
        for(int i=0;i<4;i++)gate.advance();
        assertTrue(gate.ready("section"));assertEquals(0,gate.size());
    }
    @Test void newNearbyWorkDoesNotDelayUnrelatedPositions(){
        var gate=new RefreshRateGate<String>();gate.dispatched("near",20);
        assertFalse(gate.ready("near"));assertTrue(gate.ready("far"));
    }
    @Test void oldExpiryCannotEraseARescheduledDeadline(){
        var gate=new RefreshRateGate<String>();gate.dispatched("a",4);gate.advance();gate.dispatched("a",10);
        for(int i=0;i<3;i++)gate.advance();
        assertFalse(gate.ready("a"));
        for(int i=0;i<7;i++)gate.advance();
        assertTrue(gate.ready("a"));assertEquals(0,gate.size());
    }
    @Test void historyIsBoundedByRecentDispatchesNotWorldSize(){
        var gate=new RefreshRateGate<Integer>();
        for(int i=0;i<10000;i++){gate.advance();gate.dispatched(i,4);assertTrue(gate.size()<=4);}
        gate.clear();assertEquals(0,gate.size());
    }
}
