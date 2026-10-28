package com.reality.common.creator.authoring;

import com.reality.core.creator.content.EntityBlueprint;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalEntitySharedAbilitiesTest {
    private static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static JsonObject add(JsonObject doc,String owner,String ability,String params){
        var fn=new JsonObject();String id=owner+"-"+ability;fn.addProperty("id",id);fn.addProperty("type","function");fn.addProperty("parentId",owner);fn.addProperty("ability",ability);fn.add("params",JsonParser.parseString(params));board(doc).getAsJsonArray("nodes").add(fn);
        var edge=new JsonObject();edge.addProperty("from",owner);edge.addProperty("to",id);edge.addProperty("port","next");edge.addProperty("mount",true);board(doc).getAsJsonArray("edges").add(edge);return fn;
    }
    private static EntityBlueprint compile(JsonObject doc){return ExternalContentCompiler.compile(doc,"entity-content").entity();}
    @Test void sharedAbilitiesRoundTripWithoutChangingObserverSelectionOrOwnVariables(){
        var doc=ExternalEntityCompilerTest.document();add(doc,"root","entity_attributes","{\"movementMultiplier\":1.5,\"armorBonus\":8,\"toughnessBonus\":2,\"knockbackResistanceBonus\":0.25,\"followRangeBonus\":16}");add(doc,"root","entity_ai","{\"aiMode\":\"follow\",\"aiRange\":40,\"stopDistance\":3,\"aiSpeed\":1.2,\"attackIntervalTicks\":30}");
        var before=doc.deepCopy();var entity=compile(doc);assertEquals(before,doc);assertEquals(1.5,entity.sharedAbilities().attributes().movementMultiplier());assertEquals(8,entity.sharedAbilities().attributes().armorBonus());assertEquals("follow",entity.sharedAbilities().ai().mode());assertEquals(30,entity.sharedAbilities().ai().attackIntervalTicks());
        assertEquals("minecraft:pig",entity.canvas().resolve("","",ExternalEntityCompilerTest.context(50,true)).appearance());assertEquals("minecraft:villager",entity.canvas().resolve("","",ExternalEntityCompilerTest.context(10,true)).appearance());assertEquals(1d,entity.initialValues().get("entityqa:charge"));
        assertEquals(entity,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity),EntityBlueprint.class));
    }
    @Test void absentSubcardsLeaveLegacySerializationUntouchedAndPresentCardsIgnoreOldSwitches(){
        var doc=ExternalEntityCompilerTest.document();var legacy=compile(doc);assertNull(legacy.sharedAbilities());assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJson(legacy).contains("sharedAbilities"));
        add(doc,"root","entity_attributes","{}").addProperty("enabled",false);add(doc,"root","entity_ai","{\"aiMode\":\"flee\"}").addProperty("enabled",false);assertEquals("flee",compile(doc).sharedAbilities().ai().mode());
        assertEquals(legacy,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(legacy),EntityBlueprint.class));
    }
    @Test void severalViewsCannotCompeteOverTheRealBody(){
        for(String ability:List.of("entity_attributes","entity_ai")){
            var doc=ExternalEntityCompilerTest.document();add(doc,"root",ability,"{}");var second=add(doc,"changed",ability,"{}");assertNotNull(compile(doc).sharedAbilities());
            second.getAsJsonObject("params").addProperty(ability.equals("entity_ai")?"aiRange":"armorBonus",7);var error=assertThrows(IllegalArgumentException.class,()->compile(doc));assertTrue(error.getMessage().contains("同一生物"));
            second.addProperty("enabled",false);assertThrows(IllegalArgumentException.class,()->compile(doc),"The retired switch cannot bypass shared-body conflict validation");
        }
    }
    @Test void unknownOutletsAndParameterErrorsFailInsteadOfSilentlyDiscarding(){
        var doc=ExternalEntityCompilerTest.document();var fn=add(doc,"root","entity_ai","{\"attackIntervalTicks\":1.5}");assertThrows(IllegalArgumentException.class,()->compile(doc));
        fn.add("params",JsonParser.parseString("{\"aiMode\":\"invented\"}"));assertThrows(IllegalArgumentException.class,()->compile(doc));fn.add("params",JsonParser.parseString("{\"invented\":1}"));assertThrows(IllegalArgumentException.class,()->compile(doc));fn.add("params",new JsonObject());
        var edge=new JsonObject();edge.addProperty("from",fn.get("id").getAsString());edge.addProperty("to","changed");edge.addProperty("port","next");board(doc).getAsJsonArray("edges").add(edge);assertThrows(IllegalArgumentException.class,()->compile(doc));
    }
    @Test void allRealModesCompileAndChangesParticipateInDefinitionIdentity(){
        var doc=ExternalEntityCompilerTest.document();var fn=add(doc,"root","entity_ai","{}");var nativeDefinition=compile(doc);
        for(String mode:List.of("stationary","follow","flee")){fn.getAsJsonObject("params").addProperty("aiMode",mode);var changed=compile(doc);assertEquals(nativeDefinition.id(),changed.id());assertNotEquals(nativeDefinition,changed);assertEquals(mode,changed.sharedAbilities().ai().mode());}
    }
}
