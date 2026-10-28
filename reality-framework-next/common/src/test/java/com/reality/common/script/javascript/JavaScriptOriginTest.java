package com.reality.common.script.javascript;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class JavaScriptOriginTest {
    @TempDir Path directory;
    @Test void sameRuleAndScriptAreIndependentForDifferentPlayers(){
        var origin=JavaScriptOrigin.fresh();var a=UUID.randomUUID();var b=UUID.randomUUID();var rule=UUID.randomUUID();var script=UUID.randomUUID();
        origin.claim(a,rule,List.of(script));assertDoesNotThrow(()->origin.claim(b,rule,List.of(script)));
        assertThrows(IllegalStateException.class,()->origin.claim(a,rule,List.of(script)));assertEquals(2,origin.snapshot().rules().size());
    }
    @Test void snapshotsDefendCopiesAndNeverForgetVisitedOrFailure(){
        var origin=JavaScriptOrigin.fresh();var old=origin.snapshot();origin.claim(UUID.randomUUID(),UUID.randomUUID(),List.of(UUID.randomUUID()));origin.fail();origin.merge(old);
        assertFalse(origin.valid());assertEquals(1,origin.snapshot().rules().size());assertThrows(UnsupportedOperationException.class,()->origin.snapshot().rules().clear());
        assertThrows(IllegalArgumentException.class,()->origin.merge(JavaScriptOrigin.fresh().snapshot()));
    }
    @Test void duplicateClaimDoesNotConsumeFreshNodes(){
        var origin=JavaScriptOrigin.fresh();var actor=UUID.randomUUID();var old=UUID.randomUUID();var fresh=UUID.randomUUID();
        origin.claim(actor,UUID.randomUUID(),List.of(old));
        assertThrows(IllegalStateException.class,()->origin.claim(actor,UUID.randomUUID(),List.of(old,fresh)));
        assertDoesNotThrow(()->origin.claim(actor,UUID.randomUUID(),List.of(fresh)));
    }
    @Test void claimsAreDurableBeforeTheyReturnAndOldNbtCannotEraseSiblingVisits()throws Exception{
        var ledger=new JavaScriptOriginLedger(directory);var origin=ledger.track(JavaScriptOrigin.fresh());var staleNbt=origin.snapshot();var actor=UUID.randomUUID();var rule=UUID.randomUUID();
        origin.claim(actor,rule,List.of(UUID.randomUUID()));
        var reloaded=new JavaScriptOriginLedger(directory);var fromStale=reloaded.restore(staleNbt);
        assertThrows(IllegalStateException.class,()->fromStale.claim(actor,rule,List.of()));assertEquals(origin.snapshot(),fromStale.snapshot());
        assertSame(fromStale,reloaded.restore(staleNbt));
    }
    @Test void independentlyReloadedSiblingSnapshotsJoinMonotonically()throws Exception{
        var ledger=new JavaScriptOriginLedger(directory);var origin=ledger.track(JavaScriptOrigin.fresh());var first=origin.snapshot();
        var sibling=new JavaScriptOrigin(first);sibling.claim(UUID.randomUUID(),UUID.randomUUID(),List.of(UUID.randomUUID()));
        origin.claim(UUID.randomUUID(),UUID.randomUUID(),List.of(UUID.randomUUID()));
        assertSame(origin,ledger.restore(sibling.snapshot()));assertEquals(2,origin.snapshot().rules().size());
        assertEquals(origin.snapshot(),new JavaScriptOriginLedger(directory).restore(first).snapshot());
    }
    @Test void missingAndCorruptLedgerCannotBeTreatedAsFreshRoot()throws Exception{
        var ledger=new JavaScriptOriginLedger(directory);var untracked=JavaScriptOrigin.fresh();assertThrows(java.io.IOException.class,()->ledger.restore(untracked.snapshot()));
        var origin=ledger.track(untracked);var snapshot=origin.snapshot();Files.writeString(directory.resolve(snapshot.id()+".json"),"{}");
        var reopened=new JavaScriptOriginLedger(directory);assertThrows(java.io.IOException.class,()->reopened.restore(snapshot));
    }
    @Test void malformedDuplicateAndNonfiniteMetadataAreRejected(){
        var origin=JavaScriptOrigin.fresh();origin.claim(UUID.randomUUID(),UUID.randomUUID(),List.of());var json=JavaScriptOriginLedger.encode(origin.snapshot());
        assertEquals(origin.snapshot(),JavaScriptOriginLedger.decode(json));
        json.getAsJsonArray("rules").add(json.getAsJsonArray("rules").get(0));assertThrows(IllegalArgumentException.class,()->JavaScriptOriginLedger.decode(json));
        var unknown=JavaScriptOriginLedger.encode(origin.snapshot());unknown.addProperty("extra",true);assertThrows(IllegalArgumentException.class,()->JavaScriptOriginLedger.decode(unknown));
    }
    @Test void failureToPersistBlocksLiveOriginAndDoesNotPermitReplay()throws Exception{
        var origin=JavaScriptOrigin.fresh();origin.makeDurable(snapshot->{if(!snapshot.rules().isEmpty())throw new IllegalStateException("disk failure");});
        assertThrows(IllegalStateException.class,()->origin.claim(UUID.randomUUID(),UUID.randomUUID(),List.of()));assertFalse(origin.valid());
        assertThrows(IllegalStateException.class,()->origin.claim(UUID.randomUUID(),UUID.randomUUID(),List.of()));
    }
    @Test void totalVisitsRemainBounded(){
        var origin=JavaScriptOrigin.fresh();for(int i=0;i<JavaScriptOrigin.MAX_RULES;i++)origin.claim(UUID.randomUUID(),UUID.randomUUID(),List.of());
        assertThrows(IllegalArgumentException.class,()->origin.claim(UUID.randomUUID(),UUID.randomUUID(),List.of()));assertEquals(JavaScriptOrigin.MAX_RULES,origin.snapshot().rules().size());
    }
    @Test void failureCleanupCannotThrowAgainWhenDurableStorageFails(){
        var origin=JavaScriptOrigin.fresh();origin.makeDurable(snapshot->{if(snapshot.failed())throw new IllegalStateException("disk offline");});
        assertDoesNotThrow(origin::fail);assertFalse(origin.valid());assertThrows(IllegalStateException.class,origin::requireValid);
    }
    @Test void historicalRecordCountDoesNotBecomeWorldLifetimeEventLimit()throws Exception{
        JavaScriptOrigin.Snapshot last=null;
        for(int i=0;i<=JavaScriptOriginLedger.MAX_ORIGINS;i++){
            last=JavaScriptOrigin.fresh().snapshot();Files.writeString(directory.resolve(last.id()+".json"),JavaScriptOriginLedger.encode(last).toString());
        }
        var ledger=new JavaScriptOriginLedger(directory);assertEquals(last,ledger.restore(last).snapshot());
        assertTrue(ledger.track(JavaScriptOrigin.fresh()).valid());
    }
    @Test void reopeningSameWorldRebindsDurabilityButAnotherWorldCannotAdoptLiveOrigin()throws Exception{
        var origin=new JavaScriptOriginLedger(directory).track(JavaScriptOrigin.fresh());
        var reloaded=new JavaScriptOriginLedger(directory).track(origin);assertNotSame(origin,reloaded);assertEquals(origin.snapshot(),reloaded.snapshot());
        var actor=UUID.randomUUID();var rule=UUID.randomUUID();reloaded.claim(actor,rule,List.of());
        assertEquals(reloaded.snapshot(),new JavaScriptOriginLedger(directory).restore(origin.snapshot()).snapshot());
        var other=directory.resolve("different-world");assertThrows(java.io.IOException.class,()->new JavaScriptOriginLedger(other).track(origin));
    }
    @Test void fullNewOriginBudgetKeepsReservedSpaceForExistingOriginUpdates()throws Exception{
        var original=JavaScriptOrigin.fresh();long initialBytes=JavaScriptOriginLedger.encode(original.snapshot()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        var ledger=new JavaScriptOriginLedger(directory,2,initialBytes+220,220);
        ledger.track(original);assertThrows(java.io.IOException.class,()->ledger.track(JavaScriptOrigin.fresh()));
        original.claim(UUID.randomUUID(),UUID.randomUUID(),List.of());
        assertEquals(1,ledger.storageUsage().records());assertTrue(ledger.storageUsage().bytes()>initialBytes);
        assertEquals(original.snapshot(),new JavaScriptOriginLedger(directory).restore(original.snapshot()).snapshot());
        try(var files=Files.list(directory)){assertEquals(1,files.filter(path->path.toString().endsWith(".json")).count());}
    }
    @Test void concurrentOriginWritesAndFailureKeepExactBudgetWithoutLockInversion()throws Exception{
        var ledger=new JavaScriptOriginLedger(directory,2,8192,1024);var a=ledger.track(JavaScriptOrigin.fresh());var b=ledger.track(JavaScriptOrigin.fresh());
        var start=new java.util.concurrent.CountDownLatch(1);
        try(var workers=java.util.concurrent.Executors.newFixedThreadPool(2)){
            var first=workers.submit(()->{start.await();for(int i=0;i<8;i++)a.claim(UUID.randomUUID(),UUID.randomUUID(),List.of());a.fail();return null;});
            var second=workers.submit(()->{start.await();for(int i=0;i<8;i++)b.claim(UUID.randomUUID(),UUID.randomUUID(),List.of());return null;});
            start.countDown();first.get(5,java.util.concurrent.TimeUnit.SECONDS);second.get(5,java.util.concurrent.TimeUnit.SECONDS);
        }
        long stored=0;try(var files=Files.list(directory)){for(var file:files.toList())stored+=Files.size(file);}
        assertEquals(stored,ledger.storageUsage().bytes());assertEquals(2,ledger.storageUsage().records());assertFalse(a.valid());assertTrue(b.valid());
        assertThrows(java.io.IOException.class,()->ledger.track(JavaScriptOrigin.fresh()));assertEquals(2,ledger.storageUsage().records());
        assertEquals(a.snapshot(),new JavaScriptOriginLedger(directory).restore(a.snapshot()).snapshot());
        assertEquals(b.snapshot(),new JavaScriptOriginLedger(directory).restore(b.snapshot()).snapshot());
    }
}
