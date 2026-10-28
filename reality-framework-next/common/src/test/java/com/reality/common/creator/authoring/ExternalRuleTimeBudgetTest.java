package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasBudgetSources;
import com.reality.core.creator.trigger.CanvasInputKeys;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalRuleTimeBudgetTest {
    @TempDir Path temp;
    public static JsonObject document(){return JsonParser.parseString("""
      {"privateContent":{"studio":{"variables":[{"id":"test:world","domain":"world","initial":0}],"canvas":{"boards":[{"id":"global-budget","name":"规则储量","scope":"event","nodes":[
      {"id":"root","type":"object","kind":"world","props":{}},
      {"id":"input","type":"trigger","event":"interact","mounts":{"budget":{"enabled":true,"id":"test:charge","name":"储量","value":{"mode":"pause_ready","scope":"shared","unit":"tick","interval":10,"increment":0.25,"threshold":1,"capacity":2,"cost":0.5,"initial":0}}}},
      {"id":"check","type":"check","priority":1,"mode":"all","conditions":[{"source":"world","ref":"timer:test:charge","op":">=","right":"number","value":0}]},
      {"id":"out","type":"effect","effect":"add","target":"world","ref":"test:world","value":1},
      {"id":"refill","type":"effect","effect":"add","target":"world","ref":"timer:test:charge","value":0.1}],
      "edges":[{"from":"root","to":"input","port":"next"},{"from":"input","to":"check","port":"next"},{"from":"check","to":"out","port":"yes"},{"from":"check","to":"refill","port":"yes"}]}]}}}}
      """).getAsJsonObject();}
    public static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    public static JsonObject node(JsonObject doc,String id){return board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals(id)).findFirst().orElseThrow();}
    public static ExternalRule rule(JsonObject doc){return ExternalRuleCompiler.compile(doc,"global-budget").rule();}

    @Test void ownsOnePrivateValueAndRoundTripsWithoutAuthorMutation(){
        var doc=document();var original=doc.deepCopy();var result=ExternalRuleCompiler.compile(doc,"global-budget");
        assertEquals(original,doc);assertEquals("shared",result.rule().budget().value().scope());
        assertEquals(List.of("test:world"),result.definitions().stream().map(d->d.id().toString()).toList());
        assertTrue(result.rule().program().events().getFirst().nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().timingValue()));
        assertEquals(result.rule(),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(result.rule()),ExternalRule.class));
        assertEquals(result.rule().budget(),result.rule().enabled(false).generation(8).budget());
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(result.rule().program())),"global timing programs cannot be published as physical items");
        assertThrows(IllegalArgumentException.class,result.rule().program()::validatePhysicalItem);
    }
    @Test void supportsPersonalCombinationWithoutMixingPlayers(){
        var doc=document();var trigger=node(doc,"input");trigger.add("events",JsonParser.parseString("[\"interact\",\"attack\"]"));trigger.addProperty("eventMode","all");
        trigger.getAsJsonObject("mounts").getAsJsonObject("budget").getAsJsonObject("value").addProperty("scope","player");
        node(doc,"check").getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("source","actor");node(doc,"refill").addProperty("target","actor");
        assertEquals("all",rule(doc).combination().mode());
        node(doc,"refill").addProperty("target","world");assertThrows(RuntimeException.class,()->rule(doc));
    }
    @Test void allActualPlayerInputsCanUseBudgetWithoutBorrowingScriptPermissions(){
        for(String event:ExternalRule.PLAYER_EVENTS){
            var doc=document();node(doc,"input").addProperty("event",event);
            if(event.equals("equipment_tick")){assertThrows(IllegalArgumentException.class,()->rule(doc));continue;}
            var r=rule(doc);
            if(com.reality.core.creator.trigger.CanvasInputKeys.playerEvent(ExternalRule.eventType(event))){
                assertNotNull(r.flow(),event);assertEquals(1,r.flow().budgets().size(),event);assertTrue(r.listenedEvents().contains(event),event);
                var source=CanvasBudgetSources.entries(r.flow().programs(),r.flow().budgets());assertEquals(1,source.size(),event);
                assertEquals(event,ExternalRule.eventName(source.values().iterator().next().program().event()));
            }else{assertNotNull(r.budget(),event);assertEquals(event,r.event());}
            assertEquals(r,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(r),ExternalRule.class));
            if(!ExternalRule.JAVASCRIPT_EVENTS.contains(event))assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(21,0,List.of(r)),event);
        }
    }
    @Test void rejectsUnboundDisguisedAndAutomaticUsage(){
        var doc=document();node(doc,"out").addProperty("ref","test:charge");assertThrows(RuntimeException.class,()->rule(doc));
        var other=document();node(other,"refill").addProperty("ref","timer:test:missing");assertThrows(RuntimeException.class,()->rule(other));
        for(String event:List.of("tick","day","change","sustain","enter_range")){
            var automatic=document();node(automatic,"input").addProperty("event",event);assertThrows(RuntimeException.class,()->rule(automatic),event);
        }
        var disabled=document();node(disabled,"input").getAsJsonObject("mounts").getAsJsonObject("budget").addProperty("enabled",false);assertThrows(RuntimeException.class,()->rule(disabled));
    }
    @Test void disabledMountRemainsInAuthorDataButNotInRuntime(){
        var doc=document();node(doc,"input").getAsJsonObject("mounts").getAsJsonObject("budget").addProperty("enabled",false);
        node(doc,"check").getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("ref","test:world");node(doc,"refill").addProperty("ref","test:world");
        var original=doc.deepCopy();assertNull(rule(doc).budget());assertEquals(original,doc);
    }
    @Test void personalBudgetRejectsObserverAndPreservesGlobalTargetAlias(){
        var doc=document();node(doc,"input").getAsJsonObject("mounts").getAsJsonObject("budget").getAsJsonObject("value").addProperty("scope","player");
        var input=node(doc,"check").getAsJsonArray("conditions").get(0).getAsJsonObject();
        input.addProperty("source","observer");node(doc,"refill").addProperty("target","actor");
        assertThrows(RuntimeException.class,()->rule(doc));
        // A global actual-action rule has one player. Its legacy 'target' UI alias means actor.
        input.addProperty("source","target");
        assertTrue(rule(doc).program().events().getFirst().references().stream()
                .allMatch(r->r.role()==null||r.role()==StudioDataInput.Role.ACTOR));
    }
    @Test void versionGateAndFirstUpgradeKeepTheExactOldFile()throws Exception{
        var current=rule(document());assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(14,1,List.of(current)));
        var old=new ExternalRuleStore.Catalog(14,0,List.of());var bytes=com.reality.common.creator.schema.CreatorJson.JSON.toJson(old).getBytes(java.nio.charset.StandardCharsets.UTF_8);var file=temp.resolve("external-rules.json");Files.write(file,bytes);
        var store=new ExternalRuleStore(temp);assertArrayEquals(bytes,Files.readAllBytes(file));store.save(current);assertEquals(ExternalRuleStore.FORMAT,store.catalog().format());
        try(var files=Files.list(temp)){var backup=files.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow();assertArrayEquals(bytes,Files.readAllBytes(backup));}
        assertNotNull(new ExternalRuleStore(temp).catalog().rules().getFirst().budget());
    }
}
