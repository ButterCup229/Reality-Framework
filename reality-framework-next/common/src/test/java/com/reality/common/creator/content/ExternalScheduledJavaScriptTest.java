package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalIndependentTimeWindowTest;
import com.reality.common.creator.authoring.ExternalJavaScriptCompilerTest;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.rule.ExternalRule;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalScheduledJavaScriptTest {
    static JsonObject document(String event,String scope){
        var doc=ExternalJavaScriptCompilerTest.document();var board=ExternalDirectTriggerTest.board(doc);
        board.addProperty("scope",scope);var trigger=ExternalDirectTriggerTest.node(board,"trigger");trigger.addProperty("event",event);trigger.addProperty("ticks",7);
        if(scope.equals("world")){
            doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").get(0).getAsJsonObject().addProperty("domain","world");
            ExternalDirectTriggerTest.node(board,"check").getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("source","world");
            ExternalDirectTriggerTest.node(board,"out").addProperty("target","world");
            var code=ExternalJavaScriptCompilerTest.code(doc);code.addProperty("published","world.add('rule:score', 1);");
            code.add("permissions",JsonParser.parseString("{\"world\":{\"read\":[\"rule:score\"],\"write\":[\"rule:score\"]}}"));
        }
        return doc;
    }
    @Test void ordinaryClockSupportsAllPlayersOrWorldWithoutInventingAnActor(){
        for(String event:List.of("tick","day"))for(String scope:List.of("all","world")){
            var doc=document(event,scope);var before=doc.deepCopy();var rule=ExternalJavaScriptCompilerTest.rule(doc);
            assertEquals(before,doc);assertTrue(rule.scheduledJavaScript());
            assertFalse(rule.javaScriptClockDue(0,true));
            assertEquals(event.equals("tick"),rule.javaScriptClockDue(7,false));
            assertTrue(rule.javaScriptClockDue(14,true));
            assertFalse(rule.enabled(false).javaScriptClockDue(14,true));
            assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),ExternalRule.class));
            assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(15,0,List.of(rule)));
            assertNotNull(new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT,0,List.of(rule)));
        }
    }
    @Test void windowAndIntervalKeepCadenceNotAnotherEvent(){
        var doc=document("tick","all");var trigger=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger");
        trigger.add("mounts",ExternalIndependentTimeWindowTest.independent());
        trigger.getAsJsonObject("mounts").add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\"interval\",\"unit\":\"second\",\"ticks\":2,\"exit\":\"continue\"}"));
        var rule=ExternalJavaScriptCompilerTest.rule(doc);assertFalse(rule.javaScriptClockDue(7,false));assertTrue(rule.javaScriptClockDue(40,false));
        assertNotNull(rule.mounts().timeWindow());assertNull(rule.program().events().getFirst().timeWindow());
        trigger.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("enabled",false);
        assertTrue(ExternalJavaScriptCompilerTest.rule(doc).javaScriptClockDue(7,false));
    }
    @Test void worldCodeCannotSmugglePlayerPermissionsOrPersistedPlayerReads(){
        var doc=document("tick","world");ExternalJavaScriptCompilerTest.code(doc).getAsJsonObject("permissions").add("actor",new JsonObject());
        assertThrows(RuntimeException.class,()->ExternalJavaScriptCompilerTest.rule(doc));
        var saved=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(ExternalJavaScriptCompilerTest.rule(document("tick","world"))).getAsJsonObject();
        for(var node:saved.getAsJsonObject("program").getAsJsonArray("events").get(0).getAsJsonObject().getAsJsonArray("nodes")){
            var n=node.getAsJsonObject();if(n.has("script"))n.getAsJsonObject("script").getAsJsonObject("permissions").add("actor",new JsonObject());
        }
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(saved,ExternalRule.class));
    }
    @Test void scopeMustBeExplicitAndNewDelayIsPlannedInsteadOfIgnored(){
        assertThrows(RuntimeException.class,()->ExternalJavaScriptCompilerTest.rule(document("tick","event")));
        for(String mode:List.of("delay","interval")){
            var doc=document(mode.equals("delay")?"tick":"day","all");
            var trigger=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger");
            trigger.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\""+mode+"\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}"));
            if(mode.equals("delay"))assertNotNull(ExternalJavaScriptCompilerTest.rule(doc).flow());else assertThrows(RuntimeException.class,()->ExternalJavaScriptCompilerTest.rule(doc));
        }
        var doc=document("tick","all");ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger").add("events",JsonParser.parseString("[\"tick\",\"eat\"]"));
        assertThrows(RuntimeException.class,()->ExternalJavaScriptCompilerTest.rule(doc));
    }
}
