package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleProgressStore;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.common.creator.trigger.CanvasObjectRangeState;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalRangeCombinationTest {
    @TempDir Path data;
    public static JsonObject mounts(String subject){return JsonParser.parseString("{\"range\":{\"enabled\":true,\"mode\":\"events\",\"region\":{\"subject\":\""+subject+"\",\"shape\":\"dimension\",\"origin\":\"fixed\",\"dimension\":\"minecraft:overworld\"}},\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"ticks\":3,\"unit\":\"tick\",\"exit\":\"cancel\"}}").getAsJsonObject();}
    public static void combination(JsonObject t,String subject,String...events){
        var inputs=new JsonArray();for(var e:events)inputs.add(e);t.add("events",inputs);t.addProperty("event",events[0]);t.addProperty("eventMode","all");t.addProperty("ticks",20);t.add("mounts",mounts(subject));
    }
    @Test void eachPhysicalSourceCompilesSpatialMembersInAnyListPosition(){
        for(boolean block:List.of(true,false)){
            var doc=ExternalObjectPeriodicCombinationTest.document(block,"all","user","interact","tick");
            var t=ExternalObjectPeriodicAnyTest.trigger(doc,block);combination(t,"target","interact","enter_range","leave_range","tick");
            var p=ExternalObjectPeriodicAnyTest.program(doc,block);assertTrue(p.spatialCombination());assertTrue(p.spatialParticipantTarget());assertTrue(p.accepts(EventType.ON_LEAVE_RANGE));assertEquals("events",p.transition().mode());
            assertTrue(p.periodicCombination());assertEquals(p,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),CanvasEventProgram.class));
        }
        var doc=ExternalGroundCompilerTest.document();combination(node(ExternalGroundCompilerTest.ground(doc),"trigger"),"self","enter_range","tick","leave_range");
        var item=item(doc);var p=item.events().getLast();assertTrue(item.automaticAllowed(p,ItemBlueprint.Form.GROUND));assertTrue(p.spatialCombination());
        var held=ExternalDirectTriggerTest.document();combination(node(board(held),"trigger"),"actor","enter_range","eat","leave_range");assertTrue(item(held).events().getFirst().spatialCombination());
    }
    @Test void crossingSamplerUsesActualDirectionNotTheCombinationFirstEvent(){
        var doc=ExternalObjectPeriodicCombinationTest.document(true,"all","user","interact","tick");combination(ExternalObjectPeriodicAnyTest.trigger(doc,true),"target","interact","enter_range","leave_range","tick");
        var p=ExternalObjectPeriodicAnyTest.program(doc,true);var s=new CanvasObjectRangeState();UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        s.begin(1);assertNull(s.sampleEvent(p,a,p.owner(),false,true));assertNull(s.sampleEvent(p,b,p.owner(),true,true));s.finish();
        s.begin(2);assertEquals(EventType.ON_ENTER_RANGE,s.sampleEvent(p,a,p.owner(),true,true));assertEquals(EventType.ON_LEAVE_RANGE,s.sampleEvent(p,b,p.owner(),false,false));s.finish();
        s.begin(3);assertEquals(EventType.ON_LEAVE_RANGE,s.sampleEvent(p,a,p.owner(),false,false));s.finish();
        s.begin(6);assertNull(s.sampleEvent(p,a,p.owner(),true,true),"observation gap is not a crossing");s.finish();
    }
    @Test void globalRangeCombinationKeepsPerPlayerProgressAndAcceptedOutsideSide()throws Exception{
        var doc=ExternalRuleCompilerTest.document();var b=board(doc);b.addProperty("scope","event");combination(node(b,"trigger"),"actor","enter_range","leave_range");
        var rule=ExternalRuleCompiler.compile(doc,"daily").rule();UUID a=UUID.randomUUID(),other=UUID.randomUUID();var store=new ExternalRuleProgressStore(data);
        assertFalse(store.accept(rule,a,EventType.ON_ENTER_RANGE,1,"a1",0,true,()->fail("not complete")));
        assertFalse(store.accept(rule,other,EventType.ON_LEAVE_RANGE,2,"b2",0,false,()->fail("not A progress")));
        assertTrue(store.accept(rule,a,EventType.ON_LEAVE_RANGE,3,"a3",0,false,()->fail("still delayed")));
        var saved=new ExternalRuleProgressStore(data).entry(rule,a);assertEquals(6,saved.pending().due());assertEquals(false,saved.pending().rangeInside());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleProgressStore.Catalog(2,a,List.of(saved)));
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(18,1,List.of(rule)));
        assertDoesNotThrow(()->new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT,1,List.of(rule)));
    }
    @Test void rangeDefinitionCannotSilentlyTurnAnActionIntoACrossing(){
        var doc=ExternalDirectTriggerTest.document();var t=node(board(doc),"trigger");t.add("mounts",mounts("self"));assertThrows(IllegalArgumentException.class,()->item(doc));
        combination(t,"self","eat","enter_range");t.getAsJsonObject("mounts").getAsJsonObject("range").addProperty("mode","inside");assertThrows(IllegalArgumentException.class,()->item(doc));
    }
    @Test void deferredRangeSideSurvivesAllCopiesAndRejectsOldEnvelope(){
        var t=new CanvasDeferredStore.Task(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),null,"minecraft:overworld",1,5,0,"sig",false,null,"PENDING","").withRangeInside(false).withPulse(UUID.randomUUID()).withItemReference("a".repeat(64));
        for(var copy:List.of(t,t.state("FAILED","error"),t.withoutItem()))assertFalse(copy.expectedInside("events"));
        assertEquals(t,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(t),CanvasDeferredStore.Task.class));
        assertThrows(IllegalArgumentException.class,()->new CanvasDeferredStore.Catalog(6,List.of(t)));
        assertDoesNotThrow(()->new CanvasDeferredStore.Catalog(CanvasDeferredStore.FORMAT,List.of(t)));
    }
}
