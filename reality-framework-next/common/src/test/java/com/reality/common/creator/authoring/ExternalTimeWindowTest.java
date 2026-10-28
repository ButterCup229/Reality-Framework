package com.reality.common.creator.authoring;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasTimeWindow;
import com.reality.core.creator.trigger.CanvasTriggerMounts;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalTimeWindowTest {
    public static JsonObject window(){return JsonParser.parseString("""
        {"timer":{"enabled":true,"mode":"window","unit":"tick","ticks":20,"exit":"cancel","windowStart":22000,"windowEnd":2000}}
        """).getAsJsonObject();}
    @Test void itemEventKeepsWindowWithoutAScheduleOrDailyCounterAndPreservesSource(){
        var doc=ExternalDirectTriggerTest.document();var trigger=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger");trigger.add("mounts",window());var original=doc.deepCopy();
        var item=ExternalDirectTriggerTest.item(doc);var p=item.events().getFirst();
        assertEquals(new CanvasTimeWindow(22000,2000),p.timeWindow());assertNull(p.schedule());assertNull(p.delay());assertNull(p.combination());
        assertTrue(p.acceptsTime(23000));assertTrue(p.acceptsTime(23000));assertFalse(p.acceptsTime(12000));assertEquals(original,doc);
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
    }
    @Test void convenienceEffectPlannerWithoutWorldClockCannotBypassWindow(){
        var doc=ExternalDirectTriggerTest.document();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger").add("mounts",window());
        var item=ExternalDirectTriggerTest.item(doc);var context=new ExternalCanvasCompilerTest.Context();
        assertTrue(new CanvasEffectEngine().plan(item,item.events().getFirst().owner(),com.reality.core.event.EventType.ON_EAT_COMPLETE,context,Map.of(),id->Optional.empty()).isEmpty());
    }
    @Test void windowBelongsToIndividualTriggerAndCannotGateAnotherParallelTrigger(){
        var doc=ExternalDirectTriggerTest.document();var b=ExternalDirectTriggerTest.board(doc);ExternalDirectTriggerTest.node(b,"trigger").add("mounts",window());
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"other\",\"type\":\"trigger\",\"event\":\"eat\"}"));ExternalDirectTriggerTest.edge(b,"root","other","next");ExternalDirectTriggerTest.edge(b,"other","effect","next");
        var events=ExternalDirectTriggerTest.item(doc).events();assertEquals(2,events.size());assertEquals(1,events.stream().filter(p->p.timeWindow()!=null).count());assertNotEquals(events.getFirst().id(),events.getLast().id());
    }
    @Test void unorderedCombinationStoresActualEventsOnlyAndTheWindowRemainsAGate(){
        var doc=ExternalDirectTriggerTest.document();var t=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger");t.add("mounts",window());t.add("events",JsonParser.parseString("[\"eat\",\"attack\"]"));t.addProperty("eventMode","all");
        var p=ExternalDirectTriggerTest.item(doc).events().getFirst();assertEquals(2,p.combination().events().size());assertNotNull(p.timeWindow());assertNull(p.schedule());
    }
    @Test void blockAndEntityRemappingRetainsTheWindow(){
        var blockDoc=ExternalBlockEventTest.document();var bt=ExternalBlockEventTest.node(blockDoc,"change");bt.addProperty("event","interact");bt.remove("watches");bt.add("mounts",window());
        assertEquals(new CanvasTimeWindow(22000,2000),ExternalBlockEventTest.block(blockDoc).events().getFirst().program().timeWindow());
        var entityDoc=ExternalEntityCompilerTest.document();var b=ExternalDirectTriggerTest.board(entityDoc);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"t\",\"type\":\"trigger\",\"event\":\"interact\",\"players\":{\"mode\":\"none\"}}"));ExternalDirectTriggerTest.node(b,"t").add("mounts",window());
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"e\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"self\",\"ref\":\"entityqa:charge\",\"value\":1}"));
        ExternalDirectTriggerTest.edge(b,"root","t","next");ExternalDirectTriggerTest.edge(b,"t","e","next");
        var entity=ExternalContentCompiler.compile(entityDoc,"entity-content").entity();assertEquals(new CanvasTimeWindow(22000,2000),entity.events().getFirst().program().timeWindow());
        assertEquals(entity,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity),EntityBlueprint.class));
    }
    @Test void globalRuleEnvelopeOwnsTheTimeRequirementIncludingCombinations(){
        var doc=ExternalRuleCompilerTest.document();var b=ExternalDirectTriggerTest.board(doc);b.addProperty("scope","event");var t=ExternalDirectTriggerTest.node(b,"trigger");t.addProperty("event","eat");t.add("mounts",window());
        t.add("events",JsonParser.parseString("[\"eat\",\"attack\"]"));t.addProperty("eventMode","all");var original=doc.deepCopy();
        var rule=ExternalRuleCompiler.compile(doc,"daily").rule();assertEquals(List.of("eat","attack"),rule.listenedEvents());assertNotNull(rule.mounts().timeWindow());assertNull(rule.program().events().getFirst().timeWindow());assertEquals(original,doc);
        assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),ExternalRule.class));
    }
    @Test void unsupportedModesAndUnknownOrFractionalFieldsFailBeforePublication(){
        for(String event:List.of("tick","change","sustain")){
            var doc=ExternalDirectTriggerTest.document();var t=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger");t.addProperty("event",event);t.add("mounts",window());assertThrows(IllegalArgumentException.class,()->ExternalDirectTriggerTest.item(doc));
        }
        for(double bad:new double[]{-1,24000,1.5,4294967297d}){
            var doc=ExternalDirectTriggerTest.document();var t=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger");var m=window();m.getAsJsonObject("timer").addProperty("windowStart",bad);t.add("mounts",m);assertThrows(IllegalArgumentException.class,()->ExternalDirectTriggerTest.item(doc));
            var global=ExternalRuleCompilerTest.document();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(global),"trigger").add("mounts",m);assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(global,"daily"));
        }
        var m=window();m.getAsJsonObject("timer").addProperty("repeat",1);assertThrows(IllegalArgumentException.class,()->ExternalItemEventCompiler.parseMounts(m));
    }
    @Test void persistedInputCannotTruncateCoordinatesAndLegacyProgramsRemainUngated(){
        var doc=ExternalDirectTriggerTest.document();var legacy=ExternalDirectTriggerTest.item(doc);var restored=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(legacy),ItemBlueprint.class);assertNull(restored.events().getFirst().timeWindow());assertTrue(restored.events().getFirst().acceptsTime(12000));
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson("{\"startTick\":1.5,\"endTick\":100}",CanvasTimeWindow.class));
        var timer=window().getAsJsonObject("timer");timer.addProperty("windowStart",1.5);assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(timer,CanvasTriggerMounts.Timer.class));
        var old=com.reality.common.creator.schema.CreatorJson.JSON.fromJson("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":20,\"exit\":\"continue\"}",CanvasTriggerMounts.Timer.class);assertNull(old.window());assertEquals(20,old.duration());
    }
}
