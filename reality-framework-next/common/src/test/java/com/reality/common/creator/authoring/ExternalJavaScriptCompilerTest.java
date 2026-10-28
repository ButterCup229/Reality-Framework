package com.reality.common.creator.authoring;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.script.PhysicalScriptPrograms;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalJavaScriptCompilerTest {
    public static JsonObject document(){var doc=ExternalRuleCompilerTest.document();var board=ExternalDirectTriggerTest.board(doc);board.addProperty("scope","event");ExternalDirectTriggerTest.node(board,"trigger").addProperty("event","eat");board.getAsJsonArray("nodes").add(JsonParser.parseString("""
        {"id":"code","type":"script","language":"javascript","source":"draft must remain separate","published":"actor.add('rule:score', -1);","enabled":true,"permissions":{"actor":{"read":["rule:score"],"write":["rule:score"],"nativeStatuses":["minecraft:strength"],"buffs":["reality:focus"]}}}
        """));ExternalDirectTriggerTest.edge(board,"check","code","yes");return doc;}
    public static JsonObject code(JsonObject doc){return ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"code");}
    public static ExternalRule rule(JsonObject doc){return ExternalRuleCompiler.compile(doc,"daily").rule();}
    @Test void explicitGlobalProgramRetainsPublishedSourcePermissionsAndOriginalDraft(){var doc=document();var original=doc.deepCopy();var rule=rule(doc);var code=rule.program().events().getFirst().nodes().stream().map(CanvasEventProgram.Node::script).filter(Objects::nonNull).findFirst().orElseThrow();assertEquals("actor.add('rule:score', -1);",code.source());assertEquals(Set.of("rule:score"),code.permissions("actor").write());assertEquals(original,doc);assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),ExternalRule.class));}
    @Test void noPermissionsMeansNoAuthorityNotAllDatabaseValues(){var doc=document();code(doc).remove("permissions");var script=rule(doc).program().events().getFirst().nodes().stream().map(CanvasEventProgram.Node::script).filter(Objects::nonNull).findFirst().orElseThrow();assertTrue(script.permissions().isEmpty());}
    @Test void sourceUsesRawAliasAndMappingIsCanonicalWithoutTextReplacement(){var doc=document();var studio=doc.getAsJsonObject("privateContent").getAsJsonObject("studio");studio.getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"player.energy\",\"name\":\"Energy\",\"domain\":\"player\",\"initial\":10}"));code(doc).addProperty("published","actor.add('player.energy', -1);");code(doc).add("permissions",JsonParser.parseString("{\"actor\":{\"write\":[\"player.energy\"]}}"));var script=rule(doc).program().events().getFirst().nodes().stream().map(CanvasEventProgram.Node::script).filter(Objects::nonNull).findFirst().orElseThrow();assertEquals("actor.add('player.energy', -1);",script.source());assertEquals(com.reality.core.id.VariableId.parse("player.energy").toString(),script.permissions("actor").variables().get("player.energy").canonicalId());assertTrue(script.permissions("actor").read().isEmpty());}
    @Test void newCombinationsAndDelaysUseFlowWhileInvalidContextsStillReject(){
        for(String event:List.of("day","tick","sustain","enter_range","leave_range")){var doc=document();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger").addProperty("event",event);assertThrows(RuntimeException.class,()->rule(doc),event);}
        var change=document();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(change),"trigger").addProperty("event","change");assertNotNull(rule(change).flow());
        var doc=document();var b=ExternalDirectTriggerTest.board(doc);b.addProperty("scope","all");assertThrows(IllegalArgumentException.class,()->rule(doc));b.addProperty("scope","event");var trigger=ExternalDirectTriggerTest.node(b,"trigger");trigger.add("events",JsonParser.parseString("[\"eat\",\"attack\"]"));assertNotNull(rule(doc).flow());trigger.remove("events");trigger.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"ticks\":20,\"unit\":\"tick\",\"exit\":\"continue\"}}"));assertNotNull(rule(doc).flow());
    }
    @Test void itemBlockAndEntityPathsKeepPublishedCodeAndRejectMissingSource(){
        for(String kind:List.of("item","block","entity")){
            var doc=kind.equals("item")?ExternalPhysicalScriptTest.document():ExternalObjectScriptTest.document(kind);
            var before=doc.deepCopy();var product=ExternalPhysicalScriptTest.compile(doc);
            var scripts=PhysicalScriptPrograms.scripts(product);
            assertEquals(1,scripts.size(),kind);
            assertEquals(ExternalPhysicalScriptTest.node(doc,"code").get("published").getAsString(),scripts.getFirst().source(),kind);
            assertEquals(before,doc,kind);
            assertThrows(IllegalStateException.class,()->PhysicalScriptPrograms.programs(product).getFirst().evaluate(ExternalObjectScriptTest.empty()),kind);
            ExternalPhysicalScriptTest.node(doc,"code").remove("published");
            assertThrows(IllegalArgumentException.class,()->ExternalPhysicalScriptTest.compile(doc),kind);
        }
    }
    @Test void badOrImplicitAuthorityAndMissingPublishedSourceReject(){for(String permissions:List.of("{\"target\":{}}","{\"actor\":{\"write\":[\"missing:id\"]}}","{\"actor\":{\"write\":[\"rule:score\",\"rule:score\"]}}","{\"actor\":{\"all\":true}}","{\"world\":{\"read\":[\"rule:score\"]}}")){var doc=document();code(doc).add("permissions",JsonParser.parseString(permissions));assertThrows(IllegalArgumentException.class,()->rule(doc),permissions);}var doc=document();code(doc).remove("published");assertThrows(IllegalArgumentException.class,()->rule(doc));}
    @Test void oldPlannerCannotExecuteStaticHalfWhenReachableCodeExists(){var doc=document();var item=rule(doc).program();var context=new ExternalCanvasCompilerTest.Context();context.values.put("rule:score",10d);assertThrows(IllegalStateException.class,()->new CanvasEffectEngine().plan(item,item.events().getFirst().owner(),com.reality.core.event.EventType.ON_EAT_COMPLETE,context,Map.of(),id->Optional.empty()));}
    private static JsonObject saved(){return com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(rule(document())).getAsJsonObject();}
    private static JsonObject program(JsonObject saved){return saved.getAsJsonObject("program").getAsJsonArray("events").get(0).getAsJsonObject();}
    private static void rejected(JsonObject saved){assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(saved,ExternalRule.class));}
    @Test void persistedCodeCannotAddProgramsOrChangeSyntheticEvent(){
        var saved=saved();saved.getAsJsonObject("program").getAsJsonArray("events").add(program(saved).deepCopy());rejected(saved);
        saved=saved();program(saved).addProperty("event","ON_DAMAGE");rejected(saved);
        saved=saved();program(saved).remove("id");rejected(saved);
        saved=saved();program(saved).add("timeWindow",JsonParser.parseString("{\"startTick\":0,\"endTick\":100}"));rejected(saved);
    }
    @Test void persistedCodeNeedsExactlyOneReachableTriggerBeforeEveryOutput(){
        var saved=saved();for(var node:program(saved).getAsJsonArray("nodes"))node.getAsJsonObject().addProperty("trigger",false);rejected(saved);
        saved=saved();program(saved).getAsJsonArray("nodes").get(0).getAsJsonObject().addProperty("trigger",true);rejected(saved);
        saved=saved();var nodes=program(saved).getAsJsonArray("nodes");int code=-1;for(int i=0;i<nodes.size();i++)if(nodes.get(i).getAsJsonObject().has("script"))code=i;
        assertTrue(code>0);nodes.get(0).getAsJsonObject().getAsJsonArray("outputs").add(JsonParser.parseString("{\"target\":"+code+",\"yes\":true}"));rejected(saved);
        saved=saved();program(saved).getAsJsonArray("nodes").get(0).getAsJsonObject().add("outputs",new JsonArray());rejected(saved);
    }
    @Test void persistedCodeCannotSmuggleAnotherDataRoleOrSelfOutput(){
        var saved=saved();boolean changed=false;for(var node:program(saved).getAsJsonArray("nodes")){var n=node.getAsJsonObject();if(n.has("effect")){n.getAsJsonObject("effect").addProperty("target","ITEM");n.getAsJsonObject("effect").remove("role");changed=true;break;}}assertTrue(changed);rejected(saved);
        saved=saved();changed=false;for(var node:program(saved).getAsJsonArray("nodes"))for(var test:node.getAsJsonObject().getAsJsonArray("tests")){var left=test.getAsJsonObject().getAsJsonObject("left");if(left.has("source")&&left.get("source").getAsString().equals("PLAYER")){left.addProperty("role","OBSERVER");changed=true;break;}}assertTrue(changed);rejected(saved);
    }
    @Test void timeWindowStaysAtRuleEnvelopeAndStillRoundTrips(){
        var doc=document();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger").add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"window\",\"ticks\":20,\"unit\":\"tick\",\"exit\":\"continue\",\"windowStart\":0,\"windowEnd\":100}}"));
        var rule=rule(doc);assertNotNull(rule.mounts().timeWindow());assertNull(rule.program().events().getFirst().timeWindow());assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),ExternalRule.class));
    }
    private static JsonObject region(){return JsonParser.parseString("{\"subject\":\"actor\",\"shape\":\"box\",\"origin\":\"fixed\",\"dimension\":\"minecraft:overworld\",\"minX\":0,\"maxX\":10,\"minY\":0,\"maxY\":100,\"minZ\":0,\"maxZ\":10}").getAsJsonObject();}
    @Test void immediateScriptAllowsPureRangeCardsBeforeOrAfterTriggerWithoutMutatingDraft(){
        for(boolean before:List.of(true,false)){
            var doc=document();var board=ExternalDirectTriggerTest.board(doc);var range=new JsonObject();range.addProperty("id","region");range.addProperty("type","range");range.addProperty("priority",10);range.add("region",region());board.getAsJsonArray("nodes").add(range);
            String from=before?"root":"check",to=before?"trigger":"code";
            board.getAsJsonArray("edges").asList().removeIf(e->e.getAsJsonObject().get("from").getAsString().equals(from)&&e.getAsJsonObject().get("to").getAsString().equals(to));
            ExternalDirectTriggerTest.edge(board,from,"region",before?"next":"yes");ExternalDirectTriggerTest.edge(board,"region",to,"yes");
            var original=doc.deepCopy();var compiled=rule(doc);assertEquals(original,doc);
            assertEquals(1,compiled.program().events().getFirst().nodes().stream().filter(n->n.region()!=null).count());
            assertEquals(compiled,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(compiled),ExternalRule.class));
        }
    }
    @Test void rangeMountAndTimeWindowCoexistButCannotBorrowObserverOrWorldPosition(){
        var doc=document();var trigger=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger");
        var mounts=JsonParser.parseString("{\"range\":{\"enabled\":true,\"mode\":\"inside\"},\"timer\":{\"enabled\":true,\"mode\":\"window\",\"ticks\":20,\"unit\":\"tick\",\"exit\":\"continue\",\"windowStart\":0,\"windowEnd\":100}}").getAsJsonObject();
        mounts.getAsJsonObject("range").add("region",region());trigger.add("mounts",mounts);var compiled=rule(doc);assertNotNull(compiled.mounts().timeWindow());
        assertEquals(compiled,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(compiled),ExternalRule.class));
        for(String role:List.of("observer","self")){mounts.getAsJsonObject("range").getAsJsonObject("region").addProperty("subject",role);assertThrows(IllegalArgumentException.class,()->rule(doc));}
        var saved=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(compiled).getAsJsonObject();saved.getAsJsonObject("mounts").getAsJsonObject("range").getAsJsonObject("region").addProperty("subject","observer");rejected(saved);
    }
    @Test void persistedCodeRejectsMixedEffectsAndGuardsRatherThanIgnoringConditions(){
        for(String field:List.of("region","trigger","tests","outputs")){
            var saved=saved();var nodes=program(saved).getAsJsonArray("nodes");
            var output=nodes.asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.has("effect")).findFirst().orElseThrow();
            switch(field){case "region"->output.add("region",region());case "trigger"->{for(var n:nodes)n.getAsJsonObject().addProperty("trigger",false);output.addProperty("trigger",true);}case "tests"->output.add("tests",nodes.asList().stream().map(JsonElement::getAsJsonObject).filter(n->!n.getAsJsonArray("tests").isEmpty()).findFirst().orElseThrow().get("tests").deepCopy());case "outputs"->output.add("outputs",JsonParser.parseString("[{\"target\":"+(nodes.size()-1)+",\"yes\":true}]"));}
            rejected(saved);
        }
        var saved=saved();program(saved).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("trigger").getAsBoolean()).findFirst().orElseThrow().add("region",region());rejected(saved);
    }
}
