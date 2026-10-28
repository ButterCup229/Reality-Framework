package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleProgressStore;
import com.reality.common.creator.rule.ExternalRuleProgressStoreTest;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasTimeWindow;

import com.google.gson.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ExternalRuleIntervalTest {
    @TempDir Path directory;

    static JsonObject document(String mode,String... events){
        var doc=ExternalRuleCompilerTest.document();var board=ExternalDirectTriggerTest.board(doc);
        board.addProperty("scope","event");var trigger=ExternalDirectTriggerTest.node(board,"trigger");
        trigger.addProperty("event",events[0]);trigger.addProperty("eventMode",mode);trigger.addProperty("ticks",20);
        var list=new JsonArray();for(var event:events)list.add(event);trigger.add("events",list);return doc;
    }
    static JsonObject trigger(JsonObject document){return ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(document),"trigger");}
    static ExternalRule compile(JsonObject document){return ExternalRuleCompiler.compile(document,"daily").rule();}
    static ExternalRule rule(String mode,String... events){return compile(document(mode,events)).generation(1);}

    @Test void everyModeAcceptsTickInEitherPositionWithoutChangingDraft(){
        for(String mode:List.of("any","all","ordered"))for(var events:List.of(new String[]{"eat","tick"},new String[]{"tick","eat"})){
            var doc=document(mode,events);var original=doc.deepCopy();var rule=compile(doc);
            assertEquals(List.of(events),rule.listenedEvents());assertEquals(mode,rule.combination().mode());
            assertEquals(20,rule.ticks());assertEquals(original,doc);assertNull(rule.program().events().getFirst().combination());
            assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),ExternalRule.class));
        }
        var doc=document("all","tick","eat");ExternalDirectTriggerTest.board(doc).remove("scope");
        assertEquals("event",compile(doc).scope());
    }

    @Test void pulseUsesOneSharedClockWithoutCatchUpOrConfigurationOrder(){
        var rule=rule("ordered","tick","day","tick");
        assertEquals(List.of(),rule.scheduledInputs(-1,true));assertEquals(List.of(),rule.scheduledInputs(0,false));
        assertEquals(List.of(),rule.scheduledInputs(19,false));assertEquals(List.of("tick"),rule.scheduledInputs(20,false));
        assertEquals(List.of(),rule.scheduledInputs(61,false)); // skipped periods are not replayed
        assertEquals(List.of("day"),rule.scheduledInputs(63,true));
        assertEquals(List.of("day","tick"),rule.scheduledInputs(80,true)); // not [tick, day, tick]
        assertEquals(List.of(),rule.enabled(false).scheduledInputs(80,true));
        assertEquals(List.of(),rule("all","eat","attack").scheduledInputs(80,true));
        assertEquals(List.of(),ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule().scheduledInputs(80,true));
    }

    @Test void tickIntervalIsPositiveExactIntAndCompletionDeadlineIsIndependent(){
        for(double ticks:new double[]{0,-1,1.5,4294967297d}){
            var doc=document("all","eat","tick");trigger(doc).addProperty("ticks",ticks);
            assertThrows(IllegalArgumentException.class,()->compile(doc));
        }
        var doc=document("all","eat","tick");trigger(doc).remove("ticks");assertEquals(20,compile(doc).ticks());
        trigger(doc).addProperty("ticks",1);trigger(doc).addProperty("eventWindow",200);
        var rule=compile(doc);assertEquals(1,rule.ticks());assertEquals(200,rule.combination().windowTicks());
        trigger(doc).addProperty("ticks",Integer.MAX_VALUE);assertEquals(Integer.MAX_VALUE,compile(doc).ticks());
    }

    @Test void globalClockCannotBorrowWorldScopeOrUnsupportedEventAlias(){
        for(String scope:List.of("world","all")){
            var doc=document("all","tick","eat");ExternalDirectTriggerTest.board(doc).addProperty("scope",scope);
            assertThrows(IllegalArgumentException.class,()->compile(doc));
        }
        for(String event:List.of("sustain","enter_range","leave_range")){
            var doc=document("all","eat",event);assertThrows(IllegalArgumentException.class,()->compile(doc),event);
        }
        var changed=compile(document("all","eat","change"));assertNotNull(changed.flow());assertNotNull(changed.eventPrograms().getFirst().changeWatch());
        for(String mode:List.of("any","all"))assertThrows(IllegalArgumentException.class,()->compile(document(mode,"tick","tick")));
    }

    @Test void clockAndTimeWindowNeverBecomeDifferentRulesByReorderingEvents(){
        String window="""
            {"timer":{"enabled":true,"mode":"window","unit":"tick","ticks":20,"exit":"continue","windowStart":0,"windowEnd":1000}}
            """;
        for(var events:List.of(new String[]{"eat","tick"},new String[]{"tick","eat"})){
            var doc=document("all",events);trigger(doc).add("mounts",JsonParser.parseString(window));
            assertEquals(new CanvasTimeWindow(0,1000),compile(doc).mounts().timeWindow());
            // Disabled draft settings are retained, but never executed.
            trigger(doc).getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("enabled",false);
            assertNull(compile(doc).mounts().timeWindow());
            trigger(doc).add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"interval\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}"));
            assertThrows(IllegalArgumentException.class,()->compile(doc));
        }
        // Persisted envelopes follow the same guard, not just editor compilation.
        var saved=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(rule("all","eat","tick")).getAsJsonObject();
        saved.add("mounts",JsonParser.parseString(window));
        assertEquals(new CanvasTimeWindow(0,1000),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(saved,ExternalRule.class).mounts().timeWindow());
    }

    @Test void delayedCompletionAndInsideRangeStillBelongToRuleEnvelope(){
        for(var events:List.of(new String[]{"eat","tick"},new String[]{"tick","eat"})){
            var doc=document("all",events);trigger(doc).add("mounts",JsonParser.parseString("""
                {"range":{"enabled":true,"mode":"inside","region":{"subject":"target","shape":"dimension","origin":"fixed","dimension":"minecraft:overworld"}},
                 "timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":7,"exit":"continue"}}
                """));
            var rule=compile(doc);assertEquals(20,rule.ticks());assertEquals(7,rule.mounts().timer().duration());
            assertEquals("actor",rule.mounts().range().region().subject());assertNull(rule.program().events().getFirst().delay());
            assertEquals(List.of("tick"),rule.scheduledInputs(20,false));
        }
    }

    @Test void periodicRulesAcceptPublishedCodeButDoNotGrantForeignObjectEvents(){
        var script=ExternalJavaScriptCompilerTest.document();var trigger=trigger(script);
        trigger.add("events",JsonParser.parseString("[\"eat\",\"tick\"]"));trigger.addProperty("eventMode","any");
        var compiled=compile(script);assertTrue(compiled.eventPrograms().stream().flatMap(p->p.nodes().stream()).anyMatch(n->n.script()!=null));assertTrue(compiled.eventPrograms().getFirst().combination().events().contains(com.reality.core.event.EventType.INTERVAL));
        for(String kind:List.of("block","entity")){
            var doc=document("all","eat","tick");var root=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"root");
            root.addProperty("kind",kind);root.getAsJsonObject("props").addProperty("appearance",kind.equals("entity")?"minecraft:pig":"minecraft:stone");
            assertThrows(RuntimeException.class,()->ExternalContentCompiler.compile(doc,"daily"),kind);
        }
    }

    @Test void playersAccumulateIndependentlyBeforeOrAfterPulseAndResumeAfterRestart()throws Exception{
        var rule=rule("all","eat","tick");var a=UUID.randomUUID();var b=UUID.randomUUID();
        var store=new ExternalRuleProgressStore(directory);var aCount=new AtomicInteger();var bCount=new AtomicInteger();
        assertFalse(store.accept(rule,a,EventType.ON_EAT_COMPLETE,1,"a:eat",aCount::incrementAndGet));
        assertTrue(store.accept(rule,a,EventType.INTERVAL,20,"tick:20",aCount::incrementAndGet));
        assertFalse(store.accept(rule,b,EventType.INTERVAL,20,"tick:20",bCount::incrementAndGet));
        assertFalse(store.accept(rule,a,EventType.INTERVAL,20,"tick:20",aCount::incrementAndGet));
        assertEquals(1,aCount.get());assertEquals(0,bCount.get());
        store=new ExternalRuleProgressStore(directory);
        assertTrue(store.accept(rule,b,EventType.ON_EAT_COMPLETE,21,"b:eat",bCount::incrementAndGet));
        assertFalse(store.accept(rule,a,EventType.ON_EAT_COMPLETE,21,"a:eat2",aCount::incrementAndGet));
        assertTrue(store.accept(rule,a,EventType.INTERVAL,40,"tick:40",aCount::incrementAndGet));
        assertEquals(2,aCount.get());assertEquals(1,bCount.get());
    }

    @Test void repeatedClockWhileAwaitingActionDoesNotRewriteAndDelayRejectsNextRound()throws Exception{
        var doc=document("all","eat","tick");trigger(doc).add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":7,\"exit\":\"continue\"}}"));
        var rule=compile(doc).generation(1);var player=UUID.randomUUID();var store=new ExternalRuleProgressStore(directory);
        var count=new AtomicInteger();assertFalse(store.accept(rule,player,EventType.INTERVAL,20,"tick:20",5,count::incrementAndGet));
        var path=directory.resolve("rule-progress").resolve(player+".json");String initial=Files.readString(path);var modified=Files.getLastModifiedTime(path);
        for(int tick=40;tick<=4000;tick+=20)assertFalse(store.accept(rule,player,EventType.INTERVAL,tick,"tick:"+tick,5,count::incrementAndGet));
        assertEquals(initial,Files.readString(path));assertEquals(modified,Files.getLastModifiedTime(path));
        assertTrue(store.accept(rule,player,EventType.ON_EAT_COMPLETE,4001,"eat",5,count::incrementAndGet));
        var pending=store.entry(rule,player);assertEquals("WAITING",pending.status());assertEquals(4008,pending.pending().due());
        assertFalse(store.accept(rule,player,EventType.INTERVAL,4020,"tick:4020",5,count::incrementAndGet));
        var reloaded=new ExternalRuleProgressStore(directory);assertEquals(pending,reloaded.entry(rule,player));
        assertTrue(reloaded.finish(rule,player,pending,count::incrementAndGet));assertEquals(1,count.get());
        assertFalse(reloaded.accept(rule,player,EventType.ON_EAT_COMPLETE,4021,"eat:new",5,count::incrementAndGet));
    }

    @Test void repeatedOrderedClockRequiresDistinctPulsesAndSimultaneousDayComesFirst()throws Exception{
        var rule=rule("ordered","tick","tick");var player=UUID.randomUUID();var count=new AtomicInteger();
        var store=new ExternalRuleProgressStore(directory);
        assertFalse(store.accept(rule,player,EventType.INTERVAL,20,"tick:20",count::incrementAndGet));
        assertFalse(store.accept(rule,player,EventType.INTERVAL,20,"tick:20",count::incrementAndGet));
        assertTrue(store.accept(rule,player,EventType.INTERVAL,40,"tick:40",count::incrementAndGet));assertEquals(1,count.get());
        var ordered=rule("ordered","tick","day","tick");var state=CanvasEventCombination.State.empty();
        for(String event:ordered.scheduledInputs(24000,true)){
            var step=ordered.combination().step(ExternalRule.eventType(event),24000,event+":24000",state);
            assertFalse(step.fire());state=step.next();
        }
        assertEquals(1,state.cursor()); // the simultaneous tick starts a round; it cannot also finish it
    }

    @Test void statelessTicksAvoidProgressWritesButRealActionsRemainDurable()throws Exception{
        var rule=rule("any","eat","tick");var player=UUID.randomUUID();var store=new ExternalRuleProgressStore(directory);
        var count=new AtomicInteger();
        for(int now=20;now<=2000;now+=20)assertTrue(store.accept(rule,player,EventType.INTERVAL,now,"tick:"+now,count::incrementAndGet));
        assertEquals(100,count.get());assertFalse(Files.exists(directory.resolve("rule-progress")));
        assertTrue(store.accept(rule,player,EventType.ON_EAT_COMPLETE,2000,"eat",count::incrementAndGet));
        var path=directory.resolve("rule-progress").resolve(player+".json");var before=Files.readString(path);var modified=Files.getLastModifiedTime(path);
        assertFalse(store.accept(rule,player,EventType.INTERVAL,2000,"tick:2000",count::incrementAndGet));
        assertTrue(store.accept(rule,player,EventType.INTERVAL,2020,"tick:2020",count::incrementAndGet));
        assertEquals(before,Files.readString(path));assertEquals(modified,Files.getLastModifiedTime(path));assertEquals(102,count.get());
        store.retainRules(Map.of(rule.id(),rule));
        assertFalse(store.accept(rule,player,EventType.INTERVAL,2020,"different-token-same-clock",count::incrementAndGet));
        assertTrue(store.accept(rule,UUID.randomUUID(),EventType.INTERVAL,2020,"tick:2020",count::incrementAndGet));
    }

    @Test void singleEventModesAlsoHaveNoAccumulationButDelayedPulseKeepsItsWait()throws Exception{
        for(String mode:List.of("all","ordered")){
            var store=new ExternalRuleProgressStore(directory.resolve(mode));var rule=rule(mode,"tick");
            assertTrue(store.accept(rule,UUID.randomUUID(),EventType.INTERVAL,20,"tick:20",()->{}));
            assertFalse(Files.exists(directory.resolve(mode).resolve("rule-progress")));
        }
        var doc=document("any","eat","tick");trigger(doc).add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":7,\"exit\":\"continue\"}}"));
        var delayed=compile(doc).generation(1);var store=new ExternalRuleProgressStore(directory);var player=UUID.randomUUID();
        assertTrue(store.accept(delayed,player,EventType.INTERVAL,20,"tick:20",()->fail("delay must not execute immediately")));
        var reloaded=new ExternalRuleProgressStore(directory);assertEquals("WAITING",reloaded.entry(delayed,player).status());assertEquals(27,reloaded.entry(delayed,player).pending().due());
        // Even a mismatching reconstructed rule cannot bypass a recorded wait of its generation.
        assertFalse(reloaded.accept(rule("any","eat","tick"),player,EventType.INTERVAL,40,"tick:40",()->fail("wait must be retained")));
    }

    @Test void nativeCallbackCannotReenterItsClockRuleWithAnotherToken()throws Exception{
        var rule=rule("any","eat","tick");var player=UUID.randomUUID();var store=new ExternalRuleProgressStore(directory);
        assertTrue(store.accept(rule,player,EventType.INTERVAL,20,"tick:20",()->{
            assertFalse(assertDoesNotThrow(()->store.accept(rule,player,EventType.ON_EAT_COMPLETE,20,"callback-eat",()->fail("same rule reentry"))));
            assertFalse(assertDoesNotThrow(()->store.accept(rule,player,EventType.INTERVAL,20,"other-token",()->fail("clock reentry"))));
        }));
        assertTrue(store.accept(rule,player,EventType.ON_EAT_COMPLETE,20,"actual-eat",()->{}));
    }

    @Test void caughtUncertainClockPersistsStopWithoutOverwritingAnotherRule()throws Exception{
        var rule=rule("any","eat","tick");var player=UUID.randomUUID();var store=new ExternalRuleProgressStore(directory);
        var base=ExternalRuleProgressStoreTest.rule(1);
        var other=new ExternalRule(UUID.randomUUID(),"other",true,base.event(),base.ticks(),base.dimension(),base.scope(),base.program(),base.mounts(),base.combination(),1);
        var failure=new IllegalStateException("native callback uncertain");failure.addSuppressed(new IllegalStateException("rollback failed"));
        assertSame(failure,assertThrows(ExternalRuleProgressStore.UncertainClockException.class,()->store.accept(rule,player,EventType.INTERVAL,20,"tick:20",()->{
            assertFalse(assertDoesNotThrow(()->store.accept(other,player,EventType.ON_EAT_COMPLETE,20,"other-eat",()->{})));
            throw failure;
        })).getCause());
        var reloaded=new ExternalRuleProgressStore(directory);assertEquals("EXECUTING",reloaded.entry(rule,player).status());
        assertEquals(1,reloaded.entry(other,player).state().mask());
        assertThrows(IllegalStateException.class,()->reloaded.accept(rule,player,EventType.INTERVAL,40,"tick:40",()->fail("uncertain must not replay")));
    }

    @Test void failedUncertainMarkerStaysBlockedAcrossLogoutAndCacheEvictionUntilNewGeneration()throws Exception{
        var rule=rule("any","eat","tick");var player=UUID.randomUUID();var store=new ExternalRuleProgressStore(directory);
        store.read(player);var root=directory.resolve("rule-progress");Files.createDirectory(root);Files.createDirectory(root.resolve(player+".json"));
        var failure=new IllegalStateException("uncertain");failure.addSuppressed(new IllegalStateException("rollback failed"));
        var error=assertThrows(ExternalRuleProgressStore.UncertainClockException.class,()->store.accept(rule,player,EventType.INTERVAL,20,"tick:20",()->{throw failure;}));
        assertTrue(error.getMessage().contains("重启前"));
        store.forgetPlayer(player);store.retainRules(Map.of(rule.id(),rule));
        for(int i=0;i<257;i++)store.read(UUID.randomUUID());
        assertThrows(IllegalStateException.class,()->store.accept(rule,UUID.randomUUID(),EventType.INTERVAL,40,"tick:40",()->fail("same rule generation stays blocked")));
        var replacement=rule.generation(2);store.retainRules(Map.of(rule.id(),replacement));
        assertTrue(store.accept(replacement,UUID.randomUUID(),EventType.INTERVAL,40,"tick:40",()->{}));
    }

    @Test void ordinaryClockRejectionConsumesNoProgressAndRetriesOnlyAtAnotherPulse()throws Exception{
        var rule=rule("any","eat","tick");var player=UUID.randomUUID();var store=new ExternalRuleProgressStore(directory);
        assertThrows(IllegalArgumentException.class,()->store.accept(rule,player,EventType.INTERVAL,20,"tick:20",()->{throw new IllegalArgumentException("rejected before commit");}));
        assertFalse(store.accept(rule,player,EventType.INTERVAL,20,"tick:20",()->fail("not same pulse")));
        assertTrue(store.accept(rule,player,EventType.INTERVAL,40,"tick:40",()->{}));
        assertFalse(Files.exists(directory.resolve("rule-progress")));
        var corrupt=UUID.randomUUID();Files.createDirectory(directory.resolve("rule-progress"));Files.writeString(directory.resolve("rule-progress").resolve(corrupt+".json"),"bad json");
        assertThrows(java.io.IOException.class,()->store.accept(rule,corrupt,EventType.INTERVAL,40,"tick:40",()->fail("corrupt prior progress must not be ignored")));
    }

    @Test void v9ReadIsPureAndClockUpgradePreservesOriginalRulesViewsAndBytes()throws Exception{
        var existing=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule().generation(8);
        var view=ExternalPlayerViewCompiler.compile(ExternalPlayerViewCompilerTest.document(),"sight").view();
        var source=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ExternalRuleStore.Catalog(9,8,List.of(existing),List.of(view)));
        var file=directory.resolve("external-rules.json");Files.writeString(file,source);var store=new ExternalRuleStore(directory);
        assertEquals(9,store.catalog().format());assertEquals(source,Files.readString(file));
        try(var files=Files.list(directory)){assertEquals(1,files.count());}
        var rule=rule("all","eat","tick");assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(9,9,List.of(rule)));
        store.save(rule);var reloaded=new ExternalRuleStore(directory).catalog();
        assertEquals(ExternalRuleStore.FORMAT,reloaded.format());assertEquals(9,reloaded.revision());
        assertEquals(rule.generation(9),reloaded.rules().getFirst());assertEquals(List.of(view),reloaded.views());
        store.save(rule.enabled(false));
        try(var files=Files.list(directory)){
            var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(source,Files.readString(backups.getFirst()));
        }
        var old=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(reloaded).getAsJsonObject();old.addProperty("format",9);String invalid=com.reality.common.creator.schema.CreatorJson.JSON.toJson(old);
        Files.writeString(file,invalid);assertThrows(java.io.IOException.class,()->new ExternalRuleStore(directory));assertEquals(invalid,Files.readString(file));
    }
}
