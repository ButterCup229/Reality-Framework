package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleFlowPlanner;
import com.reality.common.creator.rule.ExternalRuleProgressStore;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.rule.ExternalRule;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalScriptFlowTest {
    static final class Input extends ExternalRuleFlowTest.Input {
        boolean bound=true;
        @Override public OptionalDouble variable(VariableDomain domain,VariableId id){
            if(id.toString().equals("rule:score"))return bound?OptionalDouble.of(10):OptionalDouble.empty();
            return super.variable(domain,id);
        }
    }
    static JsonObject document(){
        var d=ExternalJavaScriptCompilerTest.document();var b=ExternalDirectTriggerTest.board(d);
        var t=ExternalDirectTriggerTest.node(b,"trigger");t.add("events",JsonParser.parseString("[\"eat\",\"attack\"]"));t.addProperty("eventMode","all");
        return d;
    }
    @Test void combinationPlansCodeOnlyAfterBothActualInputsAndLeavesDraftUntouched(){
        var d=document();var before=d.deepCopy();var r=ExternalJavaScriptCompilerTest.rule(d);assertNotNull(r.flow());assertEquals(before,d);
        var c=new Input();
        var first=ExternalRuleFlowTest.input(r,List.of(),c,EventType.ON_EAT_COMPLETE,1);assertFalse(first.scripted());assertTrue(first.effects().isEmpty());
        var done=ExternalRuleFlowTest.input(r,first.entries(),c,EventType.ON_DAMAGE,2);assertTrue(done.scripted());assertEquals(1,done.effects().size());assertEquals(1,done.outputs().size());
        assertEquals("actor.add('rule:score', -1);",done.outputs().getFirst().evaluation().scripts().getFirst().script().source());
        assertEquals(r,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(r),ExternalRule.class));assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(22,1,List.of(r)));
    }
    @Test void acceptedDelayResolvesCodeFromTheCurrentSuffixAndNotAtClickTime(){
        var d=document();var t=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(d),"trigger");t.remove("events");t.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"ticks\":3,\"unit\":\"tick\",\"exit\":\"continue\"}}"));
        var r=ExternalJavaScriptCompilerTest.rule(d);var c=new Input();
        var click=ExternalRuleFlowTest.input(r,List.of(),c,EventType.ON_EAT_COMPLETE,10);assertFalse(click.scripted());assertEquals(1,click.entries().size());
        assertFalse(ExternalRuleFlowPlanner.waits(r,click.entries(),12,c).scripted());
        var ready=ExternalRuleFlowPlanner.waits(r,click.entries(),13,c);assertTrue(ready.scripted());assertEquals(1,ready.effects().size());
        c.bound=false;var missing=ExternalRuleFlowPlanner.waits(r,click.entries(),13,c);assertFalse(missing.scripted());assertTrue(missing.effects().isEmpty());
    }
    @Test void storedCodeCannotBypassTriggerOrSmuggleOtherGlobalRoles(){
        var r=ExternalJavaScriptCompilerTest.rule(document());var raw=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(r).getAsJsonObject();
        var program=raw.getAsJsonObject("flow").getAsJsonArray("routes").get(0).getAsJsonObject().getAsJsonObject("program");var nodes=program.getAsJsonArray("nodes");int code=-1;
        for(int i=0;i<nodes.size();i++)if(nodes.get(i).getAsJsonObject().has("script"))code=i;
        nodes.get(0).getAsJsonObject().getAsJsonArray("outputs").add(JsonParser.parseString("{\"target\":"+code+",\"yes\":true}"));
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,ExternalRule.class));
        var d=document();ExternalJavaScriptCompilerTest.code(d).add("permissions",JsonParser.parseString("{\"target\":{}}"));assertThrows(IllegalArgumentException.class,()->ExternalJavaScriptCompilerTest.rule(d));
    }
    @Test void sequentialSourceBudgetAndCurrentConditionsRemainRealWhileCodeIsUnresolved(){
        var d=ExternalRuleTimeBudgetTest.document();var b=ExternalRuleTimeBudgetTest.board(d);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"code\",\"type\":\"script\",\"published\":\"world.add('test:world', 2);\",\"permissions\":{\"world\":{\"read\":[\"test:world\"],\"write\":[\"test:world\"]}}}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"check\",\"to\":\"code\",\"port\":\"yes\"}"));
        var r=ExternalRuleTimeBudgetTest.rule(d);assertNotNull(r.flow());assertEquals(1,r.flow().budgets().size());assertEquals("interact",r.listenedEvents().getFirst());
        assertEquals(r,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(r),ExternalRule.class));
    }
    @Test void failedAsyncWaitClearsOnlyTheAttemptedRouteAndKeepsOtherProgress(){
        var d=document();var t=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(d),"trigger");t.remove("events");
        t.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"ticks\":3,\"unit\":\"tick\",\"exit\":\"continue\"}}"));
        var r=ExternalJavaScriptCompilerTest.rule(d);var c=new Input();var click=ExternalRuleFlowTest.input(r,List.of(),c,EventType.ON_EAT_COMPLETE,10);
        var old=click.entries().getFirst();var other=new ExternalRuleProgressStore.Entry(old.rule(),old.generation(),old.state(),old.status(),new ExternalRuleProgressStore.Wait(100,1),UUID.randomUUID());
        var proposed=ExternalRuleFlowPlanner.waits(r,click.entries(),13,c).entries().getFirst();var newRoute=new ExternalRuleProgressStore.Entry(old.rule(),old.generation(),proposed.state(),"READY",null,UUID.randomUUID());
        var before=List.of(old,other);var person=UUID.randomUUID();
        var failed=ExternalRuleFlowPlanner.failedWaits(List.of(new ExternalRuleProgressStore.FlowChange(person,before,List.of(proposed,other,newRoute))));
        assertEquals(1,failed.size());assertEquals(before,failed.getFirst().before());assertEquals(List.of(proposed,other),failed.getFirst().after());
        assertTrue(ExternalRuleFlowPlanner.failedWaits(List.of(new ExternalRuleProgressStore.FlowChange(person,before,before))).isEmpty());
    }
}
