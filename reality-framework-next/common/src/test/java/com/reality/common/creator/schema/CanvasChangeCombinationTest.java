package com.reality.common.creator.schema;

import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalItemChangeTest;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.authoring.ExternalRuleFlowTest;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.rule.ExternalRuleFlowPlanner;
import com.reality.common.creator.rule.ExternalRuleProgressStore;
import com.reality.common.creator.trigger.CanvasChangeOrigins;
import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner;
import com.reality.common.creator.variables.VariableChangeIntegrationTest;
import com.reality.core.creator.rule.ExternalRule;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.holder.HolderType;
import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class CanvasChangeCombinationTest {
    @TempDir Path data;
    @Test void consecutiveWatchesKeepSeparateSourcesAndRoundTrip(){
        var d=ExternalRuleFlowTest.document();var a=ExternalRuleFlowTest.node(d,"use");var b=ExternalRuleFlowTest.node(d,"attack");
        for(var n:List.of(a,b)){n.addProperty("event","change");n.addProperty("watchMode","selected");}
        a.add("watches",JsonParser.parseString("[{\"source\":\"actor\",\"ref\":\"test:san\"}]"));
        b.add("watches",JsonParser.parseString("[{\"source\":\"world\",\"ref\":\"test:count\"}]"));
        var rule=ExternalRuleFlowTest.rule(d);var p=rule.flow().programs().getFirst();var c=new ExternalRuleFlowTest.Input();
        assertEquals(2,p.eventSources().size());assertEquals(2,p.changeWatch().references().size());
        var one=p.changeSources(w->w.matches(HolderType.PLAYER,VariableId.parse("test:san")));var two=p.changeSources(w->w.matches(HolderType.WORLD,VariableId.parse("test:count")));assertNotEquals(one,two);
        c.sources=one;var first=p.advanceCombination(EventType.VARIABLE_CHANGED,1,1,"a",null,c);assertEquals(1,first.next().cursor());
        assertFalse(p.advanceCombination(EventType.VARIABLE_CHANGED,2,2,"b",first.next(),c).fire());
        c.sources=two;assertTrue(p.advanceCombination(EventType.VARIABLE_CHANGED,3,3,"c",first.next(),c).fire());
        assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),ExternalRule.class));
    }
    @Test void globalChangeAndActionRetainCausalHistoryThroughProgressReload()throws Exception{
        var d=ExternalRuleFlowTest.document();var n=ExternalRuleFlowTest.node(d,"use");n.addProperty("event","change");n.addProperty("watchMode","selected");n.add("watches",JsonParser.parseString("[{\"source\":\"actor\",\"ref\":\"test:san\"}]"));
        var rule=ExternalRuleFlowTest.rule(d);var p=rule.flow().programs().getFirst();var player=UUID.randomUUID();var key=ExternalRuleFlowPlanner.causalKey(rule,p,player);var c=new ExternalRuleFlowTest.Input();
        var queue=new CanvasChangeQueue();queue.origins(new CanvasChangeOrigins(data));var saved=new AtomicReference<ExternalRuleFlowPlanner.Plan>();
        queue.submit(List.of(new CanvasChangeQueue.Task(key,()->{saved.set(ExternalRuleFlowPlanner.accept(rule,List.of(),EventType.VARIABLE_CHANGED,"change",1,1,c.dimension,c,player,new CanvasSequenceBudgetPlanner(1,id->null),queue,x->true));return false;})));queue.drain(5);
        var store=new ExternalRuleProgressStore(data);store.commitFlows(rule,List.of(new ExternalRuleProgressStore.FlowChange(player,List.of(),saved.get().entries())),()->{},false);
        var loaded=new ExternalRuleProgressStore(data);assertEquals(5,loaded.read(player).format());var rows=loaded.flowEntries(rule,player);assertNotNull(rows.getFirst().state().origins());
        c.san=30;var fail=ExternalRuleFlowPlanner.accept(rule,rows,EventType.ON_DAMAGE,"attack:2",2,2,c.dimension,c,player,new CanvasSequenceBudgetPlanner(2,id->null),queue,x->true);assertTrue(fail.effects().isEmpty());
        c.san=15;var done=ExternalRuleFlowPlanner.accept(rule,rows,EventType.ON_DAMAGE,"attack:3",3,3,c.dimension,c,player,new CanvasSequenceBudgetPlanner(3,id->null),queue,x->true);assertEquals(1,done.effects().size());assertNotNull(done.trace());
        try(var scope=queue.enter(done.trace())){queue.mark(done.completed());}assertTrue(queue.suppresses(done.trace(),key));
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleProgressStore.Catalog(4,player,rows));
    }
    @Test void singleCardChangeCombinationUsesFlowAndCurrentContentBoundary(){
        var d=ExternalItemChangeTest.changeDocument();var b=ExternalDirectTriggerTest.board(d);var n=ExternalDirectTriggerTest.node(b,"trigger");n.add("events",JsonParser.parseString("[\"change\",\"tick\"]"));n.addProperty("eventMode","all");
        var item=ExternalDirectTriggerTest.item(d);assertTrue(TimeConditionSchema.functionTime(item));assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(38,List.of(item)));
        var global=VariableChangeIntegrationTest.document();var t=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(global),"trigger");t.add("events",JsonParser.parseString("[\"change\",\"tick\"]"));t.addProperty("eventMode","all");ExternalDirectTriggerTest.board(global).addProperty("scope","event");
        assertNotNull(ExternalRuleCompiler.compile(global,"daily").rule().flow());
    }
}
