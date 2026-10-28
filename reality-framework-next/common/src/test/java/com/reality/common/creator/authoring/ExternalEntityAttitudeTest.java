package com.reality.common.creator.authoring;

import com.reality.common.creator.content.EntityAuthoringSourceStore;
import com.reality.common.creator.content.EntityBlueprintStore;

import com.google.gson.*;
import com.reality.core.creator.content.EntityBlueprint;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalEntityAttitudeTest {
    @Test void physicalPassThroughIsConditionalAndVersionedWithoutChangingTheBody(){
        var doc=ExternalEntityCompilerTest.document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"ghost\",\"type\":\"function\",\"ability\":\"physics\",\"parentId\":\"changed\",\"params\":{\"passable\":true}}"));
        board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"changed\",\"to\":\"ghost\",\"port\":\"next\",\"mount\":true}"));
        var entity=ExternalContentCompiler.compile(doc,"entity-content").entity();
        assertTrue(entity.hasPerPlayerCollision());assertFalse(entity.hasAttitude());assertFalse(entity.sharedBody().custom());
        assertFalse(entity.properties(entity.canvas().resolve("","",ExternalEntityCompilerTest.context(50,true))).passThrough());
        assertTrue(entity.properties(entity.canvas().resolve("","",ExternalEntityCompilerTest.context(10,true))).passThrough());
        assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(19,List.of(entity)));
        assertEquals(entity,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity),EntityBlueprint.class));
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJson(EntityBlueprint.Properties.defaults()).contains("passable"));
    }
    private static JsonObject document(){
        var doc=ExternalEntityCompilerTest.document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        for(String owner:List.of("root","changed")){
            board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\""+owner+"-attitude\",\"type\":\"function\",\"ability\":\"attitude\",\"parentId\":\""+owner+"\",\"params\":{\"attitude\":\""+(owner.equals("root")?"ignore":"hostile")+"\"}}"));
            board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+owner+"\",\"to\":\""+owner+"-attitude\",\"port\":\"next\",\"mount\":true}"));
        }
        return doc;
    }
    @Test void currentConditionsChooseAttitudeWithoutChangingSharedBody(){
        var doc=document();var entity=ExternalContentCompiler.compile(doc,"entity-content").entity();
        assertEquals("ignore",entity.properties(entity.canvas().resolve("","",ExternalEntityCompilerTest.context(50,true))).attitude());
        assertEquals("hostile",entity.properties(entity.canvas().resolve("","",ExternalEntityCompilerTest.context(10,true))).attitude());
        assertEquals("ignore",entity.properties(entity.canvas().resolve("","",ExternalEntityCompilerTest.context(50,true))).attitude());
        assertTrue(entity.hasAttitude());assertTrue(entity.hasHostileAttitude());assertFalse(entity.sharedBody().custom());
        var source=EntityAuthoringSourceStore.create(entity.id(),doc,"entity-content",entity);
        assertEquals(source,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(source),EntityAuthoringSourceStore.Source.class));
        assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(19,List.of(entity)));
        assertEquals(entity,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity),EntityBlueprint.class));
    }
    @Test void inheritedDefaultsRetainLegacySerializedFieldsAndInvalidModesFail(){
        var visual=EntityBlueprint.Visual.defaults();
        var old=new EntityBlueprint.Properties(visual,null,null,true,true,"inherit");
        assertEquals(old,new EntityBlueprint.Properties(visual,null,null,true,true,"inherit","default"));
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJson(old).contains("attitude"));
        assertThrows(IllegalArgumentException.class,()->new EntityBlueprint.Properties(visual,null,null,true,true,"inherit","unknown"));
        var doc=document();var nodes=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes");
        nodes.get(nodes.size()-1).getAsJsonObject().getAsJsonObject("params").addProperty("attitude","invalid");
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"entity-content"));
    }
}
