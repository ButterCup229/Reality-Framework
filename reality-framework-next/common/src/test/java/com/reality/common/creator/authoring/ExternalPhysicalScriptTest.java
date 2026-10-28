package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionProjection;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.common.creator.script.PhysicalScriptPrograms;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalPhysicalScriptTest {
    static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"physical:score","domain":"player","initial":10},{"id":"physical:world","domain":"world","initial":20},{"id":"physical:charge","domain":"item","initial":5}],"canvas":{"boards":[{"id":"physical-code","name":"真实代码物品","form":"held","values":{"physical:charge":5},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
        {"id":"use","type":"function","ability":"use_air","parentId":"root","enabled":true,"params":{}},
        {"id":"out","type":"effect","effect":"add","target":"actor","ref":"physical:score","value":1},
        {"id":"code","type":"script","language":"javascript","enabled":true,"published":"actor.add('physical:score', 2); world.add('physical:world', 3); self.add('physical:charge', -1);","permissions":{"actor":{"read":["physical:score"],"write":["physical:score"]},"world":{"read":["physical:world"],"write":["physical:world"]},"self":{"read":["physical:charge"],"write":["physical:charge"]}}}],
        "edges":[{"from":"root","to":"use","port":"next","mount":true},{"from":"use","to":"out","port":"next"},{"from":"use","to":"code","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    static JsonObject node(JsonObject d,String id){return board(d).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->id.equals(n.get("id").getAsString())).findFirst().orElseThrow();}
    static ExternalContentCompiler.Product compile(JsonObject d){return ExternalContentCompiler.compile(d,"physical-code");}
    @Test void ordinaryPhysicalSourceCompilesWithoutMutatingDraftAndCannotDowngradeStorage(){
        var d=document();var original=d.deepCopy();var p=compile(d);assertEquals(original,d);assertEquals(1,PhysicalScriptPrograms.scripts(p).size());assertTrue(p.item().requiresIndividual());assertTrue(p.item().events().getFirst().nodes().stream().anyMatch(n->n.script()!=null));
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(39,List.of(p.item())));assertEquals(1,new ItemBlueprintStore.Catalog(40,List.of(p.item())).items().size());
        var restored=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p.item()),ItemBlueprint.class);assertEquals(p.item(),restored);
        assertEquals(p.item().events().getFirst().toString(),restored.events().getFirst().toString(),"code progress signatures remain stable across serialization");
        String hash=ItemDefinitionSnapshotStore.fingerprint(p.item());assertThrows(IllegalArgumentException.class,()->new ItemDefinitionSnapshotStore.Entry(17,hash,p.id(),p.item()));
        assertDoesNotThrow(()->new ItemDefinitionSnapshotStore.Entry(18,hash,p.id(),p.item()));
    }
    @Test void potionAutomaticCombinationsRetainTheActualTargetAuthority(){
        for(String event:List.of("potion_hit","potion_pulse")){
            var d=document();var use=node(d,"use");use.addProperty("type","trigger");use.remove("ability");use.remove("parentId");use.remove("params");use.addProperty("event",event);board(d).getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");
            use.add("events",JsonParser.parseString("[\""+event+"\",\"tick\"]"));use.addProperty("eventMode","all");use.addProperty("ticks",100);
            node(d,"code").getAsJsonObject("permissions").add("target",JsonParser.parseString("{\"read\":[\"physical:score\"],\"write\":[\"physical:score\"]}"));
            var before=d.deepCopy();var item=compile(d).item();assertEquals(before,d);
            assertTrue(item.events().getFirst().potionInputs());assertTrue(item.events().getFirst().periodicCombination());
            assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        }
        var d=document();node(d,"code").getAsJsonObject("permissions").add("observer",new JsonObject());assertThrows(IllegalArgumentException.class,()->compile(d));
    }
    @Test void explicitFunctionDelayOwnsOneGateEvenWhenCodeAndOrdinaryOutputsShareIt(){
        for(String event:List.of("use_air","eat","potion_drink","potion_hit","potion_pulse")){
            var d=document();var b=board(d);var use=node(d,"use");
            if(event.startsWith("potion_")){use.addProperty("ability","potion");use.add("params",JsonParser.parseString("{\"delivery\":\""+switch(event){case "potion_drink"->"drink";case "potion_hit"->"splash";default->"lingering";}+"\"}"));}
            else{use.addProperty("ability",event);if(event.equals("eat"))use.add("params",JsonParser.parseString("{\"food\":1}"));}
            var wait=JsonParser.parseString("{\"id\":\"wait\",\"type\":\"trigger\",\"mounts\":{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}}").getAsJsonObject();wait.addProperty("event",event);b.getAsJsonArray("nodes").add(wait);
            for(var raw:b.getAsJsonArray("edges"))if(raw.getAsJsonObject().get("from").getAsString().equals("use"))raw.getAsJsonObject().addProperty("from","wait");
            b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"use\",\"to\":\"wait\",\"port\":\"next\"}"));
            var p=compile(d).item().events().getFirst();assertNotNull(p.delay(),event);assertEquals(5,p.delay().timer().duration());assertEquals(1,p.nodes().stream().filter(com.reality.core.creator.trigger.CanvasEventProgram.Node::trigger).count());
        }
    }
    @Test void misplacedFunctionTimingCannotSilentlyPublishAsImmediate(){
        var d=document();node(d,"use").add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}"));
        var before=d.deepCopy();assertTrue(assertThrows(IllegalArgumentException.class,()->compile(d)).getMessage().contains("触发卡"));assertEquals(before,d);
    }
    @Test void automaticHeldInputsCompileThroughTheSameReadyOutputBoundary(){
        for(String event:List.of("tick","change","eat","equip","unequip","equipment_tick","block_hit","pickup","drop","place","break","potion_drink","potion_hit","potion_pulse")){
            var d=document();var use=node(d,"use");use.addProperty("type","trigger");use.remove("ability");use.remove("parentId");use.remove("params");use.addProperty("event",event);
            if(event.equals("tick"))use.addProperty("ticks",100);
            else if(event.equals("change")){use.addProperty("watchMode","selected");use.add("watches",JsonParser.parseString("[{\"source\":\"self\",\"ref\":\"physical:charge\"}]"));}
            board(d).getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");
            assertEquals(1,PhysicalScriptPrograms.scripts(compile(d)).size());
        }
    }
    static JsonObject groundDocument(String event){
        var d=document();var held=board(d);held.addProperty("ownerId","both");
        var ground=held.deepCopy();ground.addProperty("id","ground");ground.addProperty("form","ground");
        var nodes=ground.getAsJsonArray("nodes");var trigger=nodes.get(1).getAsJsonObject();trigger.addProperty("type","trigger");trigger.remove("ability");trigger.remove("parentId");trigger.remove("params");trigger.addProperty("event",event);trigger.addProperty("ticks",100);
        if(event.equals("change")){trigger.addProperty("watchMode","selected");trigger.add("watches",JsonParser.parseString("[{\"source\":\"world\",\"ref\":\"physical:world\"}]"));}
        ground.getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");var code=nodes.get(3).getAsJsonObject();code.getAsJsonObject("permissions").remove("actor");code.addProperty("published","world.add('physical:world', 3); self.add('physical:charge', -1);");
        nodes.get(2).getAsJsonObject().addProperty("target","self");nodes.get(2).getAsJsonObject().addProperty("ref","physical:charge");
        d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").add(ground);return d;
    }
    @Test void groundScriptsSharePhysicalIdentityButHaveNoBorrowedPlayerPermissions(){
        for(String event:List.of("tick","change")){
            var d=groundDocument(event);var before=d.deepCopy();var product=compile(d);var item=product.item();
            assertEquals(before,d);assertEquals(2,PhysicalScriptPrograms.scripts(product).size());
            var program=item.events().stream().filter(p->item.ground().nodes().stream().anyMatch(n->n.id().equals(p.owner()))).findFirst().orElseThrow();
            assertTrue(item.automaticAllowed(program,ItemBlueprint.Form.GROUND));assertFalse(item.automaticAllowed(program,ItemBlueprint.Form.HELD));
            assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
            var ground=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(1).getAsJsonObject();
            ground.getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("permissions").add("actor",JsonParser.parseString("{\"read\":[\"physical:score\"]}"));
            assertThrows(IllegalArgumentException.class,()->compile(d),"even a read-only historical actor is unavailable on the ground");
        }
    }
    @Test void publicProjectionDoesNotExposeCodePermissionsOrInitialValues(){
        var p=compile(document());var view=ItemDefinitionProjection.create(p.item());String wire=com.reality.common.creator.schema.CreatorJson.JSON.toJson(view);
        assertTrue(ItemDefinitionProjection.isPublic(view));assertFalse(wire.contains("physical:score"));assertFalse(wire.contains("permissions"));assertFalse(wire.contains("self.add"));assertTrue(p.item().events().getFirst().nodes().stream().anyMatch(n->n.script()!=null));
    }
    @Test void immediateTargetCodeHasAnActualRoleAndStatusOnlyCannotBypassDelayProtection(){
        var d=document();var t=node(d,"use");t.addProperty("type","trigger");t.addProperty("event","attack");t.remove("ability");t.remove("parentId");t.remove("params");board(d).getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");
        node(d,"code").getAsJsonObject("permissions").add("target",JsonParser.parseString("{\"nativeStatuses\":[\"minecraft:glowing\"]}"));
        assertDoesNotThrow(()->compile(d));
        t.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}"));
        assertThrows(IllegalArgumentException.class,()->compile(d),"native-status-only permissions still reference the transient target");
    }
    @Test void ordinaryActionCombinationsAndConsecutiveInputsKeepCodeAsAReadyProposal(){
        var d=document();var b=board(d);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"trigger\",\"type\":\"trigger\",\"event\":\"use_air\",\"events\":[\"use_air\",\"attack\"],\"eventMode\":\"all\"}"));
        b.getAsJsonArray("edges").get(1).getAsJsonObject().addProperty("from","trigger");b.getAsJsonArray("edges").get(2).getAsJsonObject().addProperty("from","trigger");b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"trigger\",\"port\":\"next\"}"));
        var item=compile(d).item();assertTrue(item.events().getFirst().combination().persistent());
        var loaded=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class);assertEquals(item.events().getFirst().toString(),loaded.events().getFirst().toString());
        var trigger=node(d,"trigger");trigger.remove("events");trigger.remove("eventMode");b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"attack-step\",\"type\":\"trigger\",\"event\":\"attack\"}"));
        b.getAsJsonArray("edges").get(1).getAsJsonObject().addProperty("from","attack-step");b.getAsJsonArray("edges").get(2).getAsJsonObject().addProperty("from","attack-step");b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"trigger\",\"to\":\"attack-step\",\"port\":\"next\"}"));
        assertEquals(2,compile(d).item().events().getFirst().sequence().stages().size());
    }
}
