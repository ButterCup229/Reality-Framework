package com.reality.common.creator.trigger;

import com.reality.common.creator.authoring.ExternalCanvasCompilerTest;
import com.reality.common.creator.authoring.ExternalItemTimeBudgetTest;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.script.CanvasJavaScript;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.core.event.EventType;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasItemBudgetPlannerTest {
    static final UUID A=UUID.randomUUID(),B=UUID.randomUUID(),SOURCE=UUID.randomUUID();
    static final VariableId SCORE=VariableId.parse("test:score");
    static class Fixture {
        final ItemBlueprint item;final CanvasTimeBudgetRuntime runtime;final SimpleVariableHolder player=SimpleVariableHolder.player(A.toString());final AtomicInteger saves=new AtomicInteger();
        Fixture(String scope){
            var doc=ExternalItemTimeBudgetTest.document();ExternalItemTimeBudgetTest.node(doc,"t").getAsJsonObject("mounts").getAsJsonObject("budget").getAsJsonObject("value").addProperty("scope",scope);
            item=ExternalItemTimeBudgetTest.compile(doc);var p=item.events().getFirst();var budget=item.budgets().get(p.id());
            runtime=new CanvasTimeBudgetRuntime(SOURCE,"test",budget.value(),new CanvasEventCombination("any",List.of(p.event()),0),0,null,s->saves.incrementAndGet());runtime.checkpoint();player.set(SCORE,0);
        }
        List<CanvasEffectEngine.Write> plan(UUID actor,long now){return plan(item,actor,now);}
        List<CanvasEffectEngine.Write> plan(ItemBlueprint definition,UUID actor,long now){
            var input=new StudioDataInput.Context(){public boolean available(VariableDomain d){return true;}public OptionalDouble variable(VariableDomain d,VariableId id){return player.getRaw(id);}public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}};
            return CanvasItemBudgetPlanner.plan(definition,definition.canvas().nodes().getFirst().id(),EventType.ON_USE_AIR,actor,now,input,s->player,
                id->Optional.of(new VariableDefinition(id,"次数",VariableType.FLOAT,0,0,0,"",VariableDomain.PLAYER,false,false)),p->true,Map.of(item.events().getFirst().id(),runtime));
        }
        double balance(UUID p,long now){return runtime.balance(p,now).balance().doubleValue();}
    }
    @Test void insufficientActionHasNoProgressAndRefillRequiresNewInput(){
        var f=new Fixture("player");assertTrue(f.plan(A,1).isEmpty());assertEquals(1,f.saves.get());
        assertTrue(f.runtime.snapshot().progress().isEmpty());assertTrue(f.runtime.snapshot().pending().isEmpty());assertTrue(f.runtime.ready(100).isEmpty());assertEquals(0,f.player.get(SCORE));
        new CanvasEffectEngine().apply(f.plan(A,100));assertEquals(1,f.player.get(SCORE));assertEquals(0,f.balance(A,100));assertTrue(f.runtime.snapshot().pending().isEmpty());
    }
    @Test void personalAndSharedDebitFollowOriginalItemNotInventoryOwner(){
        for(String scope:List.of("player","shared")){
            var f=new Fixture(scope);var engine=new CanvasEffectEngine();engine.apply(f.plan(A,10));engine.apply(f.plan(B,11));
            assertEquals(scope.equals("player")?2:1,f.player.get(SCORE));assertTrue(f.plan(A,12).isEmpty());
            var saved=f.runtime.snapshot();var restored=new CanvasTimeBudgetRuntime(SOURCE,"test",saved.budget(),saved.actions(),500,saved,s->{});
            assertEquals(0,restored.balance(A,12).balance().doubleValue());assertEquals(1,restored.balance(A,500).balance().doubleValue());assertTrue(restored.ready(500).isEmpty());
        }
    }
    @Test void creditPlanningIsPureAndRollbackRestoresClockPhase(){
        var f=new Fixture("shared");var before=f.runtime.snapshot();var writes=f.plan(A,10);assertEquals(before,f.runtime.snapshot());
        var engine=new CanvasEffectEngine();engine.apply(writes);assertEquals(0,f.balance(B,10));engine.restore(writes);assertEquals(before,f.runtime.snapshot());assertEquals(0,f.player.get(SCORE));
        assertThrows(IllegalStateException.class,()->new CanvasEffectEngine().planForSubjects(f.item,f.item.canvas().nodes().getFirst().id(),EventType.ON_USE_AIR,new ExternalCanvasCompilerTest.Context(),s->f.player,id->Optional.empty(),p->true));
    }
    @Test void stalePlanCannotSpendCreditAgainAndMissingActorDoesNotRun(){
        var f=new Fixture("shared");var first=f.plan(A,10);var stale=f.plan(B,10);var engine=new CanvasEffectEngine();engine.apply(first);
        assertThrows(IllegalStateException.class,()->engine.apply(stale));assertEquals(1,f.player.get(SCORE));assertEquals(0,f.balance(A,10));assertTrue(f.plan(null,100).isEmpty());
    }
    @Test void authoredCreditSetIsAfterDebitAndCountsAsOneBalanceCommit(){
        var f=new Fixture("player");var doc=ExternalItemTimeBudgetTest.document();var out=ExternalItemTimeBudgetTest.node(doc,"out");out.addProperty("ref","timer:test:charge");out.addProperty("effect","set");out.addProperty("value",.5);
        var modified=ExternalItemTimeBudgetTest.compile(doc);var writes=f.plan(modified,A,10);assertEquals(1,writes.size());new CanvasEffectEngine().apply(writes);assertEquals(.5,f.balance(A,10));assertEquals(2,f.saves.get());
    }
    @Test void failureAfterNativeWritesRestoresEffectsAndSpentCreditWithoutAQueue(){
        var f=new Fixture("shared");var before=f.runtime.snapshot();var writes=new ArrayList<>(f.plan(A,10));
        writes.add(new CanvasEffectEngine.Write(null,null,null,null,null,null,List.of(),null,false,null,new CanvasBudgetTarget.Change(){public void apply(){throw new IllegalStateException("injected write failure");}public void restore(){}}));
        assertThrows(IllegalStateException.class,()->new CanvasEffectEngine().apply(writes));assertEquals(before,f.runtime.snapshot());assertEquals(0,f.player.get(SCORE));
        assertTrue(f.runtime.ready(100).isEmpty());new CanvasEffectEngine().apply(f.plan(A,100));assertEquals(1,f.player.get(SCORE));
    }
    @Test void checksBeforeTriggerSeeFundedCreditAndAfterTriggerSeeConsumption(){
        var f=new Fixture("player");var doc=ExternalItemTimeBudgetTest.document();var board=ExternalItemTimeBudgetTest.board(doc);
        for(String id:List.of("pre","post"))board.getAsJsonArray("nodes").add(com.google.gson.JsonParser.parseString("{\"id\":\""+id+"\",\"type\":\"check\",\"mode\":\"all\",\"priority\":1,\"conditions\":[{\"source\":\"actor\",\"ref\":\"timer:test:charge\",\"op\":\"==\",\"right\":\"number\",\"value\":"+(id.equals("pre")?1:0)+"}]}"));
        var edges=board.getAsJsonArray("edges");edges.get(1).getAsJsonObject().addProperty("to","pre");edges.get(2).getAsJsonObject().addProperty("to","post");
        edges.add(com.google.gson.JsonParser.parseString("{\"from\":\"pre\",\"to\":\"t\",\"port\":\"yes\"}"));edges.add(com.google.gson.JsonParser.parseString("{\"from\":\"post\",\"to\":\"out\",\"port\":\"yes\"}"));
        new CanvasEffectEngine().apply(f.plan(ExternalItemTimeBudgetTest.compile(doc),A,10));assertEquals(1,f.player.get(SCORE));assertEquals(0,f.balance(A,10));
    }
    @Test void ordinaryAndBudgetFanInDeduplicateSharedOutputCard(){
        var f=new Fixture("player");var doc=ExternalItemTimeBudgetTest.document();var board=ExternalItemTimeBudgetTest.board(doc);
        board.getAsJsonArray("nodes").add(com.google.gson.JsonParser.parseString("{\"id\":\"plain\",\"type\":\"trigger\",\"event\":\"use_air\"}"));
        board.getAsJsonArray("edges").add(com.google.gson.JsonParser.parseString("{\"from\":\"root\",\"to\":\"plain\",\"port\":\"next\"}"));board.getAsJsonArray("edges").add(com.google.gson.JsonParser.parseString("{\"from\":\"plain\",\"to\":\"out\",\"port\":\"next\"}"));
        new CanvasEffectEngine().apply(f.plan(ExternalItemTimeBudgetTest.compile(doc),A,10));assertEquals(1,f.player.get(SCORE));assertEquals(0,f.balance(A,10));
    }
    @Test void itemAndRulePersistenceAreSeparateAndReloadDoesNotReset(@TempDir Path path)throws Exception {
        var f=new Fixture("shared");new CanvasEffectEngine().apply(f.plan(A,10));var items=new CanvasTimeBudgetStore(path,CanvasTimeBudgetStore.Kind.ITEM);items.save(f.runtime.snapshot());
        assertTrue(Files.exists(path.resolve("creator-item-budgets.json")));assertFalse(Files.exists(path.resolve("creator-rule-budgets.json")));assertTrue(new CanvasTimeBudgetStore(path).catalog().entries().isEmpty());
        assertEquals(f.runtime.snapshot(),new CanvasTimeBudgetStore(path,CanvasTimeBudgetStore.Kind.ITEM).find(SOURCE,"test"));
    }
    @Test void readyCodeMustResolveTogetherWithStaticOutputsAndPriorityIsReplanned(){
        var f=new Fixture("player");var base=f.item.events().getFirst();var nodes=new ArrayList<>(base.nodes());
        var access=new CanvasJavaScript.Access(Map.of(SCORE.toString(),new CanvasJavaScript.Binding(SCORE.toString(),VariableDomain.PLAYER)),Set.of(SCORE.toString()),Set.of(SCORE.toString()),Set.of(),Set.of());
        var script=new CanvasJavaScript(UUID.randomUUID(),"actor.set('test:score', 7);",Map.of("actor",access));
        int scriptIndex=nodes.size();nodes.add(new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of(),null,false,script));
        for(int i=0;i<scriptIndex;i++)if(nodes.get(i).trigger()){
            var n=nodes.get(i);var edges=new ArrayList<>(n.outputs());edges.add(new CanvasItemProgram.Edge(scriptIndex,true));
            nodes.set(i,new CanvasEventProgram.Node(n.tests(),n.all(),n.priority(),n.effect(),edges,n.region(),true,n.script()));
        }
        var program=new CanvasEventProgram(base.owner(),base.event(),nodes,base.id(),base.schedule(),base.combination(),base.delay(),base.transition(),base.changeWatch(),base.timeWindow(),base.actionInterval(),base.functionSource(),base.sequence());
        // Internal proposal test: no publication capability is inferred from constructing a graph.
        var item=new ItemBlueprint(f.item.id(),f.item.name(),f.item.appearance(),f.item.description(),f.item.capabilities(),f.item.states(),f.item.initialValues(),f.item.layout(),f.item.canvas(),List.of(program),Map.of());
        var input=new StudioDataInput.Context(){public boolean available(VariableDomain d){return true;}public OptionalDouble variable(VariableDomain d,VariableId id){return f.player.getRaw(id);}public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}};
        var definition=new VariableDefinition(SCORE,"分数",VariableType.FLOAT,0,0,0,"",VariableDomain.PLAYER,false,false);
        var prepared=CanvasItemBudgetPlanner.prepare(item,base.owner(),base.event(),A,10,input,s->f.player,id->Optional.of(definition),p->true,Map.of(),"code-qa");
        assertTrue(prepared.scripted());assertThrows(IllegalStateException.class,prepared::writes);assertEquals(0,f.player.get(SCORE));
        assertThrows(IllegalArgumentException.class,()->prepared.resolve(List.of()));
        var effects=new ArrayList<>(prepared.outputs().getFirst().evaluation().effects());effects.add(new CanvasEventProgram.Effect("set",VariableDomain.PLAYER,SCORE.toString(),7,99));
        new CanvasEffectEngine().apply(prepared.resolve(List.of(effects)));assertEquals(7,f.player.get(SCORE),"static + code share one priority decision, not sequential preplanned writes");
    }
}
