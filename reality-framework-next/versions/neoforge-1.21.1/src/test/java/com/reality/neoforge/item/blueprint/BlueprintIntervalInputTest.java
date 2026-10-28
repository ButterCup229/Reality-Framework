package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasTimer;
import com.reality.core.creator.trigger.CanvasTriggerMounts;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.event.EventContext;
import com.reality.core.event.EventType;
import com.reality.core.holder.SimpleVariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Small adapter checks that do not launch a world or access Minecraft item registries. */
class BlueprintIntervalInputTest {
    private static final UUID OWNER=UUID.randomUUID();
    private static CanvasTimer clock(){return new CanvasTimer("interval","tick",20,0,0,0,0,23999);}
    private static List<CanvasEventProgram.Node> nodes(){return List.of(
            new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of(new CanvasItemProgram.Edge(1,true)),null,true),
            new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,new CanvasEventProgram.Effect("add",VariableDomain.WORLD,"clock:result",1,0,null,"shared-output"),List.of()));}
    private static CanvasEventProgram program(String mode,boolean delayed){
        var combination=new CanvasEventCombination(mode,List.of(EventType.ON_EAT_COMPLETE,EventType.INTERVAL),0);
        var delay=delayed?new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"delay","tick",40,"continue")):null;
        return new CanvasEventProgram(OWNER,EventType.ON_EAT_COMPLETE,nodes(),UUID.randomUUID(),clock(),combination,delay);
    }
    private static EventContext event(EventType type,Object due){
        var builder=EventContext.builder(type,"reality:crafted/test").withGameTime(20).withDeduplicationKey("pulse:20");
        if(due!=null)builder.withAttribute("external_due_programs",due);return builder.build();
    }

    @Test void actionIntervalReadsOriginalEventTimeWithoutRememberingClicksOrCreatingTickInputs(){
        var p=new CanvasEventProgram(OWNER,EventType.ON_USE_AIR,nodes(),UUID.randomUUID(),null,null,null,null,null,null,20L);
        var early=EventContext.builder(EventType.ON_USE_AIR,"reality:crafted/test").withGameTime(19).build();
        var due=EventContext.builder(EventType.ON_USE_AIR,"reality:crafted/test").withGameTime(20).build();
        assertFalse(BlueprintFunctionRuntime.acceptsInput(p,early));assertFalse(BlueprintFunctionRuntime.acceptsInput(p,event(EventType.INTERVAL,Set.of(p.id()))));
        assertTrue(BlueprintFunctionRuntime.acceptsInput(p,due));assertTrue(BlueprintFunctionRuntime.acceptsInput(p,due),"querying does not mutate or consume an input");assertFalse(BlueprintFunctionRuntime.acceptsInput(p,early),"old input remains outside its original time");
        assertFalse(BlueprintFunctionRuntime.acceptsInput(p,event(EventType.ON_EAT_COMPLETE,null)));
        assertFalse(BlueprintFunctionRuntime.acceptsInput(p,EventContext.builder(EventType.ON_USE_AIR,"reality:crafted/test").withGameTime(21).build()));
    }

    @Test void actionInputsRemainEligibleWithoutClockTokenButOnlyOwnDueIntervalIsAccepted(){
        for(String mode:List.of("any","all","ordered")){
            var program=program(mode,false);
            assertTrue(BlueprintFunctionRuntime.acceptsInput(program,event(EventType.ON_EAT_COMPLETE,null)));
            assertTrue(BlueprintFunctionRuntime.acceptsInput(program,event(EventType.ON_EAT_COMPLETE,Set.of(UUID.randomUUID()))));
            assertFalse(BlueprintFunctionRuntime.acceptsInput(program,event(EventType.INTERVAL,null)));
            assertFalse(BlueprintFunctionRuntime.acceptsInput(program,event(EventType.INTERVAL,Set.of(UUID.randomUUID()))));
            assertFalse(BlueprintFunctionRuntime.acceptsInput(program,event(EventType.INTERVAL,program.id().toString())));
            assertTrue(BlueprintFunctionRuntime.acceptsInput(program,event(EventType.INTERVAL,Set.of(program.id()))));
            assertFalse(BlueprintFunctionRuntime.acceptsInput(program,event(EventType.ON_DAMAGE,Set.of(program.id()))));
        }
    }

    @Test void waitingCombinationUsesSameActualInputGateAndLegacyTimersKeepTheirOwnToken(){
        var delayed=program("all",true);
        assertTrue(BlueprintFunctionRuntime.acceptsInput(delayed,event(EventType.ON_EAT_COMPLETE,null)));
        assertFalse(BlueprintFunctionRuntime.acceptsInput(delayed,event(EventType.INTERVAL,Set.of(UUID.randomUUID()))));
        assertTrue(BlueprintFunctionRuntime.acceptsInput(delayed,event(EventType.INTERVAL,Set.of(delayed.id()))));
        for(String mode:List.of("interval","once","daily","window")){
            var timer=new CanvasTimer(mode,"tick",20,0,0,0,0,23999);
            var legacy=new CanvasEventProgram(OWNER,EventType.INTERVAL,nodes(),UUID.randomUUID(),timer);
            assertFalse(BlueprintFunctionRuntime.acceptsInput(legacy,event(EventType.ON_EAT_COMPLETE,null)));
            assertFalse(BlueprintFunctionRuntime.acceptsInput(legacy,event(EventType.INTERVAL,Set.of(delayed.id()))));
            assertTrue(BlueprintFunctionRuntime.acceptsInput(legacy,event(EventType.INTERVAL,Set.of(legacy.id()))));
        }
    }

    @Test void repeatedAlreadyCollectedIntervalDoesNotReplaceAllProgress(){
        var combination=program("all",false).combination();
        var first=BlueprintCombinationRuntime.advance(combination,EventType.INTERVAL,20,"tick:20",CanvasEventCombination.State.empty());
        assertFalse(first.fire());
        for(int now=40;now<=20000;now+=20){
            var repeated=BlueprintCombinationRuntime.advance(combination,EventType.INTERVAL,now,"tick:"+now,first.next());
            assertFalse(repeated.fire());assertSame(first.next(),repeated.next(),"no second component update for an unchanged ALL bit");
        }
        var complete=BlueprintCombinationRuntime.advance(combination,EventType.ON_EAT_COMPLETE,20001,"eat:1",first.next());
        assertTrue(complete.fire());assertEquals(0,complete.next().mask());
        assertFalse(BlueprintCombinationRuntime.advance(combination,EventType.ON_EAT_COMPLETE,20002,"eat:2",complete.next()).fire(),"new cycle needs another interval");
    }

    @Test void expiryAndTimeRollbackStillReplaceTheAcceptedIntervalState(){
        var combination=new CanvasEventCombination("all",List.of(EventType.INTERVAL,EventType.ON_EAT_COMPLETE),5);
        var first=BlueprintCombinationRuntime.advance(combination,EventType.INTERVAL,10,"tick:10",CanvasEventCombination.State.empty());
        assertSame(first.next(),BlueprintCombinationRuntime.advance(combination,EventType.INTERVAL,15,"tick:15",first.next()).next());
        var expired=BlueprintCombinationRuntime.advance(combination,EventType.INTERVAL,16,"tick:16",first.next());
        assertEquals(16L,expired.next().started());assertNotSame(first.next(),expired.next());
        var rewind=BlueprintCombinationRuntime.advance(combination,EventType.INTERVAL,5,"tick:5",first.next());
        assertEquals(5L,rewind.next().started());assertNotSame(first.next(),rewind.next());
    }

    @Test void orderedRepeatedEventsAndAnyClockAreNotIncorrectlyCoalesced(){
        var ordered=new CanvasEventCombination("ordered",List.of(EventType.INTERVAL,EventType.INTERVAL,EventType.ON_EAT_COMPLETE),0);
        var first=BlueprintCombinationRuntime.advance(ordered,EventType.INTERVAL,20,"tick:20",CanvasEventCombination.State.empty());
        var second=BlueprintCombinationRuntime.advance(ordered,EventType.INTERVAL,40,"tick:40",first.next());
        assertEquals(2,second.next().cursor());assertNotEquals(first.next(),second.next());
        assertTrue(BlueprintCombinationRuntime.advance(ordered,EventType.ON_EAT_COMPLETE,41,"eat",second.next()).fire());
        var any=program("any",false).combination();
        var one=BlueprintCombinationRuntime.advance(any,EventType.INTERVAL,20,"tick:20",CanvasEventCombination.State.empty());
        assertTrue(one.fire());assertTrue(BlueprintCombinationRuntime.advance(any,EventType.INTERVAL,40,"tick:40",one.next()).fire());
    }

    @Test void twoDueClockBranchesStillShareOneEffectCardOutput(){
        var first=program("any",false);var second=program("any",false);
        var item=new ItemBlueprint(UUID.randomUUID(),"clock","minecraft:stick","",ItemBlueprint.Capabilities.empty(),List.of(),Map.of(),Map.of(),null,List.of(first,second));
        var id=VariableId.parse("clock:result");var world=SimpleVariableHolder.world();world.set(id,0);
        var definition=new VariableDefinition(id,"result",VariableType.FLOAT,0,100,0,"",VariableDomain.WORLD,false,false);
        var pulse=event(EventType.INTERVAL,Set.of(first.id(),second.id()));var engine=new CanvasEffectEngine();
        var writes=engine.plan(item,OWNER,EventType.INTERVAL,null,Map.of(VariableDomain.WORLD,world),key->key.equals(id)?Optional.of(definition):Optional.empty(),p->BlueprintFunctionRuntime.acceptsInput(p,pulse));
        assertEquals(1,writes.size());engine.apply(writes);assertEquals(1,world.get(id));
    }
}
