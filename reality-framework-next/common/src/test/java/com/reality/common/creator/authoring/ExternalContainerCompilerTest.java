package com.reality.common.creator.authoring;

import com.reality.core.creator.content.ItemBlueprint;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ExternalContainerCompilerTest {
    static JsonObject document(){
        var doc=ExternalPlacementCompilerTest.document();var b=ExternalPlacementCompilerTest.board(doc);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("""
        {"id":"container","type":"function","ability":"container","parentId":"changed","enabled":true,"params":{"container":true},"slots":[{"slot":0,"item":"minecraft:diamond","count":3}]}
        """));b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"changed\",\"to\":\"container\",\"port\":\"next\",\"mount\":true}"));return doc;
    }
    static JsonObject function(JsonObject doc){return ExternalPlacementCompilerTest.board(doc).getAsJsonArray("nodes").asList().getLast().getAsJsonObject();}
    @Test void publishesContainerOnlyOnSelectedBlockAndRoundTrips(){
        var doc=document();var before=doc.deepCopy();var item=ExternalContentCompiler.compile(doc,"place-test").item();var block=item.placements().values().iterator().next();
        var high=block.canvas().resolve("","",new ExternalPlacementCompilerTest.Context(10));assertEquals(3,block.properties(high).container().contents().getFirst().count());
        var low=block.canvas().resolve("","",new ExternalPlacementCompilerTest.Context(0));assertNull(block.properties(low).container());assertEquals(before,doc);
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
    }
    @Test void identitySurvivesSeedEditsAndDisabledContainerDoesNotOpen(){
        var doc=document();var block=ExternalContentCompiler.compile(doc,"place-test").item().placements().values().iterator().next();var old=block.properties().values().stream().filter(p->p.container()!=null).findFirst().orElseThrow().container();
        function(doc).getAsJsonArray("slots").get(0).getAsJsonObject().addProperty("count",7);
        var updated=ExternalContentCompiler.compile(doc,"place-test").item().placements().values().iterator().next().properties().values().stream().filter(p->p.container()!=null).findFirst().orElseThrow().container();assertEquals(old.branch(),updated.branch());
        function(doc).getAsJsonObject("params").addProperty("container",false);assertTrue(ExternalContentCompiler.compile(doc,"place-test").item().placements().values().iterator().next().properties().values().stream().allMatch(p->p.container()==null));
    }
    @Test void invalidDuplicateFractionalAndDisabledSeedsAreRejected(){
        var doc=document();var slots=function(doc).getAsJsonArray("slots");slots.add(slots.get(0).deepCopy());assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"place-test"));
        slots.remove(1);slots.get(0).getAsJsonObject().addProperty("count",1.2);function(doc).addProperty("enabled",false);assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"place-test"));
        slots.get(0).getAsJsonObject().addProperty("count",1);slots.get(0).getAsJsonObject().addProperty("slot",27);assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"place-test"));
    }
}
