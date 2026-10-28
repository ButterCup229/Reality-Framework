package com.reality.common.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasTimeBudget;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasBudgetDelayTest {
    static final UUID SOURCE=UUID.randomUUID(),A=UUID.randomUUID(),B=UUID.randomUUID();
    static final CanvasEventCombination ACTION=new CanvasEventCombination("any",List.of(EventType.ON_INTERACT),0);
    @TempDir Path temp;
    static CanvasTimeBudget budget(String scope,double initial){return new CanvasTimeBudget("pause_ready",scope,"tick",10,1,1,3,1,initial);}
    static List<CanvasTimeBudgetRuntime.Audience> audience(UUID who){return List.of(new CanvasTimeBudgetRuntime.Audience(who,4));}
    static CanvasTimeBudgetRuntime runtime(String scope,double initial,CanvasEventCombination actions,AtomicReference<CanvasTimeBudgetRuntime.Snapshot> saved){
        return new CanvasTimeBudgetRuntime(SOURCE,"paid-delay",budget(scope,initial),actions,0,saved.get(),saved::set);
    }
    static boolean accept(CanvasTimeBudgetRuntime r,UUID who,long now,String token){return r.acceptDelayed(who,who,audience(who),EventType.ON_INTERACT,now,token,20);}
    static void amount(double value,CanvasTimeBudgetRuntime r,UUID who,long now){assertEquals(0,BigDecimal.valueOf(value).compareTo(r.balance(who,now).balance()));}

    @Test void insufficientInputNeverCreatesWaitAndOnlyAFreshFundedInputCanStartOne(){
        var saved=new AtomicReference<CanvasTimeBudgetRuntime.Snapshot>();var r=runtime("player",0,ACTION,saved);r.checkpoint();var before=saved.get();
        assertFalse(accept(r,A,1,"early"));assertSame(before,saved.get());assertTrue(r.ready(10).isEmpty());
        assertTrue(accept(r,A,10,"actual"));amount(0,r,A,10);assertEquals(3,saved.get().format());
        assertTrue(r.ready(29).isEmpty());assertEquals(30,r.nextWake());var t=r.ready(30).getFirst();
        assertEquals(A,t.actor());assertEquals(30,t.due());assertTrue(r.finish(t,()->{}));amount(1,r,A,30);
        assertTrue(r.ready(100).isEmpty());
    }
    @Test void sharedBalanceIsConsumedAtAcceptanceButWaitsRemainPerPlayer(){
        var r=runtime("shared",2,ACTION,new AtomicReference<>());
        assertTrue(accept(r,A,0,"a"));assertFalse(accept(r,A,1,"again"));amount(1,r,A,1);
        assertTrue(accept(r,B,1,"b"));amount(0,r,A,1);assertEquals(2,r.snapshot().pending().size());
        var t=r.ready(20).getFirst();assertEquals(A,t.actor());assertTrue(r.finish(t,()->{}));
        assertEquals(B,r.ready(21).getFirst().actor());assertTrue(r.finish(r.ready(21).getFirst(),()->{}));
        assertFalse(r.hasDelays());amount(1,r,A,21);
    }
    @Test void completionDoesNotDebitAgainOrRecheckCreditAndEffectsUseTheCurrentBalance(){
        var r=runtime("player",1,ACTION,new AtomicReference<>());assertTrue(accept(r,A,0,"a"));
        r.target(A,19).plan("set",0).apply();assertFalse(r.snapshot().budget().ready(r.balance(A,20)));
        var t=r.ready(20).getFirst();assertTrue(r.finish(t,()->r.target(A,20).plan("add",.25).apply()));
        amount(.25,r,A,20);assertFalse(r.finish(t,()->fail("no duplicate completion")));
    }
    @Test void allCombinationKeepsPersonalStepsAndPaysOnlyAtCompletion(){
        var all=new CanvasEventCombination("all",List.of(EventType.ON_INTERACT,EventType.ON_DAMAGE),0);
        var r=runtime("shared",2,all,new AtomicReference<>());
        assertTrue(accept(r,A,0,"a-first"));amount(2,r,A,0);assertFalse(r.hasDelays());
        assertTrue(r.acceptDelayed(B,B,audience(B),EventType.ON_DAMAGE,1,"b-only",20));assertFalse(r.hasDelays());
        assertTrue(r.acceptDelayed(A,A,audience(A),EventType.ON_DAMAGE,2,"a-finish",20));amount(1,r,A,2);
        assertFalse(accept(r,A,3,"blocked"));assertEquals(22,r.snapshot().pending().getFirst().due());
    }
    @Test void groupCostsOnceAndSerializationRetainsDueActorPriorityAndCost(){
        var saved=new AtomicReference<CanvasTimeBudgetRuntime.Snapshot>();var r=runtime("player",2,ACTION,saved);
        r.acceptDelayed(A,A,List.of(new CanvasTimeBudgetRuntime.Audience(A,1),new CanvasTimeBudgetRuntime.Audience(B,8)),EventType.ON_INTERACT,0,"group",20);
        amount(1,r,A,0);saved.set(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(saved.get()),CanvasTimeBudgetRuntime.Snapshot.class));
        var restored=runtime("player",2,ACTION,saved);assertTrue(restored.ready(19).isEmpty());var t=restored.ready(20).getFirst();assertEquals(List.of(1,8),t.audience().stream().map(CanvasTimeBudgetRuntime.Audience::priority).toList());
        restored.defer(t,40);assertTrue(restored.ready(39).isEmpty());assertTrue(restored.finish(restored.ready(40).getFirst(),()->{}));amount(1,restored,A,40);
    }
    @Test void debitAndWaitAreOneAtomicSaveAndAnIoFailureCannotLeaveEitherHalf(){
        var original=new AtomicReference<CanvasTimeBudgetRuntime.Snapshot>();var failing=new AtomicBoolean();
        var r=new CanvasTimeBudgetRuntime(SOURCE,"paid-delay",budget("player",1),ACTION,0,null,s->{if(failing.get())throw new IllegalStateException("disk");original.set(s);});
        r.checkpoint();var old=original.get();failing.set(true);assertThrows(IllegalStateException.class,()->accept(r,A,0,"a"));
        assertSame(old,r.snapshot());assertSame(old,original.get());amount(1,r,A,0);assertFalse(r.hasDelays());
    }
    @Test void cancellationDoesNotRefundAndFailedCancellationCannotBeUndoneByReentering(){
        var failing=new AtomicBoolean();var r=new CanvasTimeBudgetRuntime(SOURCE,"paid-delay",budget("player",1),ACTION,0,null,s->{if(failing.get())throw new IllegalStateException("disk");});
        accept(r,A,0,"a");var t=r.delayed(1).getFirst();failing.set(true);assertThrows(IllegalStateException.class,()->r.cancel(t));
        assertThrows(IllegalStateException.class,()->r.ready(20));assertFalse(r.finish(new CanvasTimeBudgetRuntime.Ticket(t.request(),t.participant(),t.actor(),t.audience(),20,t.due()),()->fail("cancelled")));
        failing.set(false);assertTrue(r.ready(20).isEmpty());assertFalse(r.hasDelays());amount(0,r,A,1);
    }
    @Test void failedEffectRetainsThePaidWaitButUncertainCompletionNeverReplays(){
        var saved=new AtomicReference<CanvasTimeBudgetRuntime.Snapshot>();var r=runtime("player",1,ACTION,saved);accept(r,A,0,"a");var t=r.ready(20).getFirst();
        assertThrows(IllegalStateException.class,()->r.finish(t,()->{throw new IllegalStateException("rolled back");}));assertFalse(r.snapshot().pending().getFirst().executing());amount(0,r,A,0);
        var uncertain=new IllegalStateException("unknown");uncertain.addSuppressed(new IllegalStateException("rollback failed"));assertThrows(IllegalStateException.class,()->r.finish(t,()->{throw uncertain;}));
        assertTrue(r.snapshot().pending().getFirst().executing());assertTrue(runtime("player",1,ACTION,saved).ready(100).isEmpty());assertFalse(r.hasDelays());
    }
    @Test void boundedTimesAndTamperedTicketsCannotConsumeOrExecute(){
        var r=runtime("player",1,ACTION,new AtomicReference<>());
        assertThrows(IllegalArgumentException.class,()->r.acceptDelayed(A,A,audience(A),EventType.ON_INTERACT,CanvasTimeBudget.MAX_TICK,"late",1));assertFalse(r.hasDelays());
        accept(r,A,0,"a");var t=r.delayed(1).getFirst();assertFalse(r.finish(t,()->fail("too early")));
        assertThrows(IllegalArgumentException.class,()->r.finish(new CanvasTimeBudgetRuntime.Ticket(t.request(),A,A,t.audience(),20),()->fail("forged")));
    }
    @Test void newWaitCannotBeSmuggledIntoOldFormatsAndDiskReloadKeepsPaidState()throws Exception{
        var store=new CanvasTimeBudgetStore(temp);var r=new CanvasTimeBudgetRuntime(SOURCE,"paid-delay",budget("shared",2),ACTION,0,null,s->{try{store.save(s);}catch(Exception e){throw new RuntimeException(e);}});accept(r,A,0,"a");
        var old=r.snapshot();assertThrows(IllegalArgumentException.class,()->new CanvasTimeBudgetRuntime.Snapshot(2,old.source(),old.generation(),old.activation(),old.budget(),old.actions(),old.counters(),old.progress(),old.pending()));
        assertThrows(IllegalArgumentException.class,()->new CanvasTimeBudgetStore.Catalog(2,List.of(old)));
        var reloaded=new CanvasTimeBudgetStore(temp);assertEquals(old,reloaded.find(SOURCE,"paid-delay"));assertEquals(3,reloaded.catalog().format());
    }
}
