package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalSinglePeriodicWindowTest {
    @TempDir Path directory;
    static JsonObject document(){
        var doc=ExternalRuleCompilerTest.document();var t=node(board(doc),"trigger");
        t.addProperty("event","tick");t.add("mounts",ExternalIndependentTimeWindowTest.independent());return doc;
    }
    private static ExternalRule rule(JsonObject doc){return ExternalRuleCompiler.compile(doc,"daily").rule();}
    private static JsonObject trigger(JsonObject doc){return node(board(doc),"trigger");}
    private static JsonObject timer(String mode,String unit,int ticks){return JsonParser.parseString("{\"enabled\":true,\"mode\":\""+mode+"\",\"unit\":\""+unit+"\",\"ticks\":"+ticks+",\"exit\":\"cancel\"}").getAsJsonObject();}
    private static JsonObject worldDocument(){
        var doc=document();board(doc).addProperty("scope","world");
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").get(0).getAsJsonObject().addProperty("domain","world");
        node(board(doc),"check").getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("source","world");
        node(board(doc),"out").addProperty("target","world");return doc;
    }
    private static JsonObject range(){return JsonParser.parseString("{\"enabled\":true,\"mode\":\"inside\",\"region\":{\"subject\":\"actor\",\"shape\":\"dimension\",\"origin\":\"fixed\",\"dimension\":\"minecraft:overworld\"}}").getAsJsonObject();}

    @Test void compilesAllAndWorldScopesWithoutCreatingACombinationOrChangingDraft(){
        for(var doc:List.of(document(),worldDocument())){
            var original=doc.deepCopy();var rule=rule(doc);assertTrue(rule.singlePeriodicWindow());assertEquals("tick",rule.event());
            assertNull(rule.combination());assertEquals(20,rule.ticks());assertEquals(List.of("tick"),rule.listenedEvents());
            var event=rule.program().events().getFirst();assertNull(event.schedule());assertNull(event.combination());assertNull(event.timeWindow());assertNull(event.delay());
            assertEquals(original,doc);assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),ExternalRule.class));
        }
        var defaultScope=document();board(defaultScope).remove("scope");assertEquals("all",rule(defaultScope).scope());
        node(board(defaultScope),"root").addProperty("kind","player");assertTrue(rule(defaultScope).singlePeriodicWindow());
    }

    @Test void dueUsesAbsoluteGameTimeAndExactEnabledTimerUnits(){
        var doc=document();trigger(doc).addProperty("ticks",7);var fallback=rule(doc);
        assertFalse(fallback.singlePeriodicWindowDue(0));assertFalse(fallback.singlePeriodicWindowDue(-1));
        assertTrue(fallback.singlePeriodicWindowDue(7));assertFalse(fallback.singlePeriodicWindowDue(20));
        assertFalse(fallback.enabled(false).singlePeriodicWindowDue(7));
        for(String unit:List.of("tick","second","day")){
            trigger(doc).getAsJsonObject("mounts").add("timer",timer("interval",unit,3));var r=rule(doc);long due=r.mounts().timer().duration();
            assertTrue(r.singlePeriodicWindowDue(due));assertFalse(r.singlePeriodicWindowDue(due-1));
            assertEquals(r,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(r),ExternalRule.class));
        }
        var disabled=timer("delay","day",3);disabled.addProperty("enabled",false);trigger(doc).getAsJsonObject("mounts").add("timer",disabled);
        assertTrue(rule(doc).singlePeriodicWindowDue(7));assertFalse(rule(doc).mounts().delayed());
    }

    @Test void rangeRequiresAnExplicitPlayerAndKeepsTheDraftUntouched(){
        var doc=document();trigger(doc).getAsJsonObject("mounts").add("range",range());var original=doc.deepCopy();
        assertNotNull(rule(doc).mounts().range());assertEquals(original,doc);
        var world=worldDocument();trigger(world).getAsJsonObject("mounts").add("range",range());
        assertThrows(IllegalArgumentException.class,()->rule(world));
        trigger(doc).getAsJsonObject("mounts").getAsJsonObject("range").addProperty("mode","enter");
        assertThrows(IllegalArgumentException.class,()->rule(doc));
    }

    @Test void delayIsExplicitButLegacyWindowIsRejectedDuringCompilationAndPersistedDecode(){
        var doc=document();var accepted=rule(doc);
        trigger(doc).getAsJsonObject("mounts").add("timer",timer("delay","tick",3));assertTrue(rule(doc).singlePeriodicWindowDelayed());
        var persisted=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(accepted).getAsJsonObject();persisted.add("mounts",trigger(doc).get("mounts"));
        assertTrue(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(persisted,ExternalRule.class).singlePeriodicWindowDelayed());
        trigger(doc).add("mounts",ExternalTimeWindowTest.window());assertThrows(IllegalArgumentException.class,()->rule(doc));
        persisted.add("mounts",trigger(doc).get("mounts"));assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(persisted,ExternalRule.class));
    }

    @Test void physicalClocksUseTheirOwnProgramsAndJavaScriptRemainsRejected(){
        var itemDoc=ExternalDirectTriggerTest.document();trigger(itemDoc).addProperty("event","tick");trigger(itemDoc).add("mounts",ExternalIndependentTimeWindowTest.independent());
        assertTrue(item(itemDoc).events().getFirst().singlePeriodicWindow());
        var block=ExternalBlockEventTest.document();var bt=ExternalBlockEventTest.node(block,"change");bt.addProperty("event","tick");bt.remove("watches");bt.add("mounts",ExternalIndependentTimeWindowTest.independent());
        assertTrue(ExternalBlockEventTest.block(block).events().getFirst().program().singlePeriodicWindow());
        var ground=ExternalGroundCompilerTest.document();var gt=node(ExternalGroundCompilerTest.ground(ground),"trigger");gt.addProperty("event","tick");gt.add("mounts",ExternalIndependentTimeWindowTest.independent());
        assertTrue(item(ground).events().stream().anyMatch(CanvasEventProgram::singlePeriodicWindow));
        var js=ExternalJavaScriptCompilerTest.document();trigger(js).addProperty("event","tick");trigger(js).add("mounts",ExternalIndependentTimeWindowTest.independent());
        assertThrows(IllegalArgumentException.class,()->ExternalJavaScriptCompilerTest.rule(js));
    }

    @Test void disabledWindowAndExistingActionIntervalsKeepVersionElevenBehavior(){
        var doc=document();trigger(doc).getAsJsonObject("mounts").getAsJsonObject("window").addProperty("enabled",false);
        var disabled=rule(doc);assertFalse(disabled.singlePeriodicWindow());assertNotNull(new ExternalRuleStore.Catalog(11,0,List.of(disabled)));
        trigger(doc).getAsJsonObject("mounts").getAsJsonObject("window").addProperty("enabled",true);
        trigger(doc).addProperty("event","eat");board(doc).addProperty("scope","event");trigger(doc).getAsJsonObject("mounts").add("timer",timer("interval","tick",7));
        var action=rule(doc);assertFalse(action.singlePeriodicWindow());assertNotNull(new ExternalRuleStore.Catalog(11,0,List.of(action)));
        assertFalse(action.mounts().step(true,null,6,1000,null).fire());assertTrue(action.mounts().step(true,null,7,1000,null).fire());
    }

    @Test void v11ReadsArePureAndOnlyFirstUpgradeKeepsAnExactBackup()throws Exception{
        var old=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule().generation(7);
        var view=ExternalPlayerViewCompiler.compile(ExternalPlayerViewCompilerTest.document(),"sight").view();
        String source=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ExternalRuleStore.Catalog(11,7,List.of(old),List.of(view)));
        var file=directory.resolve("external-rules.json");Files.writeString(file,source);var store=new ExternalRuleStore(directory);
        assertEquals(11,store.catalog().format());assertEquals(source,Files.readString(file));
        try(var files=Files.list(directory)){assertEquals(1,files.count());}
        var next=rule(document());store.save(next);var loaded=new ExternalRuleStore(directory).catalog();
        assertEquals(ExternalRuleStore.FORMAT,loaded.format());assertEquals(8,loaded.revision());assertEquals(List.of(next.generation(8)),loaded.rules());assertEquals(List.of(view),loaded.views());
        store.save(next.enabled(false));assertEquals(9,store.catalog().revision());
        try(var files=Files.list(directory)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(source,Files.readString(backups.getFirst()));}
    }

    @Test void oldAndFutureFormatsCannotSmuggleTheNewClockAndOriginalFileIsRetained()throws Exception{
        var next=rule(document());assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(11,0,List.of(next)));
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(11,0,List.of(next.enabled(false))));
        var valid=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(new ExternalRuleStore.Catalog(12,1,List.of(next))).getAsJsonObject();
        for(int version:List.of(11,ExternalRuleStore.FORMAT+1)){
            valid.addProperty("format",version);String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(valid);var file=directory.resolve("external-rules.json");Files.writeString(file,original);
            assertThrows(IOException.class,()->new ExternalRuleStore(directory));assertEquals(original,Files.readString(file));
        }
        try(var files=Files.list(directory)){assertEquals(1,files.count());}
    }
}
