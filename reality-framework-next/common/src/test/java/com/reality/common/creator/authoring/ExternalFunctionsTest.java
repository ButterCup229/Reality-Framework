package com.reality.common.creator.authoring;

import com.google.gson.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class ExternalFunctionsTest {
    @Test void foodParametersAreIndependentAndOldDraftDefaultsRemainCompatible(){
        var f=JsonParser.parseString("{\"ability\":\"eat\",\"enabled\":true,\"params\":{\"food\":4}}").getAsJsonObject();
        var old=ExternalFunctions.capabilities(List.of(f)).food();assertEquals(32,old.useTicks());assertTrue(old.consumeItem());assertFalse(old.alwaysEdible());
        var p=f.getAsJsonObject("params");p.addProperty("saturation",1.5);p.addProperty("useTicks",4);p.addProperty("alwaysEdible",true);p.addProperty("consumeItem",false);
        var food=ExternalFunctions.capabilities(List.of(f)).food();assertEquals(4,food.useTicks());assertEquals(1.5f,food.saturation());assertTrue(food.alwaysEdible());assertFalse(food.consumeItem());
        p.addProperty("useTicks",1.5);assertThrows(IllegalArgumentException.class,()->ExternalFunctions.capabilities(List.of(f)));p.addProperty("useTicks",0);assertThrows(IllegalArgumentException.class,()->ExternalFunctions.capabilities(List.of(f)));
        p.addProperty("useTicks",4);p.addProperty("saturation",Double.MAX_VALUE);assertThrows(IllegalArgumentException.class,()->ExternalFunctions.capabilities(List.of(f)));
    }
    @Test void multipleMountedFunctionsCompileWithoutFoldingBehaviorIntoAppearance(){var doc=ExternalContentCompilerTest.document();var b=ExternalContentCompilerTest.board(doc);
        var definitions=new JsonArray();definitions.add(JsonParser.parseString("{\"id\":\"fn:world\",\"domain\":\"world\",\"name\":\"世界值\",\"initial\":0}"));doc.getAsJsonObject("privateContent").getAsJsonObject("studio").add("variables",definitions);
        for(String ability:List.of("use_air","attack","tick","durability")){
            var f=new JsonObject();f.addProperty("id",ability);f.addProperty("type","function");f.addProperty("ability",ability);f.addProperty("enabled",true);f.addProperty("parentId","root");var p=new JsonObject();if(ability.equals("attack"))p.addProperty("damage",9.5);if(ability.equals("durability")){p.addProperty("durability",123.5);p.addProperty("attackCost",0.5);}f.add("params",p);b.getAsJsonArray("nodes").add(f);b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\""+ability+"\",\"port\":\"next\",\"mount\":true}"));
            if(!ability.equals("durability")){b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"out_"+ability+"\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"world\",\"ref\":\"fn:world\",\"value\":1}"));b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+ability+"\",\"to\":\"out_"+ability+"\",\"port\":\"next\"}"));}
        }
        var product=ExternalContentCompiler.compile(doc,"board");var resolved=product.item().resolve(new ExternalCanvasCompilerTest.Context());assertEquals(9.5,resolved.capabilities().attackDamage());assertEquals(123.5,resolved.capabilities().durability().durability());assertEquals(3,product.item().events().size());assertNotNull(product.item().events().stream().filter(e->e.event()==EventType.INTERVAL).findFirst().orElseThrow().schedule());assertEquals(product.item(),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(product.item()),com.reality.core.creator.content.ItemBlueprint.class));
    }
}
