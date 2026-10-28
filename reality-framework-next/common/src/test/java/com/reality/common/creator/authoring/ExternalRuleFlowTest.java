package com.reality.common.creator.authoring;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.rule.ExternalRuleFlowPlanner;
import com.reality.common.creator.rule.ExternalRuleProgressStore;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner;
import com.reality.common.creator.trigger.CanvasTimeBudgetRuntime;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasBudgetSources;
import com.reality.core.creator.trigger.CanvasRegion;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalRuleFlowTest {
    @TempDir Path temp;
    public static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"test:san","name":"SAN","domain":"player","initial":30},{"id":"test:count","name":"结果","domain":"world","initial":0}],"canvas":{"boards":[{"id":"flow","name":"连续规则","scope":"event","nodes":[
        {"id":"root","type":"object","kind":"world","props":{}},
        {"id":"use","type":"trigger","event":"use"},
        {"id":"check","type":"check","priority":5,"mode":"all","conditions":[{"source":"actor","ref":"test:san","op":"<=","right":"number","value":20}]},
        {"id":"attack","type":"trigger","event":"attack"},
        {"id":"out","type":"effect","effect":"add","target":"world","ref":"test:count","value":1}],
        "edges":[{"from":"root","to":"use","port":"next"},{"from":"use","to":"check","port":"next"},{"from":"check","to":"attack","port":"yes"},{"from":"attack","to":"out","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    public static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    public static JsonObject node(JsonObject d,String id){return board(d).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals(id)).findFirst().orElseThrow();}
    public static ExternalRule rule(JsonObject d){return ExternalRuleCompiler.compile(d,"flow").rule().generation(1);}
    public static class Input implements StudioDataInput.Context{
        public double san=15;public String dimension="minecraft:overworld";public Set<UUID> sources;
        public boolean available(VariableDomain d){return true;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.of(id.toString().equals("test:san")?san:0);}
        public OptionalDouble builtin(VariableDomain d,String k){return OptionalDouble.empty();}
        public CanvasRegion.Position position(String s){return new CanvasRegion.Position(0,0,0,dimension);}
        public boolean eventSource(UUID id){return sources==null||sources.contains(id);}
    }
    public static ExternalRuleFlowPlanner.Plan input(ExternalRule r,List<ExternalRuleProgressStore.Entry> state,Input c,EventType event,long now){return ExternalRuleFlowPlanner.accept(r,state,event,event+":"+now,now,now,c.dimension,c,UUID.fromString("00000000-0000-0000-0000-000000000001"),new CanvasSequenceBudgetPlanner(now,id->null));}
    @Test void realEventsOneRuleVersionBoundaryAndDraftPreserved()throws Exception{
        var d=document();var original=d.deepCopy();var r=rule(d);assertEquals(original,d);assertNotNull(r.flow());assertTrue(r.program().events().isEmpty());assertEquals(List.of("use","attack"),r.listenedEvents());
        assertEquals(r,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(r),ExternalRule.class));assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(19,1,List.of(r)));
        var store=new ExternalRuleStore(temp);store.save(r);store.save(r.enabled(false));var saved=new ExternalRuleStore(temp).catalog();assertEquals(1,saved.rules().size());assertFalse(saved.rules().getFirst().enabled());assertNotNull(saved.rules().getFirst().flow());
    }
    @Test void guardsAreLiveAndPlayersDoNotCombineAfterReload()throws Exception{
        var r=rule(document());var c=new Input();var a=UUID.randomUUID();var b=UUID.randomUUID();var store=new ExternalRuleProgressStore(temp);
        var first=input(r,List.of(),c,EventType.ON_USE_COMPLETE,1);assertTrue(first.effects().isEmpty());
        store.commitFlows(r,List.of(new ExternalRuleProgressStore.FlowChange(a,List.of(),first.entries())),()->{},false);
        assertTrue(input(r,store.flowEntries(r,b),c,EventType.ON_DAMAGE,2).effects().isEmpty());
        var restored=new ExternalRuleProgressStore(temp).flowEntries(r,a);c.san=30;
        assertTrue(input(r,restored,c,EventType.ON_DAMAGE,3).effects().isEmpty());c.san=10;
        assertTrue(input(r,restored,c,EventType.INTERVAL,4).effects().isEmpty());
        var success=input(r,restored,c,EventType.ON_DAMAGE,5);assertEquals(1,success.effects().size());assertTrue(input(r,success.entries(),c,EventType.ON_DAMAGE,6).effects().isEmpty());
    }
    @Test void eachStepKeepsOwnDimensionAndClock(){
        var d=document();node(d,"use").addProperty("event","leave");node(d,"use").addProperty("dimension","minecraft:the_nether");var r=rule(d);var c=new Input();
        assertTrue(input(r,List.of(),c,EventType.ON_LEAVE_DIMENSION,1).entries().isEmpty());c.dimension="minecraft:the_nether";
        var first=input(r,List.of(),c,EventType.ON_LEAVE_DIMENSION,2);c.dimension="minecraft:overworld";
        assertEquals(1,input(r,first.entries(),c,EventType.ON_DAMAGE,3).effects().size(),"previous step dimension is not rechecked at the later action");
        node(d,"use").addProperty("event","tick");node(d,"use").remove("dimension");node(d,"use").addProperty("ticks",3);node(d,"attack").addProperty("event","tick");node(d,"attack").addProperty("ticks",11);r=rule(d);var p=r.flow().programs().getFirst();
        c.sources=Set.of(p.sequence().stages().getFirst().source().id());first=input(r,List.of(),c,EventType.INTERVAL,3);assertEquals(1,first.entries().getFirst().state().cursor());
        c.sources=Set.of(p.sequence().stages().getLast().source().id());assertEquals(1,input(r,first.entries(),c,EventType.INTERVAL,11).effects().size());
    }
    @Test void intermediateAndFinalWaitsDoNotManufactureAnAction()throws Exception{
        var d=document();node(d,"use").add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}"));
        node(d,"attack").add("mounts",node(d,"use").get("mounts").deepCopy());var r=rule(d);var c=new Input();var first=input(r,List.of(),c,EventType.ON_USE_COMPLETE,1);
        assertEquals(0,first.entries().getFirst().pending().stage());assertTrue(input(r,first.entries(),c,EventType.ON_DAMAGE,2).effects().isEmpty());
        var ready=ExternalRuleFlowPlanner.waits(r,first.entries(),6,c);assertTrue(ready.effects().isEmpty());assertNull(ready.entries().getFirst().state().readyAt());
        var last=input(r,ready.entries(),c,EventType.ON_DAMAGE,7);assertTrue(last.effects().isEmpty());assertNull(last.entries().getFirst().pending().stage());c.san=40;
        assertEquals(1,ExternalRuleFlowPlanner.waits(r,last.entries(),12,c).effects().size(),"accepted terminal delay retains its prefix");
    }
    @Test void stepChargeIsSharedByFanoutAndNeverRefundedByLaterCancellation(){
        var d=document();var mounts=JsonParser.parseString("""
            {"budget":{"enabled":true,"id":"test:credit","name":"储量","value":{"mode":"pause_ready","scope":"player","unit":"tick","interval":100,"increment":1,"threshold":1,"capacity":1,"cost":1,"initial":1}},
             "range":{"enabled":true,"mode":"inside","region":{"subject":"actor","shape":"dimension","origin":"fixed","dimension":"minecraft:overworld"}},
             "timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":5,"exit":"cancel"}}
            """).getAsJsonObject();node(d,"use").add("mounts",mounts);
        var out=node(d,"out").deepCopy();out.addProperty("id","early");board(d).getAsJsonArray("nodes").add(out);board(d).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"use\",\"to\":\"early\",\"port\":\"next\"}"));
        var r=rule(d);var sources=CanvasBudgetSources.entries(r.flow().programs(),r.flow().budgets());assertEquals(1,sources.size());var source=sources.entrySet().iterator().next();
        var clock=new CanvasTimeBudgetRuntime(source.getKey(),"one",source.getValue().binding().value(),source.getValue().program().combination(),0,null,s->{});var person=UUID.randomUUID();var funding=new CanvasSequenceBudgetPlanner(1,id->clock);var c=new Input();
        var plan=ExternalRuleFlowPlanner.accept(r,List.of(),EventType.ON_USE_COMPLETE,"one",1,1,c.dimension,c,person,funding);
        var writes=funding.writes(List.of(),s->null,VariableDomain.WORLD,person,null,id->Optional.empty());assertEquals(1,writes.size());new CanvasEffectEngine().apply(writes);assertEquals(0,clock.balance(person,1).balance().doubleValue());
        c.dimension="minecraft:the_nether";var cancelled=ExternalRuleFlowPlanner.waits(r,plan.entries(),2,c);assertTrue(cancelled.effects().isEmpty());assertTrue(cancelled.entries().stream().allMatch(e->e.pending()==null));assertEquals(0,clock.balance(person,2).balance().doubleValue());
    }
    @Test void failedCurrentTransactionRestoresProgressAndUncertainOneNeverReplays()throws Exception{
        var r=rule(document());var c=new Input();var person=UUID.randomUUID();var store=new ExternalRuleProgressStore(temp);var first=input(r,List.of(),c,EventType.ON_USE_COMPLETE,1);
        var changes=List.of(new ExternalRuleProgressStore.FlowChange(person,List.of(),first.entries()));
        assertThrows(IllegalArgumentException.class,()->store.commitFlows(r,changes,()->{throw new IllegalArgumentException("rejected");},true));assertTrue(new ExternalRuleProgressStore(temp).flowEntries(r,person).isEmpty());
        assertThrows(IllegalStateException.class,()->store.commitFlows(r,changes,()->{var e=new IllegalArgumentException("hook");e.addSuppressed(new IllegalStateException("rollback"));throw e;},true));
        var saved=new ExternalRuleProgressStore(temp).flowEntries(r,person);assertEquals("EXECUTING",saved.getFirst().status());assertThrows(IllegalStateException.class,()->input(r,saved,c,EventType.ON_DAMAGE,2));
    }
}
