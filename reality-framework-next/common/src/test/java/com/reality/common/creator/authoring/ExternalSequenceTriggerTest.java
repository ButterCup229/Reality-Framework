package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;

public class ExternalSequenceTriggerTest {
    public static JsonObject sequence(){
        var doc=document();var b=board(doc);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"attack\",\"type\":\"trigger\",\"event\":\"attack\"}"));
        b.getAsJsonArray("edges").get(3).getAsJsonObject().addProperty("to","attack");edge(b,"attack","effect","next");
        return doc;
    }
    public static CanvasEventProgram flow(JsonObject doc){return item(doc).events().stream().filter(p->p.sequence()!=null).findFirst().orElseThrow();}
    @Test void laterAttackUsesCurrentValueNotAnEarlierPassedCheck(){
        var doc=sequence();var original=doc.deepCopy();var p=flow(doc);var c=new ExternalCanvasCompilerTest.Context();
        var premature=p.advanceCombination(EventType.ON_DAMAGE,1,1,"attack-0",null,c);assertFalse(premature.fire());assertEquals(0,premature.next().cursor());
        var eat=p.advanceCombination(EventType.ON_EAT_COMPLETE,2,2,"eat",null,c);assertFalse(eat.fire());assertEquals(1,eat.next().cursor());
        c.values.put("reality:item.energy",50d);
        var failed=p.advanceCombination(EventType.ON_DAMAGE,3,3,"attack-1",eat.next(),c);assertFalse(failed.fire());assertEquals(eat.next(),failed.next());
        c.values.put("reality:item.energy",8d);
        var noAttack=p.advanceCombination(EventType.INTERVAL,4,4,"tick",failed.next(),c);assertFalse(noAttack.fire());assertEquals(failed.next(),noAttack.next());
        var success=p.advanceCombination(EventType.ON_DAMAGE,5,5,"attack-2",failed.next(),c);assertTrue(success.fire());assertEquals(0,success.next().cursor());assertEquals(1,p.evaluate(c).size());
        assertFalse(p.advanceCombination(EventType.ON_DAMAGE,6,6,"attack-3",success.next(),c).fire(),"completion is not permanent eligibility");
        assertEquals(original,doc);assertEquals(item(doc),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item(doc)),ItemBlueprint.class));
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(38,List.of(item(doc))));
    }
    @Test void futureChecksDoNotPreventTheFirstEventAndEarlierChecksAreReRead(){
        var p=flow(sequence());var c=new ExternalCanvasCompilerTest.Context();c.values.put("reality:item.energy",50d);
        var first=p.advanceCombination(EventType.ON_EAT_COMPLETE,1,1,"eat",null,c);assertEquals(1,first.next().cursor());
        c.values.put("reality:item.energy",0d);assertFalse(p.advanceCombination(EventType.ON_DAMAGE,2,2,"attack",first.next(),c).fire());
        c.values.put("reality:item.energy",8d);assertTrue(p.advanceCombination(EventType.ON_DAMAGE,3,3,"attack-ok",first.next(),c).fire());
    }
    @Test void oneInputNeverCrossesTwoIdenticalEventGates(){
        var doc=sequence();node(board(doc),"attack").addProperty("event","eat");var p=flow(doc);var c=new ExternalCanvasCompilerTest.Context();
        var first=p.advanceCombination(EventType.ON_EAT_COMPLETE,1,1,"one",null,c);assertFalse(first.fire());assertEquals(1,first.next().cursor());
        assertEquals(first.next(),p.advanceCombination(EventType.ON_EAT_COMPLETE,1,1,"one",first.next(),c).next());
        assertTrue(p.advanceCombination(EventType.ON_EAT_COMPLETE,2,2,"two",first.next(),c).fire());
    }
    @Test void dailyWindowBelongsToItsStageAndDelayResumesOnlyAfterTheLastGate(){
        var doc=sequence();var gate=node(board(doc),"attack");gate.add("mounts",JsonParser.parseString("{\"window\":{\"enabled\":true,\"startTick\":100,\"endTick\":200},\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"continue\"}}"));
        var p=flow(doc);var c=new ExternalCanvasCompilerTest.Context();var first=p.advanceCombination(EventType.ON_EAT_COMPLETE,1,0,"eat",null,c);assertEquals(1,first.next().cursor());
        assertFalse(p.advanceCombination(EventType.ON_DAMAGE,2,0,"closed",first.next(),c).fire());assertTrue(p.advanceCombination(EventType.ON_DAMAGE,3,100,"open",first.next(),c).fire());
        assertEquals(9,p.triggerPriority(c));c.values.put("reality:item.energy",50d);
        assertEquals(1,p.evaluateFromTrigger(c,9).size(),"explicit accepted delay keeps its prefix, unlike an unaccepted later action");
        assertEquals(9,p.evaluateFromTrigger(c,9).getFirst().priority());
    }
    @Test void ambiguousMergeIsRejectedAndMiddleCancellationIsPreserved(){
        var doc=sequence();edge(board(doc),"root","attack","next");assertThrows(IllegalArgumentException.class,()->item(doc));
        var waiting=sequence();var mounts=rangeMount();mounts.add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":2,\"exit\":\"cancel\"}"));node(board(waiting),"trigger").add("mounts",mounts);
        var p=flow(waiting);assertEquals(2L,p.sequence().stages().getFirst().delayTicks());assertEquals("cancel",p.sequence().stages().getFirst().cancellation().timer().exit());assertNull(p.delay());
        assertEquals(p,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),CanvasEventProgram.class));
    }
    @Test void nestedAllAndOrderedBelongToTheirOwnStageAndKeepLiveGuards(){
        var doc=sequence();var b=board(doc);var first=node(b,"trigger");var last=node(b,"attack");
        first.add("events",JsonParser.parseString("[\"eat\",\"use_air\"]"));first.addProperty("eventMode","all");
        last.add("events",JsonParser.parseString("[\"attack\",\"attack\"]"));last.addProperty("eventMode","ordered");last.addProperty("eventWindow",5);
        var p=flow(doc);assertEquals("staged",p.combination().mode());var c=new ExternalCanvasCompilerTest.Context();
        var s=p.advanceCombination(EventType.ON_USE_AIR,1,1,"use",null,c);assertFalse(s.fire());assertEquals(0,s.next().cursor());
        s=p.advanceCombination(EventType.ON_EAT_COMPLETE,2,2,"eat",s.next(),c);assertEquals(1,s.next().cursor());assertEquals(0,s.next().mask());
        c.values.put("reality:item.energy",50d);var failed=p.advanceCombination(EventType.ON_DAMAGE,3,3,"fail",s.next(),c);assertEquals(s.next(),failed.next());
        c.values.put("reality:item.energy",8d);s=p.advanceCombination(EventType.ON_DAMAGE,4,4,"first-hit",s.next(),c);assertFalse(s.fire());assertEquals(1,s.next().mask());
        s=p.advanceCombination(EventType.ON_DAMAGE,11,11,"expired-hit",s.next(),c);assertFalse(s.fire());assertEquals(1,s.next().cursor(),"expiry resets this card, not the previous completed card");
        s=p.advanceCombination(EventType.ON_DAMAGE,12,12,"second-hit",s.next(),c);assertTrue(s.fire());assertEquals(0,s.next().cursor());
        assertEquals(p,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),CanvasEventProgram.class));
    }
    @Test void authoredCardsCannotSpoofInternalStagedMode(){
        var doc=sequence();var trigger=node(board(doc),"trigger");trigger.add("events",JsonParser.parseString("[\"eat\"]"));trigger.addProperty("eventMode","staged");
        assertTrue(assertThrows(IllegalArgumentException.class,()->item(doc)).getMessage().contains("逐卡流程由连线生成"));
        var p=flow(sequence());assertThrows(IllegalArgumentException.class,()->new CanvasEventProgram(p.owner(),p.event(),p.nodes(),p.id(),null,new CanvasEventCombination("staged",List.of(p.event()),0),null,null));
    }
    @Test void intermediateWaitDoesNotSaveEarlyActionsOrManufactureAnEventAtDeadline(){
        for(boolean nested:List.of(false,true)){
            var doc=sequence();var first=node(board(doc),"trigger");first.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}"));
            if(nested){first.add("events",JsonParser.parseString("[\"eat\"]"));first.addProperty("eventMode","all");}
            var p=flow(doc);var c=new ExternalCanvasCompilerTest.Context();var step=p.advanceCombination(EventType.ON_EAT_COMPLETE,1,1,"eat",null,c);assertEquals(6L,step.next().readyAt());
            var restored=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(step.next()),CanvasEventCombination.State.class);
            assertEquals(restored,p.advanceCombination(EventType.ON_DAMAGE,2,2,"too-early",restored,c).next());
            assertFalse(p.advanceCombination(EventType.INTERVAL,6,6,"deadline",restored,c).fire());
            c.values.put("reality:item.energy",50d);assertFalse(p.advanceCombination(EventType.ON_DAMAGE,7,7,"current-fails",restored,c).fire());
            c.values.put("reality:item.energy",8d);step=p.advanceCombination(EventType.ON_DAMAGE,8,8,"new-attack",restored,c);assertTrue(step.fire());assertNull(step.next().readyAt());
            assertEquals(item(doc),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item(doc)),ItemBlueprint.class));
        }
    }
}
