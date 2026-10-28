package com.reality.common.creator.authoring;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalContentCompilerTest {
    static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"canvas":{"boards":[{"id":"board","name":"可食泥土","kind":"item","form":"held","nodes":[{"id":"root","type":"object","kind":"item","entry":true,"name":"泥土","props":{"appearance":"minecraft:dirt","handSkin":"minecraft:dirt"},"values":{}}],"edges":[],"values":{}}]}}}}
        """).getAsJsonObject();}
    static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    @Test void stableIdentityAndEdibleCapabilityAreCompiledWithoutChangingDraft(){
        var d=document();var b=board(d);b.getAsJsonArray("nodes").add(JsonParser.parseString("""
            {"id":"eat","type":"function","ability":"eat","enabled":true,"parentId":"root","params":{"food":7}}
            """));b.getAsJsonArray("edges").add(JsonParser.parseString("""
            {"from":"root","to":"eat","port":"next","mount":true}
            """));var original=d.deepCopy();
        var a=ExternalContentCompiler.compile(d,"board");var z=ExternalContentCompiler.compile(d,"board");
        assertEquals(a.id(),z.id());assertEquals(7,a.item().capabilities().food().nutrition());assertEquals(original,d);
    }
    @Test void rejectsUnpublishedRulesAndPlacedBranchesInsteadOfGivingMisleadingSnapshot(){
        for(String node:new String[]{"{\"id\":\"check\",\"type\":\"check\",\"name\":\"理智检查\"}","{\"id\":\"place\",\"type\":\"function\",\"ability\":\"place\"}","{\"id\":\"block\",\"type\":\"object\",\"kind\":\"block\"}"}){
            var d=document();board(d).getAsJsonArray("nodes").add(JsonParser.parseString(node));
            assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(d,"board"));
        }
    }
    @Test void rejectsCustomModelsAndOwnValues(){
        var d=document();var root=board(d).getAsJsonArray("nodes").get(0).getAsJsonObject();
        root.getAsJsonObject("props").addProperty("modelAsset","asset1");
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(d,"board"));
        root.getAsJsonObject("props").remove("modelAsset");root.getAsJsonObject("values").addProperty("item.x",1);
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(d,"board"));
    }
    @Test void disabledDraftCompilesUnchangedForApplicationAndStillValidatesContent(){
        for(String kind:new String[]{"item","block","entity"}){
            var d=document();var b=board(d);var root=b.getAsJsonArray("nodes").get(0).getAsJsonObject();
            root.addProperty("kind",kind);root.getAsJsonObject("props").addProperty("appearance",kind.equals("entity")?"minecraft:pig":"minecraft:dirt");
            var expected=ExternalContentCompiler.compile(d,"board");
            b.addProperty("enabled",false);var original=d.deepCopy();
            assertEquals(expected,ExternalContentCompiler.compile(d,"board"),kind+" compilation is independent of runtime activation");
            assertEquals(original,d,"application must not enable or rewrite the draft");
            root.getAsJsonObject("props").addProperty("modelAsset","missing-asset");
            assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(d,"board"),"disabled content still undergoes validation");
        }
    }
    @Test void entityProductStaysAnEntityAndWorldRulesCannotBecomeItems(){
        var d=document();var root=board(d).getAsJsonArray("nodes").get(0).getAsJsonObject();
        root.addProperty("kind","entity");root.getAsJsonObject("props").addProperty("appearance","minecraft:sheep");
        var product=ExternalContentCompiler.compile(d,"board");assertEquals("entity",product.kind());assertNull(product.item());
        root.addProperty("kind","world");assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(d,"board"));
    }
    @Test void foodRequiresExactlyOneRealMountEdge(){
        var d=document();var b=board(d);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("""
            {"id":"eat","type":"function","ability":"eat","enabled":true,"parentId":"root","params":{"food":7}}
            """));
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(d,"board"));
        var mount=JsonParser.parseString("""
            {"from":"root","to":"eat","port":"next","mount":true}
            """);
        b.getAsJsonArray("edges").add(mount);assertNotNull(ExternalContentCompiler.compile(d,"board").item().capabilities().food());
        b.getAsJsonArray("edges").add(mount.deepCopy());assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(d,"board"));
    }
    @Test void independentDroppedFormAndFractionalNutritionAreNotSilentlyIgnored(){
        var d=document();board(d).addProperty("ownerId","owner");
        d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").add(JsonParser.parseString("{\"id\":\"ground\",\"ownerId\":\"owner\",\"form\":\"ground\"}"));
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(d,"board"));
        var clean=document();board(clean).getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"eat\",\"type\":\"function\",\"ability\":\"eat\",\"parentId\":\"root\",\"params\":{\"food\":1.5}}"));
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(clean,"board"));
    }
}
