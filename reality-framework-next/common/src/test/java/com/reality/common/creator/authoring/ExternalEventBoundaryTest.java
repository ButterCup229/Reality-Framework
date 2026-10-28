package com.reality.common.creator.authoring;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalEventBoundaryTest {
    @Test void changedActionIntervalChangesItemAndEntityBehaviorIdentity(){
        var item=ExternalActionIntervalTest.itemDocument();var first=ExternalDirectTriggerTest.item(item).canvas().nodes().getFirst().behaviorSignature();
        ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(item),"trigger").getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",3);
        assertNotEquals(first,ExternalDirectTriggerTest.item(item).canvas().nodes().getFirst().behaviorSignature());
        var entity=ExternalActionIntervalTest.entityDocument();var before=ExternalContentCompiler.compile(entity,"entity-content").entity().canvas().nodes().getFirst().behaviorSignature();
        ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(entity),"event").getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",3);
        assertNotEquals(before,ExternalContentCompiler.compile(entity,"entity-content").entity().canvas().nodes().getFirst().behaviorSignature());
    }
    @Test void sameAppearanceAndOutputButDifferentIntervalsCannotHideEqualPriorityConflict(){
        var doc=ExternalCanvasCompilerTest.document();var b=ExternalDirectTriggerTest.board(doc);b.addProperty("id","direct");
        b.getAsJsonArray("nodes").remove(4);b.getAsJsonArray("edges").remove(3);
        ExternalDirectTriggerTest.node(b,"bread").getAsJsonObject("props").addProperty("appearance","minecraft:apple");b.getAsJsonArray("edges").get(2).getAsJsonObject().addProperty("port","yes");
        for(String owner:List.of("apple","bread")){
            var trigger=JsonParser.parseString("{\"id\":\"t-"+owner+"\",\"type\":\"trigger\",\"event\":\"drop\"}").getAsJsonObject();
            trigger.add("mounts",ExternalActionIntervalTest.mounts());trigger.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",owner.equals("apple")?2:3);
            b.getAsJsonArray("nodes").add(trigger);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"e-"+owner+"\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"self\",\"ref\":\"item.energy\",\"value\":1}"));
            ExternalDirectTriggerTest.edge(b,owner,"t-"+owner,"next");ExternalDirectTriggerTest.edge(b,"t-"+owner,"e-"+owner,"next");
        }
        var context=new ExternalCanvasCompilerTest.Context();assertEquals("条件冲突",ExternalDirectTriggerTest.item(doc).resolve(context).stateName());
        ExternalDirectTriggerTest.node(b,"t-bread").getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",2);
        assertNotNull(ExternalDirectTriggerTest.item(doc).resolve(context).stateId(),"equal behavior remains equivalent despite different card IDs");
    }
    @Test void legacyEffectPlannerWithoutClockCannotExecuteAnIntervalGatedAction(){
        var item=ExternalDirectTriggerTest.item(ExternalActionIntervalTest.itemDocument());var context=new ExternalCanvasCompilerTest.Context();
        var writes=new CanvasEffectEngine().plan(item,item.resolve(context).stateId(),EventType.ON_EAT_COMPLETE,context,Map.of(),id->Optional.empty());
        assertTrue(writes.isEmpty());
    }
    @Test void physicalIntervalCannotBeSmuggledIntoGlobalRuleProgram(){
        var rule=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule();
        var raw=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(rule).getAsJsonObject();
        raw.getAsJsonObject("program").getAsJsonArray("events").get(0).getAsJsonObject().addProperty("actionInterval",40);
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,ExternalRule.class));
    }
    @Test void automaticCombinationsRequireTheirSourcesWhilePotionInputsAreSupported(){
        var p=ExternalDirectTriggerTest.item(ExternalDirectTriggerTest.document()).events().getFirst();
        for(var unsupported:List.of(EventType.VARIABLE_CHANGED,EventType.CONDITION_SUSTAINED,EventType.ON_ENTER_RANGE,EventType.ON_LEAVE_RANGE)){
            var combo=new CanvasEventCombination("all",List.of(p.event(),unsupported),0);
            assertThrows(IllegalArgumentException.class,()->new CanvasEventProgram(p.owner(),p.event(),p.nodes(),p.id(),null,combo),unsupported.toString());
        }
        for(var supported:List.of(EventType.ON_POTION_DRINK,EventType.ON_POTION_HIT,EventType.ON_POTION_PULSE)){
            var combo=new CanvasEventCombination("all",List.of(p.event(),supported),0);
            assertTrue(new CanvasEventProgram(p.owner(),p.event(),p.nodes(),p.id(),null,combo).potionInputs());
        }
        var any=new CanvasEventCombination("any",List.of(p.event(),EventType.ON_POTION_HIT),0);
        assertDoesNotThrow(()->new CanvasEventProgram(p.owner(),p.event(),p.nodes(),p.id(),null,any),"immediate any-event dispatch has no accumulation or delay");
    }
}
