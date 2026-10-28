package com.reality.common.creator.trigger;

import com.reality.common.creator.authoring.ExternalCanvasCompilerTest;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSequence;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasSequenceBudget;
import com.reality.core.creator.trigger.CanvasTimeBudget;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;

import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasSequenceBudgetPlannerTest {
    static final UUID OWNER=UUID.randomUUID(),A=UUID.randomUUID(),B=UUID.randomUUID(),SOURCE=UUID.randomUUID();
    static final EventType USE=EventType.ON_USE_AIR,ATTACK=EventType.ON_DAMAGE;
    static final StudioDataInput.Context INPUT=new ExternalCanvasCompilerTest.Context();
    static CanvasSequenceBudget budget(String name,String scope){
        return new CanvasSequenceBudget(UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                new CanvasTimeBudgetBinding(true,"test:"+name,name,new CanvasTimeBudget("pause_ready",scope,"tick",10,1,1,2,1,0)));
    }
    static CanvasEventProgram program(CanvasSequenceBudget first,CanvasSequenceBudget second,CanvasEventCombination inner){
        var stages=List.of(new CanvasEventSequence.Stage(0,null,null,inner,null,null,null,first),
                new CanvasEventSequence.Stage(1,null,null,new CanvasEventCombination("any",List.of(ATTACK),0),null,null,null,second));
        return new CanvasEventProgram(OWNER,inner.events().getFirst(),List.of(
                new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of(new CanvasItemProgram.Edge(1,true)),null,true),
                new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of(),null,true)),
                UUID.randomUUID(),null,new CanvasEventCombination("staged",stages.stream().flatMap(s->s.input().events().stream()).distinct().toList(),0),null,null,null,null,null,null,new CanvasEventSequence(stages));
    }
    static CanvasEventProgram program(CanvasSequenceBudget first,CanvasSequenceBudget second){return program(first,second,new CanvasEventCombination("any",List.of(USE),0));}
    static Map<UUID,CanvasTimeBudgetRuntime> clocks(CanvasEventProgram p){
        var result=new HashMap<UUID,CanvasTimeBudgetRuntime>();for(var stage:p.sequence().stages())if(stage.budget()!=null){var b=stage.budget();
            result.put(b.id(),new CanvasTimeBudgetRuntime(SOURCE,b.id().toString(),b.binding().value(),stage.input(),0,null,s->{}));
        }return result;
    }
    static List<CanvasEffectEngine.Write> writes(CanvasSequenceBudgetPlanner planner){return planner.writes(List.of(),s->null,VariableDomain.ITEM,A,null,id->Optional.empty());}
    @Test void eachSuccessfulStepSpendsOnlyItselfAndNeverRefundsAnEarlierStep(){
        var one=budget("one","player");var two=budget("two","player");var p=program(one,two);var clocks=clocks(p);var engine=new CanvasEffectEngine();
        var early=new CanvasSequenceBudgetPlanner(1,clocks::get);var no=early.advance(p,USE,1,"early",null,INPUT,A);assertFalse(no.accepted());assertEquals(0,no.step().next().cursor());assertTrue(writes(early).isEmpty());
        var first=new CanvasSequenceBudgetPlanner(10,clocks::get);var step=first.advance(p,USE,10,"use",null,INPUT,A);assertEquals(1,step.step().next().cursor());
        assertEquals(1,clocks.get(one.id()).balance(A,10).balance().doubleValue());engine.apply(writes(first));
        assertEquals(0,clocks.get(one.id()).balance(A,10).balance().doubleValue());assertEquals(1,clocks.get(two.id()).balance(A,10).balance().doubleValue());
        // Cancelling the remaining sequence only discards its event progress.
        var cancelled=new CanvasSequenceBudgetPlanner(11,clocks::get);assertTrue(writes(cancelled).isEmpty());assertEquals(0,clocks.get(one.id()).balance(A,11).balance().doubleValue());
        var last=new CanvasSequenceBudgetPlanner(11,clocks::get);assertTrue(last.advance(p,ATTACK,11,"attack",step.step().next(),INPUT,A).step().fire());engine.apply(writes(last));
        assertEquals(0,clocks.get(two.id()).balance(A,11).balance().doubleValue());
    }
    @Test void sharedTriggerFanOutSpendsOnceAndUnfundedRepeatedActionDoesNotAdvance(){
        var b=budget("shared","shared");var p=program(b,null);var copy=program(b,null);var clocks=clocks(p);var planner=new CanvasSequenceBudgetPlanner(10,clocks::get);
        assertTrue(planner.advance(p,USE,10,"click",null,INPUT,A).accepted());assertTrue(planner.advance(copy,USE,10,"click",null,INPUT,A).accepted());
        assertEquals(1,writes(planner).size());new CanvasEffectEngine().apply(writes(planner));
        assertFalse(new CanvasSequenceBudgetPlanner(11,clocks::get).advance(p,USE,11,"another",null,INPUT,B).accepted());
    }
    @Test void partialCardNeedsFundingButDoesNotConsumeUntilAllItsMembersComplete(){
        var b=budget("all","player");var p=program(b,null,new CanvasEventCombination("all",List.of(USE,EventType.ON_EAT_COMPLETE),3));var clocks=clocks(p);
        var first=new CanvasSequenceBudgetPlanner(10,clocks::get);var partial=first.advance(p,USE,10,"use",null,INPUT,A);assertEquals(0,partial.step().next().cursor());assertTrue(writes(first).isEmpty());
        var last=new CanvasSequenceBudgetPlanner(11,clocks::get);var advanced=last.advance(p,EventType.ON_EAT_COMPLETE,11,"eat",partial.step().next(),INPUT,A);assertEquals(1,advanced.step().next().cursor());assertEquals(1,writes(last).size());
        var expired=new CanvasSequenceBudgetPlanner(14,clocks::get);assertEquals(0,expired.advance(p,EventType.ON_EAT_COMPLETE,14,"late",partial.step().next(),INPUT,A).step().next().cursor());assertTrue(writes(expired).isEmpty());
    }
    @Test void currentFailureRollsBackOnlyCurrentConsumptionAndSnapshotReloadKeepsPriorSpending(){
        var one=budget("first","player");var two=budget("last","player");var p=program(one,two);var clocks=clocks(p);var engine=new CanvasEffectEngine();
        var first=new CanvasSequenceBudgetPlanner(10,clocks::get);var progress=first.advance(p,USE,10,"a",null,INPUT,A);engine.apply(writes(first));
        var snapshot=clocks.get(one.id()).snapshot();clocks.put(one.id(),new CanvasTimeBudgetRuntime(SOURCE,one.id().toString(),snapshot.budget(),snapshot.actions(),999,snapshot,s->{}));
        var last=new CanvasSequenceBudgetPlanner(11,clocks::get);last.advance(p,ATTACK,11,"b",progress.step().next(),INPUT,A);
        var writes=new ArrayList<>(writes(last));writes.add(new CanvasEffectEngine.Write(null,null,null,null,null,null,List.of(),null,false,null,new CanvasBudgetTarget.Change(){public void apply(){throw new IllegalStateException("failure");}public void restore(){}}));
        assertThrows(IllegalStateException.class,()->engine.apply(writes));assertEquals(0,clocks.get(one.id()).balance(A,11).balance().doubleValue());assertEquals(1,clocks.get(two.id()).balance(A,11).balance().doubleValue());
        assertEquals(1,clocks.get(one.id()).balance(B,11).balance().doubleValue());
    }
    @Test void postDebitReadsAndAuthoredWritesShareOneCommitAndOrdinaryPathFailsClosed(){
        var b=budget("charge","player");var p=program(b,null);var clocks=clocks(p);var planner=new CanvasSequenceBudgetPlanner(10,clocks::get);
        assertNull(p.combinationInputPriority(USE,10,10,null,INPUT));planner.advance(p,USE,10,"a",null,INPUT,A);
        var subject=new StudioDataInput.Subject(VariableDomain.PLAYER,StudioDataInput.Role.ACTOR);
        var after=planner.after(CanvasEventSource.routed(INPUT,Set.of(b.id())),VariableDomain.ITEM,A,null);
        assertEquals(0,after.timer(subject,VariableId.parse(b.binding().id())).orElseThrow());assertTrue(after.eventSource(b.id()));assertFalse(after.eventSource(UUID.randomUUID()));
        var effect=new CanvasEventProgram.Effect("set",VariableDomain.PLAYER,b.binding().id(),.5,1,null,"card",StudioDataInput.Role.ACTOR,null,null,true);
        var writes=planner.writes(List.of(effect),s->null,VariableDomain.ITEM,A,null,id->Optional.empty());assertEquals(1,writes.size());new CanvasEffectEngine().apply(writes);assertEquals(.5,clocks.get(b.id()).balance(A,10).balance().doubleValue());
        assertEquals(p,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),CanvasEventProgram.class));
    }
    @Test void multipleRecipientsShareTheCommittedReceiptButAnotherInputDoesNot(){
        var b=budget("audience","player");var p=program(b,null);var clocks=clocks(p);var planner=new CanvasSequenceBudgetPlanner(10,clocks::get);var engine=new CanvasEffectEngine();
        assertTrue(planner.advance(p,USE,10,"same-input",null,INPUT,A).accepted());engine.apply(writes(planner));
        planner.nextDelivery();assertTrue(planner.advance(p,USE,10,"same-input",null,INPUT,A).accepted());assertTrue(writes(planner).isEmpty());
        assertFalse(new CanvasSequenceBudgetPlanner(10,clocks::get).advance(p,USE,10,"new-input",null,INPUT,A).accepted());
    }
    @Test void failedDeliveryDoesNotMakeAnUnacceptedLaterRecipientPay(){
        var b=budget("failure","player");var p=program(b,null);var clocks=clocks(p);var planner=new CanvasSequenceBudgetPlanner(10,clocks::get);
        planner.advance(p,USE,10,"input",null,INPUT,A);planner.nextDelivery();assertTrue(writes(planner).isEmpty());
        assertEquals(1,clocks.get(b.id()).balance(A,10).balance().doubleValue());
        var toggled=new CanvasSequenceBudget(b.id(),new CanvasTimeBudgetBinding(true,b.binding().id(),b.binding().name(),b.binding().value(),true));
        assertEquals(b.toString(),toggled.toString(),"display permission does not invalidate paid sequence progress");
    }
}
