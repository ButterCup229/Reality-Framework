package com.reality.common.creator.rule;

import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.authoring.ExternalRuleCompilerTest;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasTriggerMounts;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
public class ExternalRuleProgressStoreTest{
    @TempDir Path dir;
    public static ExternalRule rule(long generation){var b=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule();return new ExternalRule(b.id(),b.name(),true,"eat",20,"*","event",b.program(),null,new CanvasEventCombination("all",List.of(EventType.ON_EAT_COMPLETE,EventType.ON_DAMAGE),0),generation);}
    @Test void playersNeverPoolProgressAndReloadKeepsEachAccumulator()throws Exception{
        var a=UUID.randomUUID();var b=UUID.randomUUID();var count=new AtomicInteger();var store=new ExternalRuleProgressStore(dir);var r=rule(1);
        assertFalse(Files.exists(dir.resolve("rule-progress")));store.read(a);assertFalse(Files.exists(dir.resolve("rule-progress")));
        assertFalse(store.accept(r,a,EventType.ON_EAT_COMPLETE,1,"a-eat",count::incrementAndGet));assertFalse(store.accept(r,b,EventType.ON_DAMAGE,2,"b-attack",count::incrementAndGet));assertEquals(0,count.get());
        store=new ExternalRuleProgressStore(dir);assertTrue(store.accept(r,a,EventType.ON_DAMAGE,3,"a-attack",count::incrementAndGet));assertFalse(store.accept(r,a,EventType.ON_DAMAGE,3,"a-attack",count::incrementAndGet));
        assertTrue(store.accept(r,b,EventType.ON_EAT_COMPLETE,4,"b-eat",count::incrementAndGet));assertEquals(2,count.get());
    }
    @Test void newGenerationResetsOnlyThatRuleAndFailureDoesNotConsumeCompletion()throws Exception{
        var a=UUID.randomUUID();var store=new ExternalRuleProgressStore(dir);var r=rule(1);var count=new AtomicInteger();
        store.accept(r,a,EventType.ON_EAT_COMPLETE,1,"eat",count::incrementAndGet);
        var failingStore=store;assertThrows(IllegalStateException.class,()->failingStore.accept(r,a,EventType.ON_DAMAGE,2,"attack",()->{throw new IllegalStateException("output rejected");}));
        assertTrue(new ExternalRuleProgressStore(dir).accept(r,a,EventType.ON_DAMAGE,3,"retry",count::incrementAndGet));
        store=new ExternalRuleProgressStore(dir);store.accept(r,a,EventType.ON_EAT_COMPLETE,4,"eat2",count::incrementAndGet);
        assertFalse(store.accept(rule(2),a,EventType.ON_DAMAGE,5,"attack-new",count::incrementAndGet));assertEquals(1,count.get());
    }
    @Test void interruptedOrFailedRollbackIsNotBlindlyReplayed()throws Exception{
        var a=UUID.randomUUID();var store=new ExternalRuleProgressStore(dir);var r=rule(1);store.accept(r,a,EventType.ON_EAT_COMPLETE,1,"eat",()->{});
        var failure=new IllegalStateException("failure");failure.addSuppressed(new IllegalStateException("rollback uncertain"));
        assertThrows(IllegalStateException.class,()->store.accept(r,a,EventType.ON_DAMAGE,2,"attack",()->{throw failure;}));
        var reloaded=new ExternalRuleProgressStore(dir);assertEquals("EXECUTING",reloaded.read(a).entries().getFirst().status());assertThrows(IllegalStateException.class,()->reloaded.accept(r,a,EventType.ON_DAMAGE,3,"retry",()->fail("must not replay")));
    }
    @Test void corruptIdentityAndWriteFailurePreserveExistingData()throws Exception{
        var a=UUID.randomUUID();var root=dir.resolve("rule-progress");Files.createDirectories(root);var path=root.resolve(a+".json");String original="{\"format\":1,\"player\":\""+UUID.randomUUID()+"\",\"entries\":[]}";Files.writeString(path,original);
        assertThrows(java.io.IOException.class,()->new ExternalRuleProgressStore(dir).read(a));assertEquals(original,Files.readString(path));
        var b=UUID.randomUUID();var store=new ExternalRuleProgressStore(dir);store.read(b);Files.createDirectory(root.resolve(b+".json"));assertThrows(java.io.IOException.class,()->store.accept(rule(1),b,EventType.ON_EAT_COMPLETE,1,"eat",()->fail("no output before durable state")));assertTrue(store.read(b).entries().isEmpty());
    }
    @Test void repeatedCollectedEventDoesNotRewriteFile()throws Exception{
        var player=UUID.randomUUID();var store=new ExternalRuleProgressStore(dir);var r=rule(1);store.accept(r,player,EventType.ON_EAT_COMPLETE,1,"initial",()->{});
        var path=dir.resolve("rule-progress").resolve(player+".json");String before=Files.readString(path);var modified=Files.getLastModifiedTime(path);
        for(int i=2;i<10002;i++)assertFalse(store.accept(r,player,EventType.ON_EAT_COMPLETE,i,"repeat-"+i,()->fail("not complete")));
        assertEquals(before,Files.readString(path));assertEquals(modified,Files.getLastModifiedTime(path));assertTrue(store.accept(r,player,EventType.ON_DAMAGE,10002,"finish",()->{}));
    }
    public static ExternalRule delayed(long generation){
        var r=rule(generation);return new ExternalRule(r.id(),r.name(),true,r.event(),r.ticks(),r.dimension(),r.scope(),r.program(),new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"delay","tick",5,"continue")),r.combination(),generation);
    }
    @Test void combinationAndWaitPersistTogetherAndNeverCollectNextRoundWhileWaiting()throws Exception{
        var a=UUID.randomUUID();var b=UUID.randomUUID();var r=delayed(1);var store=new ExternalRuleProgressStore(dir);var count=new AtomicInteger();
        store.accept(r,a,EventType.ON_EAT_COMPLETE,1,"eat",7,count::incrementAndGet);
        assertTrue(store.accept(r,a,EventType.ON_DAMAGE,2,"attack",7,count::incrementAndGet));assertEquals(0,count.get());
        var state=store.entry(r,a);assertEquals("WAITING",state.status());assertEquals(7,state.pending().due());assertEquals(7,state.pending().priority());
        var file=dir.resolve("rule-progress").resolve(a+".json");var bytes=Files.readString(file);var modified=Files.getLastModifiedTime(file);
        for(int i=0;i<10000;i++)assertFalse(store.accept(r,a,EventType.ON_EAT_COMPLETE,3+i,"ignored-"+i,count::incrementAndGet));
        assertEquals(bytes,Files.readString(file));assertEquals(modified,Files.getLastModifiedTime(file));
        var reloaded=new ExternalRuleProgressStore(dir);assertEquals(state,reloaded.entry(r,a));assertFalse(reloaded.finish(r,b,state,count::incrementAndGet));
        assertTrue(reloaded.finish(r,a,state,count::incrementAndGet));assertFalse(reloaded.finish(r,a,state,count::incrementAndGet));assertEquals(1,count.get());
        assertFalse(reloaded.accept(r,a,EventType.ON_DAMAGE,8,"new-attack",count::incrementAndGet));
        assertTrue(reloaded.accept(r,a,EventType.ON_EAT_COMPLETE,9,"new-eat",count::incrementAndGet));assertEquals(14,reloaded.entry(r,a).pending().due());
    }
    @Test void delayedFailureRollsBackButUncertainEffectMustNotReplay()throws Exception{
        var a=UUID.randomUUID();var r=delayed(1);var store=new ExternalRuleProgressStore(dir);
        store.accept(r,a,EventType.ON_EAT_COMPLETE,1,"eat",()->{});store.accept(r,a,EventType.ON_DAMAGE,2,"attack",()->{});var saved=store.entry(r,a);
        assertThrows(IllegalStateException.class,()->store.finish(r,a,saved,()->{throw new IllegalStateException("rejected");}));assertEquals(saved,new ExternalRuleProgressStore(dir).entry(r,a));
        var failure=new IllegalStateException("uncertain");failure.addSuppressed(new IllegalStateException("rollback failed"));
        assertThrows(IllegalStateException.class,()->store.finish(r,a,saved,()->{throw failure;}));
        var reloaded=new ExternalRuleProgressStore(dir);assertEquals("EXECUTING",reloaded.entry(r,a).status());
        assertFalse(reloaded.finish(r,a,saved,()->fail("must not replay")));
        assertThrows(IllegalStateException.class,()->reloaded.accept(r,a,EventType.ON_EAT_COMPLETE,9,"retry",()->fail("must not replay")));
    }
    @Test void togglesResetOfflinePlayersAndOnlyTheChangedRule()throws Exception{
        var a=UUID.randomUUID();var r=delayed(0);var id=r.id();var catalog=new ExternalRuleStore(dir);catalog.save(r);r=catalog.catalog().rules().getFirst();
        var other=new ExternalRule(UUID.randomUUID(),"另一规则",true,r.event(),r.ticks(),r.dimension(),r.scope(),r.program(),r.mounts(),r.combination(),0);catalog.save(other);
        var same=catalog.catalog().rules().stream().filter(x->x.id().equals(id)).findFirst().orElseThrow();
        // Use actual persisted generations, not assumptions about a global revision.
        r=catalog.catalog().rules().stream().filter(x->x.id().equals(same.id())).findFirst().orElseThrow();other=catalog.catalog().rules().stream().filter(x->!x.id().equals(same.id())).findFirst().orElseThrow();
        var store=new ExternalRuleProgressStore(dir);store.accept(r,a,EventType.ON_EAT_COMPLETE,1,"eat",()->{});store.accept(r,a,EventType.ON_DAMAGE,2,"attack",()->{});
        store.accept(other,a,EventType.ON_EAT_COMPLETE,1,"other-eat",()->{});var waiting=store.entry(r,a);
        catalog.save(r.enabled(false));var disabled=catalog.catalog().rules().stream().filter(x->x.id().equals(same.id())).findFirst().orElseThrow();
        assertFalse(store.accept(disabled,a,EventType.ON_DAMAGE,3,"disabled",()->fail("disabled")));
        catalog=new ExternalRuleStore(dir);catalog.save(disabled.enabled(true));var enabled=catalog.catalog().rules().stream().filter(x->x.id().equals(same.id())).findFirst().orElseThrow();
        var fresh=new ExternalRuleProgressStore(dir);assertNull(fresh.entry(enabled,a));assertFalse(fresh.finish(enabled,a,waiting,()->fail("old wait")));
        assertFalse(fresh.accept(enabled,a,EventType.ON_DAMAGE,4,"new-attack",()->fail("not complete")));
        assertTrue(fresh.accept(other,a,EventType.ON_DAMAGE,4,"other-attack",()->{}));assertNotNull(fresh.entry(other,a).pending());
    }
    @Test void cancellingWaitStartsFreshWithoutErasingOtherProgress()throws Exception{
        var a=UUID.randomUUID();var r=delayed(1);var store=new ExternalRuleProgressStore(dir);
        store.accept(r,a,EventType.ON_EAT_COMPLETE,1,"eat",()->{});store.accept(r,a,EventType.ON_DAMAGE,2,"attack",()->{});store.cancel(r,a,store.entry(r,a));
        assertNull(new ExternalRuleProgressStore(dir).entry(r,a).pending());assertFalse(store.accept(r,a,EventType.ON_DAMAGE,3,"new",()->{}));
    }
    @Test void oldProgressReadDoesNotWriteAndFirstWaitUpgradeBacksUpExactSource()throws Exception{
        var a=UUID.randomUUID();var r=delayed(1);var old=new ExternalRuleProgressStore.Catalog(1,a,List.of(new ExternalRuleProgressStore.Entry(r.id(),1,new CanvasEventCombination.State(1,0,1L,1,"eat"),"READY")));
        var root=dir.resolve("rule-progress");Files.createDirectories(root);var file=root.resolve(a+".json");var json=com.reality.common.creator.schema.CreatorJson.JSON.toJson(old);Files.writeString(file,json);
        var store=new ExternalRuleProgressStore(dir);assertEquals(1,store.read(a).format());assertEquals(json,Files.readString(file));try(var files=Files.list(root)){assertEquals(1,files.count());}
        store.accept(r,a,EventType.ON_DAMAGE,2,"attack",()->fail("not yet due"));assertEquals(2,store.read(a).format());
        try(var files=Files.list(root)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(json,Files.readString(backups.getFirst()));}
    }
}
