package com.reality.common.creator.player;

import com.reality.common.creator.authoring.ExternalBlockEventTest;
import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalRuleFlowTest;
import com.reality.common.creator.rule.ExternalRuleFlowPlanner;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasInputKeys;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PlayerInputTriggerTest {
    static class Input extends ExternalRuleFlowTest.Input {
        Integer key;
        @Override public OptionalDouble builtin(VariableDomain d,String k){return d==VariableDomain.PLAYER&&k.equals(CanvasInputKeys.INPUT)&&key!=null?OptionalDouble.of(key):OptionalDouble.empty();}
    }
    static JsonObject doc(String first,String last){var d=ExternalRuleFlowTest.document();ExternalRuleFlowTest.node(d,"use").addProperty("event",first);ExternalRuleFlowTest.node(d,"use").addProperty("keyCode",71);ExternalRuleFlowTest.node(d,"attack").addProperty("event",last);ExternalRuleFlowTest.node(d,"attack").addProperty("keyCode",72);return d;}
    @Test void keysAtEachStageFilterBeforeAdvancingAndMissingInputFailsClosed(){
        var d=doc("key_press","key_press");var r=ExternalRuleFlowTest.rule(d);var c=new Input();
        assertEquals(Set.of(71,72),CanvasInputKeys.of(r.eventPrograms()));
        assertEquals(r,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(r),ExternalRule.class));
        assertTrue(ExternalRuleFlowTest.input(r,List.of(),c,EventType.ON_KEY_PRESS,1).entries().isEmpty());
        c.key=73;assertTrue(ExternalRuleFlowTest.input(r,List.of(),c,EventType.ON_KEY_PRESS,2).entries().isEmpty());
        c.key=71;var first=ExternalRuleFlowTest.input(r,List.of(),c,EventType.ON_KEY_PRESS,3);assertTrue(first.effects().isEmpty());assertEquals(1,first.entries().getFirst().state().cursor());
        c.key=73;var wrong=ExternalRuleFlowTest.input(r,first.entries(),c,EventType.ON_KEY_PRESS,4);assertEquals(first.entries(),wrong.entries());
        c.key=72;assertEquals(1,ExternalRuleFlowTest.input(r,wrong.entries(),c,EventType.ON_KEY_PRESS,5).effects().size());
    }
    @Test void acceptedKeyThenJumpAndTerminalDelayDoNotNeedTheKeyHeld(){
        var d=doc("key_press","jump");ExternalRuleFlowTest.node(d,"attack").add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}"));
        var r=ExternalRuleFlowTest.rule(d);var c=new Input();c.key=71;
        var first=ExternalRuleFlowTest.input(r,List.of(),c,EventType.ON_KEY_PRESS,1);c.key=null;
        var last=ExternalRuleFlowTest.input(r,first.entries(),c,EventType.ON_JUMP,2);assertTrue(last.effects().isEmpty());
        assertEquals(1,ExternalRuleFlowPlanner.waits(r,last.entries(),7,c).effects().size());
    }
    @Test void liveChecksStillGateLaterKeyAndPlayersUseIndependentLedgers(){
        var r=ExternalRuleFlowTest.rule(doc("key_press","jump"));var c=new Input();c.key=71;
        var first=ExternalRuleFlowTest.input(r,List.of(),c,EventType.ON_KEY_PRESS,1);c.key=null;c.san=40;
        assertTrue(ExternalRuleFlowTest.input(r,first.entries(),c,EventType.ON_JUMP,2).effects().isEmpty());c.san=10;
        assertTrue(ExternalRuleFlowTest.input(r,List.of(),c,EventType.ON_JUMP,3).effects().isEmpty());
        assertEquals(1,ExternalRuleFlowTest.input(r,first.entries(),c,EventType.ON_JUMP,4).effects().size());
    }
    @Test void itemInputIsCompiledWithoutGrantingAnUnrelatedUseAbility(){
        var d=ExternalDirectTriggerTest.document();var b=ExternalDirectTriggerTest.board(d);var t=ExternalDirectTriggerTest.node(b,"trigger");t.addProperty("event","key_release");t.addProperty("keyCode",71);
        var item=ExternalDirectTriggerTest.item(d);var p=item.events().getFirst();assertEquals(71,p.combination().keyCode());assertTrue(p.references().contains(CanvasInputKeys.REFERENCE));
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        for(double invalid:new double[]{-1,0,58,100,349,71.5}){t.addProperty("keyCode",invalid);assertThrows(IllegalArgumentException.class,()->ExternalDirectTriggerTest.item(d));}
    }
    @Test void keyboardAndMovementCannotBeAttachedToUnownedPhysicalObjects(){
        for(String event:List.of("key_press","jump","sprint_start")){
            var d=ExternalBlockEventTest.document();ExternalBlockEventTest.node(d,"change").addProperty("event",event);
            assertThrows(IllegalArgumentException.class,()->ExternalBlockEventTest.block(d));
        }
    }
    @Test void anyAllAndOrderedKeyCombinationsRetainKeyAfterSerialization(){
        for(String mode:List.of("any","all","ordered")){
            var d=ExternalDirectTriggerTest.document();var t=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(d),"trigger");t.addProperty("event","key_press");t.addProperty("keyCode",72);t.addProperty("eventMode",mode);t.add("events",JsonParser.parseString("[\"key_press\",\"jump\"]"));
            var p=ExternalDirectTriggerTest.item(d).events().getFirst();assertEquals(72,p.combination().keyCode());var c=new Input();c.key=71;assertNull(p.combinationInputPriority(EventType.ON_KEY_PRESS,1,1,null,c));
        }
    }
}
