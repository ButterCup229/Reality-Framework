package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleStore;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
public class ExternalRuleCompilerTest {
    @TempDir Path temp;
    @Test void playerMediaRequiresPlayerScopeInsteadOfSilentlyPublishingWithoutRecipient(){
        var state=document();var board=state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        board.getAsJsonArray("nodes").asList().removeIf(n->n.getAsJsonObject().get("id").getAsString().equals("check"));
        board.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"trigger\",\"port\":\"next\"},{\"from\":\"trigger\",\"to\":\"out\",\"port\":\"next\"}]"));
        var out=board.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals("out")).findFirst().orElseThrow();
        out.addProperty("effect","media_control");out.addProperty("mediaMode","pause");out.addProperty("mediaChannel","bgm");
        board.addProperty("scope","world");assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(state,"daily"));
        board.addProperty("scope","all");var rule=ExternalRuleCompiler.compile(state,"daily").rule();
        assertEquals("pause",rule.eventPrograms().getFirst().nodes().stream().filter(n->n.effect()!=null).findFirst().orElseThrow().effect().mediaAction().mode());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(37,0,java.util.List.of(rule)));
    }
    public static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"rule:score","name":"分数","domain":"player","initial":10}],"canvas":{"boards":[{"id":"daily","name":"每日分数","scope":"all","enabled":true,"nodes":[{"id":"root","type":"object","kind":"world","props":{}},{"id":"trigger","type":"trigger","event":"day"},{"id":"check","type":"check","priority":10,"mode":"all","conditions":[{"source":"actor","ref":"rule:score","op":"has","right":"number","value":0}]},{"id":"out","type":"effect","effect":"add","target":"actor","ref":"rule:score","value":-1}],"edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"check","port":"next"},{"from":"check","to":"out","port":"yes"}]}]}}}}
        """).getAsJsonObject();}
    @Test void compilePersistsRuleAndDisabledStateWithoutChangingDraft() throws Exception {var state=document();var unchanged=state.deepCopy();var rule=ExternalRuleCompiler.compile(state,"daily").rule();assertEquals("day",rule.event());assertEquals(1,rule.program().events().size());assertEquals(unchanged,state);var store=new ExternalRuleStore(temp);store.save(rule);store.save(rule.enabled(false));assertFalse(new ExternalRuleStore(temp).catalog().rules().getFirst().enabled());assertEquals(2,store.catalog().revision());}
    @Test void rejectsUnsupportedTriggerInsteadOfPublishingInertRule(){var state=document();var board=state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();board.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("event","unsupported");assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(state,"daily"));}
    @Test void rejectsFractionalAndOverflowTickIntervals(){for(double ticks:new double[]{0,-1,1.5,4294967297d}){var state=document();var trigger=state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(1).getAsJsonObject();trigger.addProperty("event","tick");trigger.addProperty("ticks",ticks);assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(state,"daily"));}}
    @Test void mountedTimerRoundTripAndFractionalRejection(){
        var state=document();var trigger=state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(1).getAsJsonObject();
        trigger.addProperty("event","tick");trigger.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"interval\",\"unit\":\"second\",\"ticks\":2,\"exit\":\"cancel\"}}"));
        var rule=ExternalRuleCompiler.compile(state,"daily").rule();assertEquals(40,rule.mounts().timer().duration());assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),com.reality.core.creator.rule.ExternalRule.class));
        trigger.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",1.5);assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(state,"daily"));
    }
    @Test void globalRangeTargetIsExplicitlyTheSelectedPlayerAndWorldHasNoPosition(){
        var state=document();var trigger=state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(1).getAsJsonObject();
        trigger.add("mounts",JsonParser.parseString("{\"range\":{\"enabled\":true,\"mode\":\"inside\",\"region\":{\"subject\":\"target\",\"shape\":\"dimension\",\"origin\":\"fixed\",\"dimension\":\"minecraft:overworld\"}}}"));
        var unchanged=state.deepCopy();var rule=ExternalRuleCompiler.compile(state,"daily").rule();assertEquals("actor",rule.mounts().range().region().subject());assertEquals(unchanged,state);
        trigger.getAsJsonObject("mounts").getAsJsonObject("range").getAsJsonObject("region").addProperty("subject","self");assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(state,"daily"));
    }
    @Test void dimensionEnvelopeDoesNotCreateAFakeFoodCapability(){
        var state=document();var board=state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        board.addProperty("scope","event");var trigger=board.getAsJsonArray("nodes").get(1).getAsJsonObject();trigger.addProperty("event","enter");trigger.addProperty("dimension","minecraft:the_nether");
        var rule=ExternalRuleCompiler.compile(state,"daily").rule();assertEquals("minecraft:the_nether",rule.dimension());assertNull(rule.program().capabilities().food());assertTrue(rule.program().capabilities().actions().isEmpty());
    }
    @Test void globalCombinationUsesPersonalProgressAndRetainsOriginalDraft(){
        var doc=document();var b=ExternalDirectTriggerTest.board(doc);b.addProperty("scope","event");var t=ExternalDirectTriggerTest.node(b,"trigger");t.addProperty("event","eat");t.add("events",JsonParser.parseString("[\"eat\",\"attack\",\"day\"]"));t.addProperty("eventMode","all");t.addProperty("eventWindow",200);var original=doc.deepCopy();
        var rule=ExternalRuleCompiler.compile(doc,"daily").rule();assertEquals(java.util.List.of("eat","attack","day"),rule.listenedEvents());assertEquals(200,rule.combination().windowTicks());assertEquals(original,doc);assertNull(rule.program().events().getFirst().combination());
        assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),com.reality.core.creator.rule.ExternalRule.class));
        b.addProperty("scope","world");assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(doc,"daily"));b.addProperty("scope","event");
        t.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}"));
        rule=ExternalRuleCompiler.compile(doc,"daily").rule();assertTrue(rule.mounts().delayed());assertEquals(5,rule.mounts().timer().duration());assertNull(rule.program().events().getFirst().delay());
        t.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("mode","interval");assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(doc,"daily"));
    }
    @Test void authoredOrStoredGlobalEnvelopesCannotBypassInternalSequenceGuards(){
        var doc=document();var b=ExternalDirectTriggerTest.board(doc);b.addProperty("scope","event");var t=ExternalDirectTriggerTest.node(b,"trigger");t.addProperty("event","eat");t.add("events",JsonParser.parseString("[\"eat\"]"));t.addProperty("eventMode","staged");var original=doc.deepCopy();
        assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(doc,"daily"));assertEquals(original,doc);
        t.addProperty("eventMode","all");var rule=ExternalRuleCompiler.compile(doc,"daily").rule();var raw=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(rule).getAsJsonObject();raw.getAsJsonObject("combination").addProperty("mode","staged");
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,com.reality.core.creator.rule.ExternalRule.class));
    }
}
