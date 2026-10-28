package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleDelayRuntime;
import com.reality.common.creator.rule.ExternalRuleDelayStore;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasTriggerMounts;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalSinglePeriodicDelayTest {
    @TempDir Path directory;

    private static JsonObject document(){
        var doc=ExternalSinglePeriodicWindowTest.document();var t=node(board(doc),"trigger");t.addProperty("ticks",7);
        t.add("mounts",JsonParser.parseString("""
                {"window":{"enabled":true,"startTick":100,"endTick":200},
                 "timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":5,"exit":"cancel"}}
                """));return doc;
    }
    private static ExternalRule rule(){return ExternalRuleCompiler.compile(document(),"daily").rule().generation(4);}
    private static ExternalRule withRange(String exit){
        var doc=document();var m=node(board(doc),"trigger").getAsJsonObject("mounts");m.getAsJsonObject("timer").addProperty("exit",exit);
        m.add("range",JsonParser.parseString("""
                {"enabled":true,"mode":"inside","region":{"subject":"actor","shape":"dimension","origin":"fixed","dimension":"minecraft:overworld"}}
                """));return ExternalRuleCompiler.compile(doc,"daily").rule().generation(4);
    }

    @Test void publishesADirectRuleWithSeparateClocksAndNoSyntheticCombination(){
        var doc=document();var original=doc.deepCopy();var r=ExternalRuleCompiler.compile(doc,"daily").rule();
        assertEquals(original,doc);assertNull(r.combination());assertTrue(r.singlePeriodicWindowDelayed());
        assertEquals(7,r.ticks());assertEquals(5,r.mounts().timer().duration());
        assertTrue(r.singlePeriodicWindowDue(7));assertFalse(r.singlePeriodicWindowDue(5));assertFalse(r.singlePeriodicWindowDue(0));
        var p=r.program().events().getFirst();assertNull(p.delay());assertNull(p.timeWindow());assertNull(p.schedule());
        assertEquals(r,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(r),ExternalRule.class));
    }

    @Test void idleClosedAndOffPeriodInputsAvoidSnapshotsAndAllDiskWrites()throws Exception{
        var r=rule();var store=new ExternalRuleDelayStore(directory);var rt=new ExternalRuleDelayRuntime(store);var player=UUID.randomUUID();
        assertFalse(rt.needsSample(r,0));assertFalse(rt.needsSample(r,5));assertTrue(rt.needsSample(r,7));
        for(long now:new long[]{0,1,5,8,11})assertFalse(rt.accept(r,player,true,now,150,()->fail("off-period values"),()->fail("off-period position")));
        assertFalse(rt.accept(r,player,true,14,201,()->fail("closed window values"),()->fail("closed window position")));
        assertFalse(rt.accept(r,player,false,21,150,()->fail("no actual input"),()->null));
        assertTrue(store.catalog().entries().isEmpty());try(var files=Files.list(directory)){assertEquals(0,files.count());}
    }

    @Test void persistedWaitMaturesBetweenPulsesAfterWindowClosesAndDoesNotRestart()throws Exception{
        var r=rule();var a=UUID.randomUUID();var store=new ExternalRuleDelayStore(directory);var rt=new ExternalRuleDelayRuntime(store);
        assertFalse(rt.accept(r,a,true,7,150,()->true,()->null));assertEquals(12,store.find(r.id(),4,a).orElseThrow().due());
        var file=directory.resolve("creator-rule-delays.json");var original=Files.readString(file);var modified=Files.getLastModifiedTime(file);
        var restoredStore=new ExternalRuleDelayStore(directory);rt=new ExternalRuleDelayRuntime(restoredStore);
        assertTrue(rt.needsSample(r,8));assertFalse(rt.accept(r,a,true,8,201,()->fail("waiting prefix"),()->null));
        assertEquals(original,Files.readString(file));assertEquals(modified,Files.getLastModifiedTime(file));
        assertTrue(rt.accept(r,a,false,12,201,()->fail("waiting prefix"),()->null));
        var outputs=new AtomicInteger();assertTrue(rt.finish(r,List.of(a),12,outputs::incrementAndGet));assertEquals(1,outputs.get());
        assertFalse(restoredStore.hasPending(r.id(),4));assertFalse(rt.needsSample(r,13));assertTrue(rt.needsSample(r,14));
        assertFalse(rt.accept(r,a,true,12,150,()->fail("not a new pulse"),()->null));
        assertFalse(rt.accept(r,a,true,14,150,()->true,()->null));assertEquals(19,restoredStore.find(r.id(),4,a).orElseThrow().due());
    }

    @Test void longWaitIgnoresNewPulsesAndSameTickCompletionCannotRearm()throws Exception{
        var doc=document();node(board(doc),"trigger").getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",14);
        var r=ExternalRuleCompiler.compile(doc,"daily").rule();var a=UUID.randomUUID();var store=new ExternalRuleDelayStore(directory);var rt=new ExternalRuleDelayRuntime(store);
        rt.accept(r,a,true,7,150,()->true,()->null);assertFalse(rt.accept(r,a,true,14,150,()->fail("waiting input"),()->null));
        assertEquals(21,store.find(r.id(),0,a).orElseThrow().due());assertTrue(rt.accept(r,a,true,21,150,()->fail("maturity"),()->null));
        assertTrue(rt.finish(r,List.of(a),21,()->{}));assertFalse(rt.accept(r,a,true,21,150,()->true,()->null));
        assertFalse(store.hasPending(r.id(),0));rt.accept(r,a,true,28,150,()->true,()->null);assertEquals(42,store.find(r.id(),0,a).orElseThrow().due());
    }

    @Test void cancellationIsObservedOutsideBothCadenceAndWindow()throws Exception{
        var r=withRange("cancel");var a=UUID.randomUUID();var store=new ExternalRuleDelayStore(directory);var rt=new ExternalRuleDelayRuntime(store);
        rt.accept(r,a,true,7,150,()->true,()->true);
        assertFalse(rt.accept(r,a,false,8,1000,()->fail("accepted"),()->false));
        assertFalse(store.hasPending(r.id(),4));assertFalse(rt.needsSample(r,12));
        assertFalse(rt.accept(r,a,true,12,150,()->fail("do not catch up"),()->true));
        assertFalse(rt.accept(r,a,true,14,150,()->true,()->true));assertEquals(19,store.find(r.id(),4,a).orElseThrow().due());
    }

    @Test void continueAndUnknownPositionKeepTheirOriginalRangeContract()throws Exception{
        var r=withRange("continue");var a=UUID.randomUUID();var store=new ExternalRuleDelayStore(directory);var rt=new ExternalRuleDelayRuntime(store);
        rt.accept(r,a,true,7,150,()->true,()->true);
        assertFalse(rt.accept(r,a,false,12,1000,()->fail("accepted"),()->null));
        assertEquals(12,store.find(r.id(),4,a).orElseThrow().due());
        assertTrue(rt.accept(r,a,false,13,1000,()->fail("accepted"),()->false));assertTrue(rt.finish(r,List.of(a),13,()->{}));
    }

    @Test void aAndBWaitSeparatelyButMatureAsOneExistingScheduledBatch()throws Exception{
        var r=rule();var a=UUID.randomUUID();var b=UUID.randomUUID();var store=new ExternalRuleDelayStore(directory);var rt=new ExternalRuleDelayRuntime(store);
        rt.accept(r,a,true,7,150,()->true,()->null);rt.accept(r,b,true,7,150,()->false,()->null);
        assertFalse(store.find(r.id(),4,b).isPresent());rt.accept(r,b,true,14,150,()->true,()->null);
        assertTrue(rt.accept(r,a,false,14,1000,()->fail("A accepted"),()->null));assertTrue(rt.finish(r,List.of(a),14,()->{}));
        assertFalse(rt.accept(r,a,true,14,150,()->true,()->null));assertTrue(store.find(r.id(),4,b).isPresent());
        rt.accept(r,a,true,21,150,()->true,()->null); // A and overdue B are independent waits.
        var calls=new AtomicInteger();for(var player:List.of(a,b))assertTrue(rt.accept(r,player,false,26,1000,()->false,()->null));
        assertTrue(rt.finish(r,List.of(a,b),26,calls::incrementAndGet));assertEquals(1,calls.get());assertFalse(store.hasPending(r.id(),4));
    }

    @Test void worldScopeUsesNullIdentityAndGenerationChangeCannotBorrowOldWait()throws Exception{
        var r=rule();var world=new ExternalRule(r.id(),r.name(),true,"tick",7,"*","world",r.program(),r.mounts(),null,4);
        var store=new ExternalRuleDelayStore(directory);var rt=new ExternalRuleDelayRuntime(store);
        assertThrows(IllegalArgumentException.class,()->rt.accept(world,UUID.randomUUID(),true,7,150,()->true,()->null));
        rt.accept(world,null,true,7,150,()->true,()->null);assertTrue(rt.needsSample(world,12));assertFalse(rt.needsSample(world.generation(5),12));
        assertTrue(rt.accept(world,null,false,12,1000,()->fail("accepted"),()->null));assertTrue(rt.finish(world,Collections.singletonList(null),12,()->{}));
        assertFalse(rt.needsSample(world.enabled(false),14));assertFalse(store.hasPending(world.id(),4));
    }

    @Test void legacyNoWindowDelayKeepsItsOriginalEverySampleInput()throws Exception{
        var r=rule();var legacy=new ExternalRule(r.id(),r.name(),true,"tick",7,"*","all",r.program(),new CanvasTriggerMounts(null,r.mounts().timer()),null,4);
        var store=new ExternalRuleDelayStore(directory);var rt=new ExternalRuleDelayRuntime(store);var a=UUID.randomUUID();
        assertFalse(legacy.singlePeriodicWindow());assertTrue(rt.needsSample(legacy,1));
        rt.accept(legacy,a,true,1,1000,()->true,()->null);assertEquals(6,store.find(legacy.id(),4,a).orElseThrow().due());
    }

    @Test void v12RejectsNewDelayAndFirstSaveBacksUpWithoutTouchingOldWaitFile()throws Exception{
        var r=rule();assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(12,4,List.of(r)));
        var previous=ExternalRuleCompiler.compile(ExternalSinglePeriodicWindowTest.document(),"daily").rule().generation(4);
        String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ExternalRuleStore.Catalog(12,4,List.of(previous)));var file=directory.resolve("external-rules.json");Files.writeString(file,original);
        var waits=new ExternalRuleDelayStore(directory);waits.schedule(previous.id(),4,UUID.randomUUID(),7,12);String oldWait=Files.readString(directory.resolve("creator-rule-delays.json"));
        var store=new ExternalRuleStore(directory);assertEquals(12,store.catalog().format());assertEquals(original,Files.readString(file));
        store.save(r);assertEquals(ExternalRuleStore.FORMAT,store.catalog().format());assertEquals(5,store.catalog().rules().getFirst().generation());
        assertEquals(oldWait,Files.readString(directory.resolve("creator-rule-delays.json"))); // load/save does not execute a wait
        store.save(r.enabled(false));try(var files=Files.list(directory)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
        var invalid=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(new ExternalRuleStore.Catalog(13,4,List.of(r))).getAsJsonObject();invalid.addProperty("format",12);String bad=invalid.toString();Files.writeString(file,bad);
        assertThrows(java.io.IOException.class,()->new ExternalRuleStore(directory));assertEquals(bad,Files.readString(file));
    }
}
