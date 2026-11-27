package com.reality.common.creator.authoring;

import com.google.gson.*;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionProjection;
import com.reality.common.creator.schema.CreatorJson;
import com.reality.core.creator.content.ItemBlueprint;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalItemAreaTest {
    static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[
        {"id":"area:power","name":"强度","domain":"item","initial":8},
        {"id":"area:received","name":"接收次数","domain":"player","initial":0}],
        "canvas":{"boards":[{"id":"area-board","name":"范围物品","kind":"item","form":"held","values":{"area:power":8},"nodes":[
        {"id":"root","type":"object","kind":"item","name":"方块物品","props":{"appearance":"minecraft:stone"}},
        {"id":"check","type":"check","name":"强度检查","mode":"all","priority":1,"conditions":[{"source":"self","ref":"area:power","op":">","right":"number","value":1}]},
        {"id":"timer","type":"trigger","name":"范围周期","event":"tick","ticks":1,"itemArea":{"radius":8,"scope":"global","building":"","card":""}},
        {"id":"effect","type":"effect","name":"记录","effect":"add","target":"target","ref":"area:received","value":1}],
        "edges":[{"from":"root","to":"check","port":"next"},{"from":"check","to":"timer","port":"yes"},{"from":"timer","to":"effect","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    private static JsonObject trigger(JsonObject document){return document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(2).getAsJsonObject();}
    @Test void realCompilerPreservesAreaAndTargetThenRoundTrips(){
        var item=ExternalContentCompiler.compile(document(),"area-board").item();
        assertEquals(1,item.areas().size());var event=item.events().getFirst();
        assertEquals(8,item.areas().get(event.id()).radius());
        assertFalse(item.automaticAllowed(event,ItemBlueprint.Form.HELD));
        assertEquals(item,CreatorJson.JSON.fromJson(CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        assertTrue(ItemDefinitionProjection.create(item).areas().isEmpty());
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(53,List.of(item)));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)));
    }
    @Test void blockPlacingItemRetainsItsInventoryAreaBranch(){
        var doc=document();
        var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"place\",\"type\":\"function\",\"ability\":\"place\",\"parentId\":\"root\",\"enabled\":true,\"params\":{}}"));
        board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"placed\",\"type\":\"object\",\"kind\":\"block\",\"props\":{\"appearance\":\"minecraft:stone\"}}"));
        board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"place\",\"port\":\"next\",\"mount\":true}"));
        board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"place\",\"to\":\"placed\",\"port\":\"next\"}"));
        var item=ExternalContentCompiler.compile(doc,"area-board").item();
        assertEquals(1,item.placements().size());
        assertEquals(1,item.areas().size());
        assertEquals(item,CreatorJson.JSON.fromJson(CreatorJson.JSON.toJson(item),ItemBlueprint.class));
    }
    @Test void invalidAreaAndUnsupportedEventFailPublication(){
        var doc=document();trigger(doc).getAsJsonObject("itemArea").addProperty("radius",-1);
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"area-board"));
        trigger(doc).getAsJsonObject("itemArea").addProperty("radius",8);trigger(doc).addProperty("event","use");
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"area-board"));
    }
    @Test void oldContentOmitsTheOptionalField(){
        var item=new ItemBlueprint(UUID.randomUUID(),"old","minecraft:stone","",ItemBlueprint.Capabilities.empty());
        assertFalse(CreatorJson.JSON.toJson(item).contains("proximity"));
        assertTrue(CreatorJson.JSON.fromJson(CreatorJson.JSON.toJson(item),ItemBlueprint.class).areas().isEmpty());
    }
}
