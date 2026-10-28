package com.reality.common.creator.schema;

import com.reality.common.creator.authoring.ExternalItemTimeBudgetTest;
import com.reality.common.creator.content.ItemAuthoringSourceStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasItemBudgetPlanner;
import com.reality.common.creator.trigger.CanvasTimeBudgetRuntime;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventCombination;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalItemBudgetDelayTest {
    static final UUID A=UUID.randomUUID(),B=UUID.randomUUID(),SOURCE=UUID.randomUUID();
    static JsonObject document(){var doc=ExternalItemTimeBudgetTest.document();ExternalItemTimeBudgetTest.node(doc,"t").getAsJsonObject("mounts").add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":20,\"exit\":\"continue\"}"));return doc;}
    static class Fixture {
        final ItemBlueprint item;final CanvasTimeBudgetRuntime clock;final AtomicInteger saves=new AtomicInteger();final SimpleVariableHolder player=SimpleVariableHolder.player(A.toString());
        final StudioDataInput.Context input=new StudioDataInput.Context(){public boolean available(VariableDomain d){return true;}public OptionalDouble variable(VariableDomain d,VariableId id){return player.getRaw(id);}public OptionalDouble builtin(VariableDomain d,String k){return OptionalDouble.empty();}};
        Fixture(JsonObject doc){item=ExternalItemTimeBudgetTest.compile(doc);var p=item.events().getFirst();clock=new CanvasTimeBudgetRuntime(SOURCE,"item-delay",item.budgets().get(p.id()).value(),p.combination()==null?new CanvasEventCombination("any",List.of(p.event()),0):p.combination(),0,null,s->saves.incrementAndGet());clock.checkpoint();player.set(VariableId.parse("test:score"),0);}
        CanvasItemBudgetPlanner.Planned prepare(UUID actor,EventType event,long now,boolean available){return CanvasItemBudgetPlanner.prepare(item,item.canvas().nodes().getFirst().id(),event,actor,now,input,s->player,id->Optional.of(new VariableDefinition(id,"次数",VariableType.FLOAT,0,0,0,"",VariableDomain.PLAYER,false,false)),p->available,Map.of(item.events().getFirst().id(),clock),actor+":"+event+":"+now);}
        double balance(UUID actor,long now){return clock.balance(actor,now).balance().doubleValue();}
    }
    @Test void compilerKeepsDelayBudgetRolesAndDraftIntact(){
        var doc=document();var before=doc.deepCopy();var item=ExternalItemTimeBudgetTest.compile(doc);assertEquals(before,doc);assertTrue(TimeConditionSchema.itemBudgetDelay(item));assertTrue(item.requiresIndividual());
        var out=ExternalItemTimeBudgetTest.node(doc,"out");out.addProperty("ref","timer:test:charge");assertDoesNotThrow(()->ExternalItemTimeBudgetTest.compile(doc));out.addProperty("target","target");assertThrows(RuntimeException.class,()->ExternalItemTimeBudgetTest.compile(doc));
    }
    @Test void oldCatalogSnapshotAndExactAuthorSourceRefuseNewMeaning(){
        var doc=document();var item=ExternalItemTimeBudgetTest.compile(doc);var hash=ItemDefinitionSnapshotStore.fingerprint(item);
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(33,List.of(item)));
        assertThrows(IllegalArgumentException.class,()->new ItemDefinitionSnapshotStore.Entry(11,hash,item.id(),item));
        assertThrows(IllegalArgumentException.class,()->new ItemAuthoringSourceStore.Source(11,item.id(),hash,"item-budget",doc));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(34,List.of(item)));
        assertDoesNotThrow(()->new ItemDefinitionSnapshotStore.Entry(12,hash,item.id(),item));
        assertEquals(item,ExternalItemTimeBudgetTest.compile(ItemAuthoringSourceStore.create(item.id(),doc,"item-budget",item).document()));
    }
    @Test void insufficientInputDoesNotQueueAndFundedPlanningDefersAllOutputs(){
        var f=new Fixture(document());var early=f.prepare(A,EventType.ON_USE_AIR,1,true);assertTrue(early.writes().isEmpty());assertTrue(early.delayed().isEmpty());
        var before=f.clock.snapshot();var paid=f.prepare(A,EventType.ON_USE_AIR,10,true);assertEquals(before,f.clock.snapshot());assertEquals(1,paid.delayed().size());
        var engine=new CanvasEffectEngine();engine.apply(paid.writes());assertEquals(0,f.balance(A,10));assertEquals(0,f.player.get(VariableId.parse("test:score")),"delay must not emit its outputs at acceptance");assertTrue(f.clock.snapshot().pending().isEmpty(),"the physical queue is the only wait owner");
        engine.restore(paid.writes());assertEquals(before,f.clock.snapshot(),"queue refusal restores debit and combination progress");
    }
    @Test void waitingSourceAndMissingActorDoNotSpendOrAdvance(){
        var f=new Fixture(document());assertTrue(f.prepare(A,EventType.ON_USE_AIR,10,false).delayed().isEmpty());assertTrue(f.prepare(null,EventType.ON_USE_AIR,10,true).writes().isEmpty());assertEquals(1,f.saves.get());
    }
    @Test void explicitCombinationPaysAtFinalFundedActionAndDoesNotMixPlayers(){
        var doc=document();var n=ExternalItemTimeBudgetTest.node(doc,"t");n.add("events",JsonParser.parseString("[\"use_air\",\"attack\"]"));n.addProperty("eventMode","all");var f=new Fixture(doc);var e=new CanvasEffectEngine();
        var a=f.prepare(A,EventType.ON_USE_AIR,10,true);assertTrue(a.delayed().isEmpty());e.apply(a.writes());assertEquals(1,f.balance(A,10));
        var b=f.prepare(B,EventType.ON_DAMAGE,10,true);assertTrue(b.delayed().isEmpty());e.apply(b.writes());
        var complete=f.prepare(A,EventType.ON_DAMAGE,11,true);assertEquals(1,complete.delayed().size());e.apply(complete.writes());assertEquals(0,f.balance(A,11));assertEquals(1,f.balance(B,11));
    }
    @Test void postTriggerCreditOutputIsNotAppliedEarlyAndStaleDebitIsRejected(){
        var doc=document();ExternalItemTimeBudgetTest.node(doc,"out").addProperty("ref","timer:test:charge");var f=new Fixture(doc);
        var paid=f.prepare(A,EventType.ON_USE_AIR,10,true);var stale=f.prepare(A,EventType.ON_USE_AIR,10,true);var engine=new CanvasEffectEngine();engine.apply(paid.writes());assertEquals(0,f.balance(A,10));
        assertThrows(IllegalStateException.class,()->engine.apply(stale.writes()));assertEquals(0,f.balance(A,10));
    }
}
