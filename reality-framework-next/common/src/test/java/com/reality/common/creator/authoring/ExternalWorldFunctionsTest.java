package com.reality.common.creator.authoring;

import com.reality.common.creator.effect.CanvasEffectBatch;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.effect.WorldActionTarget;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.rule.CanvasWorldAction;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.holder.*;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalWorldFunctionsTest {
    static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"world","name":"世界设置","scope":"event","nodes":[
        {"id":"root","type":"object","kind":"world","props":{}},
        {"id":"event","type":"trigger","event":"attack"},
        {"id":"clock","name":"时间","type":"function","ability":"world_time","parentId":"root","enabled":true,"params":{"timeAction":"add","timeValue":500,"cycle":false}},
        {"id":"weather","type":"function","ability":"world_weather","parentId":"root","enabled":true,"params":{"weather":"thunder","weatherDuration":200}}],
        "edges":[{"from":"root","to":"event","port":"next"},{"from":"root","to":"clock","port":"next","mount":true},{"from":"root","to":"weather","port":"next","mount":true},{"from":"event","to":"clock","port":"next"},{"from":"event","to":"weather","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    static JsonObject board(JsonObject d){return ExternalRuleFlowTest.board(d);}
    static JsonObject node(JsonObject d,String id){return ExternalRuleFlowTest.node(d,id);}
    static ExternalRule rule(JsonObject d){return ExternalRuleCompiler.compile(d,"world").rule().generation(1);}
    static CanvasEventProgram.Effect action(String source,CanvasWorldAction a,int priority){return new CanvasEventProgram.Effect("world",VariableDomain.WORLD,null,0,priority,null,source,null,null,null,null,a);}
    @Test void mountsDoNotExecuteAndDraftIsPreserved(){
        var d=document();var before=d.deepCopy();var r=rule(d);assertEquals(before,d);assertEquals(List.of("attack"),r.listenedEvents());
        var input=new ExternalRuleFlowTest.Input();assertTrue(ExternalRuleFlowTest.input(r,List.of(),input,EventType.INTERVAL,1).effects().isEmpty());
        var effects=ExternalRuleFlowTest.input(r,List.of(),input,EventType.ON_DAMAGE,2).effects();assertEquals(2,effects.size());
        var values=CanvasWorldAction.resolve(effects);assertEquals(500,values.get("time").number());assertFalse(values.get("rule:doDaylightCycle").flag());assertEquals("thunder",values.get("weather").text());
        assertEquals(r,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(r),ExternalRule.class));assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(20,1,List.of(r)));
    }
    @Test void missingTriggerAndLegacyApplyAreRejectedWithoutRewritingDraft(){
        var d=document();var edges=board(d).getAsJsonArray("edges");edges.remove(3);var before=d.deepCopy();var missing=d;assertThrows(IllegalArgumentException.class,()->rule(missing));assertEquals(before,d);
        d=document();node(d,"event").addProperty("event","world_apply");var old=d;assertThrows(IllegalArgumentException.class,()->rule(old));
        d=document();board(d).getAsJsonArray("edges").get(3).getAsJsonObject().addProperty("from","root");var passive=d;assertThrows(IllegalArgumentException.class,()->rule(passive));
    }
    @Test void presentWorldEventKeepsItsIdentityAndIgnoresLegacySwitch(){
        var d=document();var event=node(d,"event");event.addProperty("type","function");event.remove("event");event.addProperty("ability","world_event");event.addProperty("parentId","root");event.addProperty("enabled",true);event.add("params",JsonParser.parseString("{\"worldEvent\":\"weather_change\",\"dimension\":\"minecraft:overworld\"}"));
        board(d).getAsJsonArray("edges").get(0).getAsJsonObject().addProperty("mount",true);board(d).addProperty("scope","world");var r=rule(d);assertEquals(List.of("weather_change"),r.listenedEvents());
        var c=new ExternalRuleFlowTest.Input();assertEquals(2,ExternalRuleFlowTest.input(r,List.of(),c,EventType.WEATHER_CHANGED,1).effects().size());c.dimension="minecraft:the_nether";assertTrue(ExternalRuleFlowTest.input(r,List.of(),c,EventType.WEATHER_CHANGED,2).effects().isEmpty());
        event.addProperty("enabled",false);r=rule(d);c.dimension="minecraft:overworld";assertEquals(2,ExternalRuleFlowTest.input(r,List.of(),c,EventType.WEATHER_CHANGED,3).effects().size());
        for(String name:List.of("world_load","weather_change","die","equipment_tick","block_hit","potion_drink","potion_hit","potion_pulse"))assertEquals(name,ExternalRule.eventName(ExternalRule.eventType(name)));
    }
    @Test void nativeChannelsResolvePrioritiesAndDaylightConflicts(){
        var a=action("a",new CanvasWorldAction("time","add",500,false),0);var b=action("b",new CanvasWorldAction("time","add",200,false),5);
        assertEquals(700,CanvasWorldAction.resolve(List.of(a,b)).get("time").number());
        var daylight=action("day",new CanvasWorldAction("rule","doDaylightCycle",0,true),0);assertThrows(IllegalArgumentException.class,()->CanvasWorldAction.resolve(List.of(a,daylight)));
        assertFalse(CanvasWorldAction.resolve(List.of(a,b,daylight)).get("rule:doDaylightCycle").flag());
        assertThrows(IllegalArgumentException.class,()->new CanvasWorldAction("weather","rain",0,false));
    }
    static class World extends SimpleVariableHolder implements WorldActionTarget {
        final Map<String,CanvasWorldAction.Value> values=new HashMap<>();String fail;int applied;
        World(){super(HolderType.WORLD,"world");}
        public List<WorldActionTarget.Change> planWorldActions(Map<String,CanvasWorldAction.Value> operations){return operations.entrySet().stream().map(e->{var before=values.get(e.getKey());return (WorldActionTarget.Change)new WorldActionTarget.Change(){
            public String channel(){return e.getKey();}public Object before(){return before;}public Object after(){return e.getValue();}
            public void apply(){values.put(e.getKey(),e.getValue());applied++;if(e.getKey().equals(fail))throw new IllegalArgumentException("native failure");}
            public void restore(){if(before==null)values.remove(e.getKey());else values.put(e.getKey(),before);}
        };}).toList();}
    }
    @Test void identicalWorldPlansMergeAndOnlyFailingStepRollsBack(){
        var w=new World();var engine=new CanvasEffectEngine();var effects=List.of(action("clock",new CanvasWorldAction("time","set",100,false),0));
        var first=engine.planEffects(effects,Map.of(VariableDomain.WORLD,w),id->Optional.empty());var second=engine.planEffects(effects,Map.of(VariableDomain.WORLD,w),id->Optional.empty());
        var merged=CanvasEffectBatch.merge(List.of(first,second));assertEquals(2,merged.size());engine.apply(merged);assertEquals(2,w.applied);var saved=Map.copyOf(w.values);
        var next=engine.planEffects(List.of(action("next",new CanvasWorldAction("time","set",900,true),0),action("weather",new CanvasWorldAction("weather","rain",200,false),0)),Map.of(VariableDomain.WORLD,w),id->Optional.empty());
        w.fail="weather";assertThrows(IllegalArgumentException.class,()->engine.apply(next));assertEquals(saved,w.values,"successful previous transaction is preserved");
        var disagreement=engine.planEffects(List.of(action("other",new CanvasWorldAction("time","set",777,false),0)),Map.of(VariableDomain.WORLD,w),id->Optional.empty());
        assertThrows(IllegalArgumentException.class,()->CanvasEffectBatch.merge(List.of(first,disagreement)));
    }
}
