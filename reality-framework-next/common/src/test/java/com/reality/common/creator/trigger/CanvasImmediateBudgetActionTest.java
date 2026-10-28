package com.reality.common.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasTimeBudget;

import com.reality.core.event.EventType;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasImmediateBudgetActionTest {
    private static final UUID SOURCE=UUID.randomUUID(),A=UUID.randomUUID(),B=UUID.randomUUID();
    private static CanvasTimeBudgetRuntime runtime(String scope,String mode,long window,CanvasTimeBudgetRuntime.Snapshot snapshot){
        return new CanvasTimeBudgetRuntime(SOURCE,"immediate",new CanvasTimeBudget("pause_ready",scope,"tick",10,1,1,2,1,0),new CanvasEventCombination(mode,List.of(EventType.ON_USE_AIR,EventType.ON_DAMAGE),window),0,snapshot,s->{});
    }
    private static boolean input(CanvasTimeBudgetRuntime r,UUID who,EventType event,long now,String token){
        var plan=r.immediateAction(who,event,now,token);if(plan.progress()!=null)plan.progress().apply();if(plan.debit()!=null)plan.debit().consumeOnly().apply();return plan.debit()!=null;
    }
    @Test void unfundedInputCannotCompleteLaterAndDifferentPlayersCannotPoolEvenSharedCredit(){
        for(String scope:List.of("player","shared")){
            var r=runtime(scope,"all",0,null);assertFalse(input(r,A,EventType.ON_USE_AIR,1,"early"));assertTrue(r.snapshot().progress().isEmpty());
            assertFalse(input(r,A,EventType.ON_DAMAGE,10,"attackA"));assertFalse(input(r,B,EventType.ON_USE_AIR,10,"useB"));assertTrue(r.ready(30).isEmpty());
            assertTrue(input(r,A,EventType.ON_USE_AIR,11,"useA"));assertEquals(0,r.balance(A,11).balance().doubleValue());
            assertEquals(scope.equals("player"),input(r,B,EventType.ON_DAMAGE,12,"attackB"));
            if(scope.equals("shared")){assertTrue(r.ready(30).isEmpty());assertTrue(input(r,B,EventType.ON_DAMAGE,30,"freshB"));}
            assertTrue(r.snapshot().pending().isEmpty());
            assertEquals(Long.MAX_VALUE,r.nextWake(),"actual steps and debit without pending work never start background polling");
        }
    }
    @Test void reloadKeepsPerPlayerStepsAndOrderAndExpiryRemainExplicit(){
        var r=runtime("player","ordered",5,null);assertFalse(input(r,A,EventType.ON_DAMAGE,10,"wrong-first"));assertFalse(input(r,A,EventType.ON_USE_AIR,11,"first"));
        r=runtime("player","ordered",5,r.snapshot());assertFalse(input(r,B,EventType.ON_DAMAGE,12,"other-player"));assertTrue(input(r,A,EventType.ON_DAMAGE,12,"second"));
        assertFalse(input(r,A,EventType.ON_USE_AIR,22,"new-first"));assertFalse(input(r,A,EventType.ON_DAMAGE,28,"expired"));assertTrue(r.snapshot().pending().isEmpty());
    }
    @Test void purePlanAndDefiniteOutputRollbackRestoreFundedFinalStep(){
        var r=runtime("shared","all",0,null);assertFalse(input(r,A,EventType.ON_USE_AIR,10,"use"));var before=r.snapshot();
        var finish=r.immediateAction(A,EventType.ON_DAMAGE,11,"attack");assertNotNull(finish.debit());assertEquals(before,r.snapshot());
        var change=finish.debit().plan("add",.25);change.apply();assertEquals(.25,r.balance(A,11).balance().doubleValue());change.restore();assertEquals(before,r.snapshot());
        assertTrue(input(r,A,EventType.ON_DAMAGE,12,"fresh-attack"));assertTrue(r.ready(100).isEmpty());
    }
    @Test void duplicateTokenAndStaleProgressAreRejectedWithoutAQueue(){
        var r=runtime("player","all",0,null);var first=r.immediateAction(A,EventType.ON_USE_AIR,10,"same");var stale=r.immediateAction(A,EventType.ON_DAMAGE,10,"other");first.progress().apply();
        assertThrows(IllegalStateException.class,()->stale.progress().apply());var duplicate=r.immediateAction(A,EventType.ON_USE_AIR,10,"same");assertNull(duplicate.debit());assertNull(duplicate.progress());assertTrue(r.snapshot().pending().isEmpty());
    }
    @Test void failedPersistenceKeepsBothCreditAndActionProgress(){
        var fail=new AtomicBoolean();var base=runtime("player","all",0,null);var r=new CanvasTimeBudgetRuntime(SOURCE,"immediate",base.snapshot().budget(),base.snapshot().actions(),0,null,s->{if(fail.get())throw new IllegalStateException("disk full");});
        input(r,A,EventType.ON_USE_AIR,10,"use");var saved=r.snapshot();fail.set(true);var step=r.immediateAction(A,EventType.ON_DAMAGE,11,"attack");assertThrows(IllegalStateException.class,()->step.debit().consumeOnly().apply());assertEquals(saved,r.snapshot());assertTrue(r.snapshot().pending().isEmpty());
    }
}
