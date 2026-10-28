package com.reality.common.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasTimeBudget;

import com.reality.core.event.EventType;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasTimeBudgetRuntimeTest {
    private static final UUID SOURCE = UUID.randomUUID(), A = UUID.randomUUID(), B = UUID.randomUUID(), C = UUID.randomUUID();
    private static final CanvasEventCombination ACTION = new CanvasEventCombination("any", List.of(EventType.ON_INTERACT), 0);
    private static CanvasTimeBudget budget(String scope) { return new CanvasTimeBudget("pause_ready", scope, "tick", 10, 1, 1, 3, 1, 0); }
    private static List<CanvasTimeBudgetRuntime.Audience> audience(UUID player) { return Collections.singletonList(new CanvasTimeBudgetRuntime.Audience(player, 3)); }
    private static CanvasTimeBudgetRuntime runtime(String scope, AtomicReference<CanvasTimeBudgetRuntime.Snapshot> saved) {
        return new CanvasTimeBudgetRuntime(SOURCE, "v1", budget(scope), ACTION, 0, saved.get(), saved::set);
    }
    private static void interact(CanvasTimeBudgetRuntime runtime, UUID player, long now) {
        runtime.accept(player, player, audience(player), EventType.ON_INTERACT, now, "input:"+player+":"+now);
    }
    private static void amount(String expected, CanvasTimeBudgetRuntime runtime, UUID player, long now) {
        assertEquals(0, new BigDecimal(expected).compareTo(runtime.balance(player, now).balance()));
    }

    @Test void timerFirstThenFirstInteractionUsesAlreadyReplenishedPersonalValue() {
        var save = new AtomicReference<CanvasTimeBudgetRuntime.Snapshot>(); var runtime = runtime("player", save);
        runtime.checkpoint(); assertTrue(runtime.ready(10).isEmpty());
        interact(runtime, B, 12);
        var ticket = runtime.ready(12).getFirst(); assertEquals(B, ticket.participant());
        var calls = new AtomicInteger(); assertTrue(runtime.finish(ticket, calls::incrementAndGet));
        assertEquals(1, calls.get()); amount("0", runtime, B, 12);
        assertFalse(runtime.finish(ticket, calls::incrementAndGet)); assertEquals(1, calls.get());
    }

    @Test void oneNativeOperationAdvancesLifecycleStepsAndConsumesOnlyOnce(){
        var aliases=List.of(EventType.ON_USE_AIR,EventType.ON_USE_COMPLETE);
        for(String mode:List.of("any","all","ordered")){
            var save=new AtomicReference<CanvasTimeBudgetRuntime.Snapshot>();
            var runtime=new CanvasTimeBudgetRuntime(SOURCE,"aliases",budget("player"),new CanvasEventCombination(mode,aliases,0),0,null,save::set);
            var before=runtime.snapshot();
            assertNull(runtime.immediateActions(A,aliases,1,e->"early:"+e).debit());assertEquals(before,runtime.snapshot());
            var action=runtime.immediateActions(A,aliases,10,e->"real:"+e);assertNotNull(action.debit(),mode);assertNull(action.progress());assertEquals(before,runtime.snapshot(),"planning does not save progress");
            var change=action.debit().consumeOnly();change.apply();amount("0",runtime,A,10);amount("1",runtime,B,10);
            assertNull(runtime.immediateActions(A,aliases,11,e->"second:"+e).debit(),"no saved insufficient action");
            change.restore();assertEquals(before,runtime.snapshot());
        }
    }

    @Test void insufficientClickIsNotRecordedOrReplayedWhenCreditLaterGrows() {
        var runtime = runtime("player", new AtomicReference<>());
        interact(runtime, A, 2); assertTrue(runtime.ready(9).isEmpty());
        assertFalse(runtime.accept(A, A, audience(A), EventType.ON_INTERACT, 7, "again"));
        assertTrue(runtime.snapshot().pending().isEmpty());assertTrue(runtime.snapshot().progress().isEmpty());
        assertTrue(runtime.ready(10).isEmpty());
        interact(runtime,A,10);
        var ticket = runtime.ready(10).getFirst(); assertEquals(A, ticket.actor());
        assertTrue(runtime.finish(ticket, () -> {}));
        assertTrue(runtime.ready(20).isEmpty()); // a timer never manufactures a new interaction
    }

    @Test void individualConsumptionDoesNotConsumeAnotherPlayersBalance() {
        var runtime = runtime("player", new AtomicReference<>());
        interact(runtime, A, 10); interact(runtime, B, 10);
        var tickets = runtime.ready(10); assertEquals(2, tickets.size());
        assertTrue(runtime.finish(tickets.get(0), () -> {})); amount("1", runtime, B, 10);
        assertTrue(runtime.finish(tickets.get(1), () -> {})); amount("0", runtime, A, 10); amount("0", runtime, B, 10);
    }

    @Test void sharedCreditRejectsAnotherClickRatherThanQueueingItForNextRefill() {
        var runtime = runtime("shared", new AtomicReference<>());
        interact(runtime, A, 10);assertFalse(runtime.accept(B,B,audience(B),EventType.ON_INTERACT,10,"B"));var tickets = runtime.ready(10);
        assertEquals(1,tickets.size());
        assertTrue(runtime.finish(tickets.get(0), () -> {}));
        interact(runtime,B,11);
        assertTrue(runtime.ready(19).isEmpty());
        assertTrue(runtime.ready(20).isEmpty());interact(runtime,B,20);
        assertEquals(B, runtime.ready(20).getFirst().participant());
        assertTrue(runtime.finish(runtime.ready(20).getFirst(), () -> {}));
    }

    @Test void sharingCounterNeverPoolsDifferentPlayersActionSteps() {
        var both = new CanvasEventCombination("all", List.of(EventType.ON_INTERACT, EventType.ON_DAMAGE), 0);
        var runtime = new CanvasTimeBudgetRuntime(SOURCE, "v1", budget("shared"), both, 0, null, state -> {});
        runtime.accept(A, A, audience(A), EventType.ON_INTERACT, 10, "A-interact");
        runtime.accept(B, B, audience(B), EventType.ON_DAMAGE, 11, "B-damage");
        assertTrue(runtime.ready(20).isEmpty());
        runtime.accept(A, A, audience(A), EventType.ON_DAMAGE, 21, "A-damage");
        assertEquals(1, runtime.ready(21).size()); assertEquals(A, runtime.ready(21).getFirst().participant());
    }

    @Test void oneTriggerAudienceCostsOnceAndKeepsActorDistinctFromRecipients() {
        var runtime = runtime("player", new AtomicReference<>());
        runtime.accept(A, A, List.of(new CanvasTimeBudgetRuntime.Audience(B, 3), new CanvasTimeBudgetRuntime.Audience(C, 7)), EventType.ON_INTERACT, 10, "input");
        var ticket = runtime.ready(10).getFirst(); assertEquals(A, ticket.actor()); assertEquals(2, ticket.audience().size());
        assertEquals(List.of(3,7), ticket.audience().stream().map(CanvasTimeBudgetRuntime.Audience::priority).toList());
        assertTrue(runtime.finish(ticket, () -> {})); amount("0", runtime, A, 10);
        assertTrue(runtime.snapshot().pending().isEmpty());
    }

    @Test void normalReloadAndOfflineTimePreserveIdentityAndDoNotReplayEffects() {
        var saved = new AtomicReference<CanvasTimeBudgetRuntime.Snapshot>(); var runtime = runtime("player", saved);
        interact(runtime, A, 10); var roundTrip = com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(saved.get()), CanvasTimeBudgetRuntime.Snapshot.class);
        saved.set(roundTrip); var restored = runtime("player", saved);
        amount("1", restored, A, 1_000_000); // pause-ready stops at threshold, not capacity 3
        var ticket = restored.ready(1_000_000).getFirst(); assertTrue(restored.finish(ticket, () -> {}));
        var again = runtime("player", saved); assertTrue(again.ready(2_000_000).isEmpty());
        amount("1", again, B, 2_000_000); // first visit does not start a new personal clock
    }

    @Test void fixedClockCatchesUpToCapacityWithoutQueueingHistoricalTriggers() {
        var cfg = new CanvasTimeBudget("fixed", "player", "tick", 10, .1, 1, 4, .5, 0);
        var runtime = new CanvasTimeBudgetRuntime(SOURCE, "v1", cfg, ACTION, 0, null, state -> {});
        interact(runtime, A, 1); amount("4", runtime, A, 1_000_000);
        assertTrue(runtime.ready(1_000_000).isEmpty());interact(runtime,A,1_000_000);
        assertEquals(1, runtime.ready(1_000_000).size());
        runtime.finish(runtime.ready(1_000_000).getFirst(), () -> {}); amount("3.5", runtime, A, 1_000_000);
        assertTrue(runtime.ready(2_000_000).isEmpty());
    }

    @Test void saveFailureBeforeOutputRunsNoOutputAndRetainsSnapshot() {
        var fail = new AtomicBoolean(); var runtime = new CanvasTimeBudgetRuntime(SOURCE, "v1", budget("player"), ACTION, 0, null, s -> { if (fail.get()) throw new IllegalStateException("disk"); });
        interact(runtime, A, 10); var before = runtime.snapshot(); var ticket = runtime.ready(10).getFirst(); fail.set(true);
        assertThrows(IllegalStateException.class, () -> runtime.finish(ticket, () -> fail("must not run")));
        assertEquals(before, runtime.snapshot());
    }

    @Test void definiteOutputFailureDoesNotConsumeAndCanRetry() {
        var runtime = runtime("player", new AtomicReference<>()); interact(runtime, A, 10);
        var ticket = runtime.ready(10).getFirst();
        assertThrows(IllegalStateException.class, () -> runtime.finish(ticket, () -> { throw new IllegalStateException("rolled back"); }));
        amount("1", runtime, A, 10); assertFalse(runtime.snapshot().pending().getFirst().executing());
        assertTrue(runtime.finish(runtime.ready(11).getFirst(), () -> {})); amount("0", runtime, A, 11);
    }

    @Test void failureAfterOutputFreezesExecutingRecordAcrossReload() {
        var saved = new AtomicReference<CanvasTimeBudgetRuntime.Snapshot>(); var rejectSettlement = new AtomicBoolean();
        var runtime = new CanvasTimeBudgetRuntime(SOURCE, "v1", budget("player"), ACTION, 0, null, s -> { if (rejectSettlement.get() && s.pending().isEmpty()) throw new IllegalStateException("save after output"); saved.set(s); });
        interact(runtime, A, 10); rejectSettlement.set(true); var calls = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> runtime.finish(runtime.ready(10).getFirst(), calls::incrementAndGet));
        assertEquals(1, calls.get()); assertTrue(saved.get().pending().getFirst().executing());
        assertTrue(runtime("player", saved).ready(1000).isEmpty());
    }

    @Test void uncertainRollbackIsFrozenAndNeverAutoRetried() {
        var saved = new AtomicReference<CanvasTimeBudgetRuntime.Snapshot>(); var runtime = runtime("shared", saved); interact(runtime, A, 10);
        var uncertain = new IllegalStateException("partial write"); uncertain.addSuppressed(new IllegalStateException("rollback failed"));
        assertThrows(IllegalStateException.class, () -> runtime.finish(runtime.ready(10).getFirst(), () -> { throw uncertain; }));
        interact(runtime, B, 11); assertTrue(runtime.ready(100).isEmpty()); // shared credit also blocked
    }

    @Test void unrelatedReentrantInputSurvivesSettlementButSameSharedCreditIsLocked() {
        var runtime = runtime("player", new AtomicReference<>()); interact(runtime, A, 10);
        assertTrue(runtime.finish(runtime.ready(10).getFirst(), () -> interact(runtime, B, 10)));
        assertEquals(B, runtime.ready(10).getFirst().participant());
        var shared = runtime("shared", new AtomicReference<>()); interact(shared, A, 10); interact(shared, B, 10);
        assertTrue(shared.finish(shared.ready(10).getFirst(), () -> assertTrue(shared.ready(10).isEmpty())));
    }

    @Test void duplicateInputAndForgedAudienceCannotSpendOrRepeat() {
        var runtime = runtime("player", new AtomicReference<>()); interact(runtime, A, 10);
        var ticket = runtime.ready(10).getFirst();
        assertThrows(IllegalArgumentException.class, () -> runtime.finish(new CanvasTimeBudgetRuntime.Ticket(ticket.request(), B, B, audience(B), 10), () -> fail("forged")));
        runtime.finish(ticket, () -> {}); interact(runtime, A, 10);
        assertTrue(runtime.snapshot().pending().isEmpty());
    }

    @Test void idlePollingAndOfflineBackoffDoNotWriteProgress() {
        var writes = new AtomicInteger(); var runtime = new CanvasTimeBudgetRuntime(SOURCE, "v1", budget("player"), ACTION, 0, null, s -> writes.incrementAndGet());
        runtime.checkpoint(); runtime.checkpoint(); assertEquals(1, writes.get());
        for (long now = 0; now < 1000; now++) assertTrue(runtime.ready(now).isEmpty());
        assertEquals(1, writes.get()); interact(runtime, A, 1000);
        var ticket = runtime.ready(1000).getFirst(); runtime.defer(ticket, 1100);
        for (long now = 1001; now < 1100; now++) assertTrue(runtime.ready(now).isEmpty());
        assertEquals(2, writes.get()); assertEquals(1, runtime.ready(1100).size());
    }

    @Test void outputRefillSurvivesConsumptionAndCompletion() {
        var runtime = runtime("player", new AtomicReference<>()); interact(runtime, A, 10);
        assertTrue(runtime.finish(runtime.ready(10).getFirst(), () -> {
            amount("0", runtime, A, 10);
            runtime.target(A, 10).plan("add", .5).apply();
        }));
        amount("0.5", runtime, A, 10);
        assertEquals(20L, runtime.balance(A, 10).nextTick());
    }

    @Test void failedOutputRestoresBalanceAndPausedClock() {
        var runtime = runtime("player", new AtomicReference<>()); interact(runtime, A, 10);
        assertThrows(IllegalStateException.class, () -> runtime.finish(runtime.ready(10).getFirst(), () -> {
            var change = runtime.target(A, 10).plan("add", .5); change.apply(); change.restore();
            throw new IllegalStateException("native outputs rolled back");
        }));
        amount("1", runtime, A, 10);
        assertNull(runtime.balance(A, 10).nextTick());
        assertEquals(1, runtime.ready(10).size());
    }

    @Test void staleBudgetWriteCannotOverwriteNewBalance() {
        var runtime = runtime("player", new AtomicReference<>());
        var old = runtime.target(A, 0).plan("set", 1);
        runtime.target(A, 0).plan("set", 2).apply();
        assertThrows(IllegalStateException.class, old::apply);
        amount("2", runtime, A, 0);
    }

    @Test void copiedSourceOrChangedConfigMustNotBorrowProgress() {
        var saved = new AtomicReference<CanvasTimeBudgetRuntime.Snapshot>(); var runtime = runtime("player", saved); interact(runtime, A, 10);
        assertThrows(IllegalArgumentException.class, () -> new CanvasTimeBudgetRuntime(UUID.randomUUID(), "v1", budget("player"), ACTION, 0, saved.get(), s -> {}));
        assertThrows(IllegalArgumentException.class, () -> new CanvasTimeBudgetRuntime(SOURCE, "v2", budget("player"), ACTION, 0, saved.get(), s -> {}));
        assertThrows(IllegalArgumentException.class, () -> new CanvasTimeBudgetRuntime(SOURCE, "v1", budget("shared"), ACTION, 0, saved.get(), s -> {}));
        assertThrows(IllegalArgumentException.class, () -> runtime.accept(null, null, audience(B), EventType.ON_INTERACT, 1, "no actor"));
    }

    @Test void legacyClickFirstProgressIsArchivedWhileBalancesAndUncertainWritesSurvive() {
        var saved=new AtomicReference<CanvasTimeBudgetRuntime.Snapshot>();var runtime=runtime("player",saved);
        runtime.target(A,0).plan("set",2).apply();interact(runtime,A,1);var current=runtime.snapshot();
        var old=new CanvasTimeBudgetRuntime.Snapshot(1,current.source(),current.generation(),current.activation(),current.budget(),current.actions(),current.counters(),current.progress(),current.pending());
        saved.set(old);var restored=runtime("player",saved);assertEquals(old,saved.get(),"construction does not write");
        amount("2",restored,A,100);assertTrue(restored.ready(100).isEmpty());assertTrue(restored.snapshot().progress().isEmpty());
        assertEquals(old.pending(),restored.snapshot().legacy().pending());restored.checkpoint();assertEquals(2,saved.get().format());
        assertTrue(runtime("player",saved).ready(100).isEmpty());
        // Already executing old writes remain frozen, not refunded or automatically repeated.
        var uncertain=new CanvasTimeBudgetRuntime.Snapshot(1,old.source(),old.generation(),old.activation(),old.budget(),old.actions(),old.counters(),old.progress(),old.pending().stream().map(p->p.mark(true)).toList());
        saved.set(uncertain);restored=runtime("player",saved);assertTrue(restored.ready(100).isEmpty());assertFalse(restored.accept(A,A,audience(A),EventType.ON_INTERACT,100,"new"));
        assertTrue(restored.snapshot().pending().getFirst().executing());
    }

    @Test void creditRemovedBeforeSettlementCannotResurrectOldClickAfterRefill() {
        var runtime=runtime("player",new AtomicReference<>());interact(runtime,A,10);
        runtime.target(A,10).plan("set",0).apply();assertTrue(runtime.ready(10).isEmpty());assertTrue(runtime.snapshot().pending().isEmpty());
        assertTrue(runtime.ready(20).isEmpty());interact(runtime,A,20);assertEquals(1,runtime.ready(20).size());
    }

    @Test void insufficientCombinationStepIsNotPartOfLaterCompletion() {
        var both=new CanvasEventCombination("all",List.of(EventType.ON_INTERACT,EventType.ON_DAMAGE),0);
        var runtime=new CanvasTimeBudgetRuntime(SOURCE,"v1",budget("player"),both,0,null,s->{});
        assertFalse(runtime.accept(A,A,audience(A),EventType.ON_INTERACT,1,"too-early"));
        assertTrue(runtime.accept(A,A,audience(A),EventType.ON_DAMAGE,10,"damage"));assertTrue(runtime.ready(10).isEmpty());
        assertTrue(runtime.accept(A,A,audience(A),EventType.ON_INTERACT,11,"fresh-click"));assertEquals(1,runtime.ready(11).size());
    }
}
