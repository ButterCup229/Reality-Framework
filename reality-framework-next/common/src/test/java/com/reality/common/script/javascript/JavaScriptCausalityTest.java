package com.reality.common.script.javascript;

import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;

class JavaScriptCausalityTest {
    @Test void oneClockBatchRemembersAllPlayersAndCannotReuseEitherInAChild(){
        var causality=new JavaScriptCausality();var rule=UUID.randomUUID();var script=UUID.randomUUID();var a=UUID.randomUUID();var b=UUID.randomUUID();
        var participants=Map.of(a,List.of(script),b,List.of(script));var batch=causality.claimBatch(rule,participants);
        causality.wrap(batch,()->{
            assertThrows(IllegalStateException.class,()->causality.claim(a,rule,List.of(script)));
            assertThrows(IllegalStateException.class,()->causality.claim(b,rule,List.of(script)));
        }).run();
        assertDoesNotThrow(()->causality.claimBatch(rule,participants),"next true clock input has a new lineage");
        assertThrows(IllegalArgumentException.class,()->causality.claimBatch(rule,Map.of()));
    }
    @Test void independentEventsCanRepeatTheSameRuleAndScript() {
        var causality=new JavaScriptCausality();var rule=UUID.randomUUID();var script=UUID.randomUUID();
        assertNotSame(causality.claim(rule,List.of(script)),causality.claim(rule,List.of(script)));
    }
    @Test void synchronousCycleAndSharedScriptAreRejected() {
        var causality=new JavaScriptCausality();var rule=UUID.randomUUID();var script=UUID.randomUUID();
        var cascade=causality.claim(rule,List.of(script));
        causality.wrap(cascade,()->{
            assertThrows(IllegalStateException.class,()->causality.claim(rule,List.of(UUID.randomUUID())));
            assertThrows(IllegalStateException.class,()->causality.claim(UUID.randomUUID(),List.of(script)));
            assertSame(cascade,causality.claim(UUID.randomUUID(),List.of(UUID.randomUUID())));
        }).run();
    }
    @Test void asynchronousCommitAndQueuedChangeKeepTheOriginalCascade() throws Exception {
        var causality=new JavaScriptCausality();var rule=UUID.randomUUID();var script=UUID.randomUUID();
        var cascade=causality.claim(rule,List.of(script));var queued=new AtomicReference<BooleanSupplier>();
        CompletableFuture.runAsync(causality.wrap(cascade,()->queued.set(causality.preserveStep(()->{
            assertThrows(IllegalStateException.class,()->causality.claim(rule,List.of(script)));
            return true;
        })))).get(5,TimeUnit.SECONDS);
        assertTrue(queued.get().getAsBoolean());
        assertNotSame(cascade,causality.claim(rule,List.of(script)));
    }
    @Test void siblingsShareVisitedSetAndFailedClaimsDoNotPartiallyReserve() {
        var causality=new JavaScriptCausality();var root=causality.claim(UUID.randomUUID(),List.of());
        var child=UUID.randomUUID();var duplicate=UUID.randomUUID();var fresh=UUID.randomUUID();
        var calls=new ArrayList<Runnable>();
        causality.wrap(root,()->{
            calls.add(causality.preserve(()->causality.claim(child,List.of(duplicate))));
            calls.add(causality.preserve(()->assertThrows(IllegalStateException.class,()->causality.claim(child,List.of(fresh)))));
            calls.add(causality.preserve(()->assertDoesNotThrow(()->causality.claim(UUID.randomUUID(),List.of(fresh)))));
        }).run();
        calls.forEach(Runnable::run);
    }
    @Test void exceptionsRestoreEnclosingAndThenEmptyContext() {
        var causality=new JavaScriptCausality();var outerId=UUID.randomUUID();var innerId=UUID.randomUUID();
        var outer=causality.claim(outerId,List.of());var inner=causality.claim(innerId,List.of());
        causality.wrap(outer,()->{
            assertThrows(IllegalArgumentException.class,()->causality.wrap(inner,()->{throw new IllegalArgumentException();}).run());
            assertThrows(IllegalStateException.class,()->causality.claim(outerId,List.of()));
            assertDoesNotThrow(()->causality.claim(innerId,List.of()));
        }).run();
        assertDoesNotThrow(()->causality.claim(outerId,List.of()));
    }
    @Test void finiteCascadeLimitPreventsUniqueNodeFloods() {
        var causality=new JavaScriptCausality();var cascade=causality.claim(UUID.randomUUID(),List.of());
        causality.wrap(cascade,()->{
            for(int i=1;i<64;i++)causality.claim(UUID.randomUUID(),List.of());
            assertThrows(IllegalStateException.class,()->causality.claim(UUID.randomUUID(),List.of()));
        }).run();
    }
    @Test void failedParentStopsDeferredDescendantAndSessionIsIndependent() {
        var causality=new JavaScriptCausality();var cascade=causality.claim(UUID.randomUUID(),List.of());
        var queued=new AtomicReference<BooleanSupplier>();
        causality.wrap(cascade,()->queued.set(causality.preserveStep(()->true))).run();cascade.fail();
        assertFalse(queued.get().getAsBoolean());
        assertDoesNotThrow(()->new JavaScriptCausality().claim(UUID.randomUUID(),List.of()));
    }
    @Test void nativeCallbacksRetainOriginAndPartitionClaimsByActor(){
        var causality=new JavaScriptCausality();var a=UUID.randomUUID();var b=UUID.randomUUID();var rule=UUID.randomUUID();var script=UUID.randomUUID();
        var cascade=causality.claim(a,rule,List.of(script));var origin=new AtomicReference<JavaScriptOrigin>();
        causality.wrap(cascade,()->origin.set(causality.currentOrigin())).run();
        assertNull(causality.currentOrigin());
        try(var ignored=causality.enterNative(origin.get())){
            assertThrows(IllegalStateException.class,()->causality.claim(a,rule,List.of(script)));
            assertDoesNotThrow(()->causality.claim(b,rule,List.of(script)));
        }
        assertNull(causality.currentOrigin());assertDoesNotThrow(()->causality.claim(a,rule,List.of(script)));
    }
    @Test void nestedNativeCallbackCannotReplaceSynchronousParentAndBypassCycleLimit(){
        var causality=new JavaScriptCausality();var actor=UUID.randomUUID();var rule=UUID.randomUUID();var cascade=causality.claim(actor,rule,List.of());
        causality.wrap(cascade,()->{
            var parent=causality.currentOrigin();
            try(var ignored=causality.enterNative(JavaScriptOrigin.fresh())){
                assertSame(parent,causality.currentOrigin());assertThrows(IllegalStateException.class,()->causality.claim(actor,rule,List.of()));
            }
            assertSame(parent,causality.currentOrigin());
        }).run();
        assertNull(causality.currentOrigin());
    }
}
