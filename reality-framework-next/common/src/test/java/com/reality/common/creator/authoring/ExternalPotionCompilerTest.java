package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalPotionCompilerTest {
    @TempDir Path directory;
    @Test void potionFunctionKeepsExplicitDelayAndTargetChecks(){
        for(String delivery:List.of("drink","splash","lingering")){
            var doc=document();var b=board(doc);node(b,"potion").getAsJsonObject("params").addProperty("delivery",delivery);
            String event=delivery.equals("drink")?"potion_drink":delivery.equals("splash")?"potion_hit":"potion_pulse";
            b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"wait\",\"type\":\"trigger\",\"event\":\""+event+"\",\"mounts\":{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"ticks\":7,\"unit\":\"tick\",\"exit\":\"continue\"}}}"));
            for(var raw:b.getAsJsonArray("edges"))if(raw.getAsJsonObject().get("from").getAsString().equals("potion"))raw.getAsJsonObject().addProperty("to","wait");
            b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"wait\",\"to\":\"check\",\"port\":\"next\"}"));
            var definition=item(doc);definition.validatePhysicalItem();var p=definition.events().getFirst();assertNotNull(p.delay());assertEquals(7,p.delay().timer().duration());assertTrue(p.potionInputs());assertNotNull(p.functionSource());
            assertEquals(definition,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(definition),ItemBlueprint.class));
        }
    }
    @Test void potionCombinationsAndTargetClocksKeepTheirRealTypes(){
        for(String mode:List.of("all","ordered")){
            var doc=document();var b=board(doc);node(b,"potion").getAsJsonObject("params").addProperty("delivery","lingering");
            b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"combo\",\"type\":\"trigger\",\"event\":\"potion_pulse\",\"events\":[\"potion_pulse\",\"tick\"],\"eventMode\":\""+mode+"\",\"ticks\":5}"));
            for(var raw:b.getAsJsonArray("edges"))if(raw.getAsJsonObject().get("from").getAsString().equals("potion")){raw.getAsJsonObject().addProperty("from","root");raw.getAsJsonObject().addProperty("to","combo");}
            b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"combo\",\"to\":\"check\",\"port\":\"next\"}"));
            var definition=item(doc);definition.validatePhysicalItem();var p=definition.events().getFirst();assertEquals(List.of(EventType.ON_POTION_PULSE,EventType.INTERVAL),p.combination().events());assertEquals(mode,p.combination().mode());assertNotNull(p.schedule());
            assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(38,List.of(definition)),"new potion flow cannot be hidden in old item format");
        }
    }
    @Test void potionChangeHasAnExplicitTargetWatchAndNoGenericItemTarget(){
        var doc=document();var b=board(doc);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("""
            {"id":"changed","type":"trigger","event":"change","watchMode":"selected","watches":[{"source":"target","ref":"p:x"}]}
            """));
        for(var raw:b.getAsJsonArray("edges"))if(raw.getAsJsonObject().get("from").getAsString().equals("potion"))raw.getAsJsonObject().addProperty("to","changed");
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"changed\",\"to\":\"check\",\"port\":\"next\"}"));
        var definition=item(doc);definition.validatePhysicalItem();var p=definition.events().getFirst();assertTrue(p.potionInputs());assertNotNull(p.sequence());assertEquals(StudioDataInput.Role.TARGET,p.changeWatch().references().getFirst().role());
        assertEquals(definition,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(definition),ItemBlueprint.class));
        for(var raw:b.getAsJsonArray("edges"))if(raw.getAsJsonObject().get("from").getAsString().equals("potion"))raw.getAsJsonObject().addProperty("from","root");
        assertThrows(IllegalArgumentException.class,()->item(doc));
    }
    static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"p:x","domain":"player","initial":20}],"canvas":{"boards":[{"id":"direct","name":"药剂","nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:splash_potion"}},
        {"id":"potion","type":"function","ability":"potion","parentId":"root","params":{"delivery":"splash","radius":4,"duration":100,"pulseTicks":5}},
        {"id":"check","type":"check","mode":"all","priority":1,"conditions":[{"source":"target","ref":"p:x","op":">","rightSource":"actor","right":"p:x"}]},
        {"id":"target","type":"effect","effect":"add","target":"target","ref":"p:x","value":-1}],
        "edges":[{"from":"root","to":"potion","port":"next","mount":true},{"from":"potion","to":"check","port":"next"},{"from":"check","to":"target","port":"yes"}]}]}}}}
        """).getAsJsonObject();}
    @Test void allDeliveriesCompileTypedAbilityAndExplicitTarget(){
        var doc=document();var params=node(board(doc),"potion").getAsJsonObject("params");int index=0;for(var delivery:List.of("drink","splash","lingering")){
            params.addProperty("delivery",delivery);var item=item(doc);assertEquals(delivery,item.capabilities().potion().delivery());assertEquals(List.of(EventType.ON_POTION_DRINK,EventType.ON_POTION_HIT,EventType.ON_POTION_PULSE).get(index++),item.events().getFirst().event());
            var ref=item.events().getFirst().references().stream().filter(r->r.role()==StudioDataInput.Role.TARGET).findFirst().orElseThrow();assertEquals(VariableDomain.PLAYER,ref.source());
            assertEquals(StudioDataInput.Role.TARGET,item.events().getFirst().nodes().stream().filter(n->n.effect()!=null).findFirst().orElseThrow().effect().role());
            assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        }
    }
    @Test void presentPotionIgnoresLegacySwitchAndInvalidTimingNeverPublishes(){
        var doc=document();var expected=item(doc);var n=node(board(doc),"potion");n.addProperty("enabled",false);assertEquals(expected,item(doc));
        n.getAsJsonObject("params").addProperty("pulseTicks",0);assertThrows(IllegalArgumentException.class,()->item(doc));n.getAsJsonObject("params").addProperty("pulseTicks",0.5);assertThrows(IllegalArgumentException.class,()->item(doc));
    }
    @Test void absentTargetNeverPassesEitherMissingOrInverseBranch(){
        var doc=document();var test=node(board(doc),"check").getAsJsonArray("conditions").get(0).getAsJsonObject();test.addProperty("op","missing");
        var item=item(doc);var context=new ExternalCanvasCompilerTest.Context();assertTrue(item.events().getFirst().evaluate(context).isEmpty());
        for(var e:board(doc).getAsJsonArray("edges"))if(e.getAsJsonObject().get("from").getAsString().equals("check"))e.getAsJsonObject().addProperty("port","no");assertTrue(item(doc).events().getFirst().evaluate(context).isEmpty());
    }
    @Test void v10LoadDoesNotRewriteAndFirstRoleSavePreservesExactSource()throws Exception{
        var old=item(ExternalDirectTriggerTest.document());var original="{\"format\":10,\"items\":["+com.reality.common.creator.schema.CreatorJson.JSON.toJson(old)+"]}";var file=directory.resolve("creator-items.json");Files.writeString(file,original);var store=new ItemBlueprintStore(directory);assertEquals(original,Files.readString(file));
        var next=item(document());store.save(next,old,i->{});assertEquals(ItemBlueprintStore.FORMAT,store.catalog().format());assertEquals(next,new ItemBlueprintStore(directory).find(next.id()).orElseThrow());
        try(var files=Files.list(directory)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
    }
}
