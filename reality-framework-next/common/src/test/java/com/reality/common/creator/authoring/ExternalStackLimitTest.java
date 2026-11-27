package com.reality.common.creator.authoring;
import com.google.gson.*;
import com.reality.core.creator.content.*;
import com.reality.common.creator.content.*;
import com.reality.common.creator.schema.CreatorJson;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class ExternalStackLimitTest {
    static JsonObject document(int count){
        var d=ExternalBookTextTest.document();var b=ExternalBookTextTest.board(d);
        b.getAsJsonArray("nodes").remove(2);b.getAsJsonArray("edges").remove(1);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"stack\",\"type\":\"function\",\"ability\":\"stack\",\"parentId\":\"root\",\"enabled\":false,\"params\":{\"maxStackSize\":"+count+"}}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"stack\",\"port\":\"next\",\"mount\":true}"));return d;
    }
    static ItemBlueprint compile(JsonObject d){return ExternalContentCompiler.compile(d,"book-test").item();}
    @Test void stackAndTextSurviveCompilationProjectionAndStorage(){
        for(int count:new int[]{1,16,64,99,128,1024,Integer.MAX_VALUE}){
            var d=document(count);var before=d.toString();var item=compile(d);
            assertEquals(count,item.capabilities().stackLimit());assertFalse(item.requiresIndividual());assertTrue(item.events().isEmpty());
            assertEquals("探索日志",item.baseText().name());assertEquals("第一行\n第二行",item.baseText().description());assertEquals(before,d.toString());
            var view=ItemDefinitionProjection.create(item);assertEquals(count,view.capabilities().stackLimit());assertEquals(item.baseText(),view.baseText());
            var copy=CreatorJson.JSON.fromJson(CreatorJson.JSON.toJson(item),ItemBlueprint.class);assertEquals(item,copy);
            assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(49,List.of(item)));
            assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)));
        }
    }
    @Test void invalidCountsAndEventOutletAreRejected(){
        for(int count:new int[]{0,-1})assertThrows(IllegalArgumentException.class,()->compile(document(count)));
        var d=document(16);ExternalBookTextTest.board(d).getAsJsonArray("nodes").get(2).getAsJsonObject().getAsJsonObject("params").addProperty("maxStackSize",1.5);assertThrows(IllegalArgumentException.class,()->compile(d));
        var outlet=document(16);ExternalBookTextTest.board(outlet).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"stack\",\"to\":\"root\",\"port\":\"next\"}"));assertThrows(IllegalArgumentException.class,()->compile(outlet));
    }
    @Test void individualDataCannotBeCombinedAndDefaultsStayCompatible(){
        var d=document(16);ExternalBookTextTest.board(d).getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"wear\",\"type\":\"function\",\"ability\":\"durability\",\"parentId\":\"root\",\"params\":{\"durability\":100}}"));
        ExternalBookTextTest.board(d).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"wear\",\"port\":\"next\",\"mount\":true}"));assertThrows(IllegalArgumentException.class,()->compile(d));
        ExternalBookTextTest.board(d).getAsJsonArray("nodes").get(2).getAsJsonObject().getAsJsonObject("params").addProperty("maxStackSize",1);assertTrue(compile(d).requiresIndividual());
        assertEquals(64,ItemBlueprint.Capabilities.empty().stackLimit());assertFalse(CreatorJson.JSON.toJson(ItemBlueprint.Capabilities.empty()).contains("maxStackSize"));
    }
}
