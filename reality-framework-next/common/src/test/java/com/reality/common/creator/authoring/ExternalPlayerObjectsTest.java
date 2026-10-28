package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.content.CanvasObjectStage;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.CanvasPlayerObjects;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalPlayerObjectsTest {
    @TempDir Path directory;
    static JsonObject document(boolean event){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"qa:power","domain":"player","initial":0}],"canvas":{"boards":[{"id":"forms","name":"玩家形态","enabled":true,"nodes":[
        {"id":"a","type":"object","kind":"player","props":{}},
        {"id":"health","type":"function","ability":"health","parentId":"a","params":{"health":30}},
        {"id":"test","type":"check","mode":"all","priority":10,"conditions":[{"source":"target","ref":"qa:power","op":">=","right":"number","value":2}]},
        {"id":"b","type":"object","kind":"player","props":{"skinSource":"fixed_player","skinPlayer":"Alex"}},
        {"id":"attrs","type":"function","ability":"player_attributes","parentId":"b","params":{"armor":8,"attackRange":6,"blockRange":9}},
        {"id":"next","type":"trigger","event":"use"},
        {"id":"out","type":"effect","effect":"add","target":"actor","ref":"qa:power","value":1}],
        "edges":[{"from":"a","to":"health","port":"next","mount":true},{"from":"a","to":"test","port":"next"},{"from":"test","to":"b","port":"yes"},{"from":"b","to":"attrs","port":"next","mount":true},{"from":"b","to":"next","port":"next"},{"from":"next","to":"out","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    static void addGate(JsonObject d){var b=board(d);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"first\",\"type\":\"trigger\",\"event\":\"use\"}"));for(var e:b.getAsJsonArray("edges"))if(e.getAsJsonObject().get("to").getAsString().equals("test"))e.getAsJsonObject().addProperty("from","first");b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"a\",\"to\":\"first\",\"port\":\"next\"}"));}
    static StudioDataInput.Context input(CanvasPlayerObjects program,double value,UUID stage){return new StudioDataInput.Context(){
        public boolean available(VariableDomain d){return true;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.of(value);}
        public OptionalDouble builtin(VariableDomain d,String key){return key.startsWith(CanvasPlayerObjects.PREFIX)?OptionalDouble.of(CanvasPlayerObjects.parse(key).node().equals(program.select(this,stage).node())?1:0):OptionalDouble.empty();}
    };}
    @Test void nativeAttributesAndConditionOnlyFormsCompileAndReevaluate(){
        var d=document(false);var original=d.deepCopy();var result=ExternalPlayerRuleCompiler.compile(d,"forms");assertEquals(original,d);
        var program=result.rule().playerObjects();assertNotNull(program);assertNotNull(result.view());
        var low=program.select(input(program,0,null),null);assertEquals(30,low.attributes().get("max_health"));
        var high=program.select(input(program,2,null),null);assertEquals(8,high.attributes().get("armor"));assertEquals(6,high.attributes().get("entity_interaction_range"));assertEquals(9,high.attributes().get("block_interaction_range"));
        assertEquals(low.node(),program.select(input(program,0,null),null).node());
        assertEquals(0,result.rule().eventPrograms().stream().flatMap(p->p.evaluate(input(program,0,null)).stream()).count());
        assertEquals(1,result.rule().eventPrograms().stream().flatMap(p->p.evaluate(input(program,2,null)).stream()).count());
    }
    @Test void eventTransitionDoesNotFireDestinationUntilTheNextInput()throws Exception{
        var d=document(true);addGate(d);var result=ExternalPlayerRuleCompiler.compile(d,"forms");var rule=result.rule();var program=rule.playerObjects();
        var before=rule.eventPrograms().stream().flatMap(p->p.evaluate(input(program,2,null)).stream()).toList();assertEquals(1,before.size());assertEquals("object_stage",before.getFirst().operation());
        var stage=CanvasObjectStage.parse(before.getFirst().variable()).node();var next=rule.eventPrograms().stream().flatMap(p->p.evaluate(input(program,0,stage)).stream()).toList();assertEquals(1,next.size());assertEquals("add",next.getFirst().operation());
        var store=new ExternalRuleStore(directory);store.save(rule,result.view(),result.behavior());var loaded=new ExternalRuleStore(directory).catalog().rules().getFirst();assertEquals(program,loaded.playerObjects());assertEquals(program,loaded.enabled(false).playerObjects());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(36,1,List.of(loaded)));
    }
    @Test void attributeOnlyPlayerHasNoSyntheticClockOrRepeatedHealthWrites(){
        var d=document(false);var b=board(d);b.getAsJsonArray("nodes").asList().removeIf(n->!Set.of("a","health").contains(n.getAsJsonObject().get("id").getAsString()));b.getAsJsonArray("edges").asList().removeIf(e->!e.getAsJsonObject().get("to").getAsString().equals("health"));
        var result=ExternalPlayerRuleCompiler.compile(d,"forms");assertNotNull(result.rule().playerObjects());assertTrue(result.rule().eventPrograms().isEmpty());assertTrue(result.rule().listenedEvents().isEmpty());
    }
    @Test void selectedFormCanControlBehaviorWithoutAnEvent(){
        var d=document(false);var b=board(d);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"deny\",\"type\":\"effect\",\"effect\":\"behavior\",\"target\":\"actor\",\"behaviorAction\":\"jump\",\"behaviorDecision\":\"deny\"}"));b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"b\",\"to\":\"deny\",\"port\":\"next\"}"));
        var result=ExternalPlayerRuleCompiler.compile(d,"forms");var p=result.rule().playerObjects();assertTrue(result.behavior().evaluate(CanvasPlayerBehavior.Action.JUMP,input(p,0,null)).isEmpty());assertFalse(result.behavior().evaluate(CanvasPlayerBehavior.Action.JUMP,input(p,2,null)).orElseThrow().allowed());
    }
    @Test void legacyClockKeepsScheduleAndSelectedOwner(){
        var d=document(false);var b=board(d);var next=b.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals("next")).findFirst().orElseThrow();
        next.addProperty("type","function");next.addProperty("ability","tick");next.addProperty("parentId","b");next.remove("event");next.add("params",JsonParser.parseString("{\"timerMode\":\"once\",\"timeUnit\":\"second\",\"delay\":3}"));
        for(var e:b.getAsJsonArray("edges"))if(e.getAsJsonObject().get("to").getAsString().equals("next"))e.getAsJsonObject().addProperty("mount",true);
        var result=ExternalPlayerRuleCompiler.compile(d,"forms");var event=result.rule().eventPrograms().getFirst();assertEquals("once",event.schedule().timerMode());assertEquals("second",event.schedule().timeUnit());assertEquals(3,event.schedule().delay());assertFalse(result.rule().flow().functionClocks().isEmpty());
    }
    @Test void presentAttackOutletIgnoresLegacySwitchAndPreservesTheAuthoredBranch(){
        var d=document(false);var b=board(d);var next=b.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals("next")).findFirst().orElseThrow();next.addProperty("type","function");next.addProperty("ability","attack");next.addProperty("parentId","b");next.addProperty("enabled",false);next.add("params",JsonParser.parseString("{\"damage\":7}"));next.remove("event");for(var e:b.getAsJsonArray("edges"))if(e.getAsJsonObject().get("to").getAsString().equals("next"))e.getAsJsonObject().addProperty("mount",true);
        var result=ExternalPlayerRuleCompiler.compile(d,"forms");assertFalse(result.rule().eventPrograms().getFirst().evaluate(input(result.rule().playerObjects(),2,null)).isEmpty());next.addProperty("enabled",true);assertEquals(result.rule(),ExternalPlayerRuleCompiler.compile(d,"forms").rule());
    }
    @Test void mobilityAndSurvivalSubcardsCompilePersistAndRejectInvalidInputs()throws Exception{
        var d=document(false);var b=board(d);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("""
            {"id":"mobility","type":"function","ability":"player_mobility","parentId":"b","params":{"jumpStrength":0.8,"stepHeight":1.2,"gravity":-0.02,"safeFallDistance":8,"fallDamageMultiplier":0.5,"sneakingSpeed":0.6}}
            """));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("""
            {"id":"environment","type":"function","ability":"player_survival","parentId":"b","params":{"oxygenBonus":4,"submergedMiningSpeed":1,"waterMovementEfficiency":0.8,"burningTime":0.5,"explosionKnockbackResistance":0.7}}
            """));
        for(String id:List.of("mobility","environment"))b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"b\",\"to\":\""+id+"\",\"port\":\"next\",\"mount\":true}"));
        var compiled=ExternalPlayerRuleCompiler.compile(d,"forms");var program=compiled.rule().playerObjects();
        var selected=program.select(input(program,2,null),null).attributes();
        assertEquals(-0.02,selected.get("gravity"));assertEquals(0.8,selected.get("jump_strength"));assertEquals(4,selected.get("oxygen_bonus"));assertTrue(program.expandedAttributes());
        assertFalse(program.select(input(program,0,null),null).attributes().containsKey("gravity"));
        var store=new ExternalRuleStore(directory);store.save(compiled.rule(),compiled.view(),compiled.behavior());assertEquals(program,new ExternalRuleStore(directory).catalog().rules().getFirst().playerObjects());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(37,1,List.of(compiled.rule())));
        var mobility=b.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals("mobility")).findFirst().orElseThrow();
        mobility.getAsJsonObject("params").addProperty("gravity",-2);assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"forms"));
        mobility.getAsJsonObject("params").addProperty("gravity",0.08);mobility.getAsJsonObject("params").addProperty("stepHeight",11);assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"forms"));
        mobility.getAsJsonObject("params").addProperty("stepHeight",1);mobility.getAsJsonObject("params").addProperty("unknown",1);assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"forms"));
    }
}
