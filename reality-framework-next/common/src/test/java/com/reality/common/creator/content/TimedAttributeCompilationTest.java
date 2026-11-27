package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalBlockEventTest;
import com.reality.common.creator.schema.CreatorJson;
import com.reality.common.creator.schema.TimedAttributeSchema;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.content.BlockBlueprint;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TimedAttributeCompilationTest {
    static JsonObject document(){
        var doc=ExternalBlockEventTest.document();var trigger=ExternalBlockEventTest.node(doc,"change");trigger.addProperty("event","interact");trigger.remove("watches");trigger.add("players",JsonParser.parseString("{\"mode\":\"user\"}"));
        var node=ExternalBlockEventTest.node(doc,"effect");node.addProperty("effect","attribute");node.addProperty("target","actor");node.addProperty("attribute","max_health");node.addProperty("value",40);return doc;
    }
    @Test void legacyStaysPermanentAndNewDurationSurvivesCompileEvaluateAndCodec(){
        var doc=document();var node=ExternalBlockEventTest.node(doc,"effect");
        var old=ExternalBlockEventTest.block(doc).events().getFirst().program();assertNull(old.nodes().getLast().effect().attributeDuration());
        node.addProperty("attributeDurationMode","timed");node.addProperty("duration",37);var original=doc.deepCopy();
        var block=ExternalBlockEventTest.block(doc);assertEquals(original,doc);var program=block.events().getFirst().program();assertTrue(TimedAttributeSchema.program(program));
        assertEquals(37,program.nodes().getLast().effect().attributeDuration());assertEquals(37,program.semanticNodes().getLast().effect().attributeDuration());
        assertEquals(block,CreatorJson.JSON.fromJson(CreatorJson.JSON.toJson(block),BlockBlueprint.class));
        assertEquals(37,program.evaluate(null).getFirst().attributeDuration());
        node.addProperty("attributeDurationMode","permanent");assertNull(ExternalBlockEventTest.block(doc).events().getFirst().program().nodes().getLast().effect().attributeDuration());
    }
    @Test void malformedTimesFailAtBothAuthoringAndStoredEffectBoundaries(){
        var doc=document();var node=ExternalBlockEventTest.node(doc,"effect");node.addProperty("attributeDurationMode","timed");
        for(double invalid:List.of(0d,-1d,1.5,2147483648d)){node.addProperty("duration",invalid);assertThrows(RuntimeException.class,()->ExternalBlockEventTest.block(doc));}
        node.addProperty("duration",7);var effect=ExternalBlockEventTest.block(doc).events().getFirst().program().nodes().getLast().effect();var json=CreatorJson.JSON.toJsonTree(effect).getAsJsonObject();
        for(var invalid:List.of(new JsonPrimitive(1.5),new JsonPrimitive("7"),new JsonPrimitive(-1),new JsonPrimitive(2147483648L))){json.add("attributeDuration",invalid);assertThrows(RuntimeException.class,()->CreatorJson.JSON.fromJson(json,CanvasEventProgram.Effect.class));}
    }
    static <T> void currentRoundtripAndOldFormatRejected(T value,Class<T> type){
        currentRoundtripAndOldFormatRejected(value,type,CreatorJson.JSON.toJsonTree(value).getAsJsonObject().get("format").getAsInt());
    }
    static <T> void currentRoundtripAndOldFormatRejected(T value,Class<T> type,int firstSupportedFormat){
        var json=CreatorJson.JSON.toJsonTree(value).getAsJsonObject();assertEquals(value,CreatorJson.JSON.fromJson(json,type));
        // Capability introduction is fixed, even after unrelated newer catalog versions.
        json.addProperty("format",firstSupportedFormat);
        assertDoesNotThrow(()->CreatorJson.JSON.fromJson(json,type));
        json.addProperty("format",firstSupportedFormat-1);
        assertThrows(RuntimeException.class,()->CreatorJson.JSON.fromJson(json,type));
    }
    @Test void timedCapabilitiesRequireNewCatalogSnapshotAndAuthorSourceVersions(){
        var doc=document();var node=ExternalBlockEventTest.node(doc,"effect");node.addProperty("attributeDurationMode","timed");node.addProperty("duration",20);
        var item=com.reality.common.creator.authoring.ExternalContentCompiler.compile(doc,"place-test").item();var block=item.placements().values().iterator().next();
        currentRoundtripAndOldFormatRejected(new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)),ItemBlueprintStore.Catalog.class,51);
        currentRoundtripAndOldFormatRejected(new ItemDefinitionSnapshotStore.Entry(ItemDefinitionSnapshotStore.FORMAT,ItemDefinitionSnapshotStore.fingerprint(item),item.id(),item),ItemDefinitionSnapshotStore.Entry.class,23);
        var locator=new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",0,item.id(),block.id());
        currentRoundtripAndOldFormatRejected(new BlockInstanceOverrideStore.Entry(BlockInstanceOverrideStore.FORMAT,locator,1,block),BlockInstanceOverrideStore.Entry.class,17);
        currentRoundtripAndOldFormatRejected(ItemAuthoringSourceStore.create(item.id(),doc,"place-test",item,Map.of()),ItemAuthoringSourceStore.Source.class,21);
        currentRoundtripAndOldFormatRejected(BlockAuthoringSourceStore.create(item.id(),doc,"place-test",block,Map.of()),BlockAuthoringSourceStore.Source.class,17);
    }
    @Test void entitySelfAndMultiEntryGlobalFlowKeepTimedCapability(){
        var doc=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"e","name":"timed","scope":"event","nodes":[
          {"id":"root","type":"object","kind":"entity","props":{"appearance":"minecraft:pig"}},
          {"id":"trigger","type":"trigger","event":"interact","players":{"mode":"user"}},
          {"id":"effect","type":"effect","effect":"attribute","attribute":"max_health","attributeMode":"set","value":40,"target":"self","attributeDurationMode":"timed","duration":30}],
          "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"effect","port":"next"}]}]}}}}
          """).getAsJsonObject();
        var entity=com.reality.common.creator.authoring.ExternalContentCompiler.compile(doc,"e").entity();assertTrue(TimedAttributeSchema.entity(entity));
        assertEquals(30,entity.events().getFirst().program().nodes().getLast().effect().attributeDuration());
        currentRoundtripAndOldFormatRejected(new EntityBlueprintStore.Catalog(EntityBlueprintStore.FORMAT,List.of(entity)),EntityBlueprintStore.Catalog.class,26);
        currentRoundtripAndOldFormatRejected(new EntityInstanceOverrideStore.Entry(EntityInstanceOverrideStore.FORMAT,new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id()),1,entity),EntityInstanceOverrideStore.Entry.class,18);
        currentRoundtripAndOldFormatRejected(EntityAuthoringSourceStore.create(entity.id(),doc,"e",entity),EntityAuthoringSourceStore.Source.class,17);
        var effect=new CanvasEventProgram.Effect("attribute_set",com.reality.core.variable.VariableDomain.PLAYER,"max_health",40,0,null,"timed").withAttributeDuration(30);
        var program=new CanvasEventProgram(UUID.randomUUID(),com.reality.core.event.EventType.ON_INTERACT,List.of(new CanvasEventProgram.Node(List.of(),true,0,effect,List.of())),UUID.randomUUID(),null);
        var flow=new com.reality.core.creator.rule.ExternalRuleFlow(List.of(new com.reality.core.creator.rule.ExternalRuleFlow.Route(program,List.of("*"))),Map.of());
        var rule=new com.reality.core.creator.rule.ExternalRule(UUID.randomUUID(),"flow",true,"tick",20,"*","event",com.reality.core.creator.content.ItemBlueprint.create(),null,null,0,null,null,flow);
        assertTrue(rule.program().events().isEmpty());assertTrue(TimedAttributeSchema.rule(rule));
        currentRoundtripAndOldFormatRejected(new com.reality.common.creator.rule.ExternalRuleStore.Catalog(com.reality.common.creator.rule.ExternalRuleStore.FORMAT,1,List.of(rule)),com.reality.common.creator.rule.ExternalRuleStore.Catalog.class,41);
    }

}
