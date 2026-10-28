package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasConditionGatesTest {
    @Test void statelessAndConstantPathsStillAcceptNullContext(){var p=program(List.of(test(StudioDataInput.constant(1),"==",1)));assertEquals(7,p.triggerPriority(null));var nodes=new ArrayList<>(p.nodes());nodes.set(3,node(List.of(),4,false));var stateless=new CanvasEventProgram(p.owner(),p.event(),nodes,p.id(),null);assertEquals(1,stateless.evaluate(null).size());}
    static final StudioDataInput X=StudioDataInput.variable(VariableDomain.PLAYER,"test:x"),Y=StudioDataInput.variable(VariableDomain.PLAYER,"test:y");
    static CanvasItemProgram.Test test(StudioDataInput ref,String op,double value){return new CanvasItemProgram.Test(ref,op,StudioDataInput.constant(value));}
    static CanvasEventProgram.Node node(List<CanvasItemProgram.Test> tests,int next,boolean trigger){return new CanvasEventProgram.Node(tests,true,tests.isEmpty()?Integer.MIN_VALUE:7,null,next<0?List.of():List.of(new CanvasItemProgram.Edge(next,true)),null,trigger);}
    static CanvasEventProgram program(List<CanvasItemProgram.Test> tests){return new CanvasEventProgram(UUID.randomUUID(),EventType.ON_USE_COMPLETE,List.of(node(List.of(),1,false),node(tests,2,false),node(List.of(),3,true),node(List.of(test(Y,">=",2)),4,false),new CanvasEventProgram.Node(List.of(),true,0,new CanvasEventProgram.Effect("add",VariableDomain.WORLD,"test:out",1,0),List.of())),UUID.randomUUID(),null);}
    static class Input implements StudioDataInput.Context {
        Map<String,Double> values=new HashMap<>();int reads;boolean available=true;CanvasConditionGates.Snapshot snapshot;
        public boolean available(VariableDomain d){return available;}
        public OptionalDouble variable(VariableDomain d,VariableId id){reads++;var v=values.get(id.toString());return v==null?OptionalDouble.empty():OptionalDouble.of(v);}
        public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.of(1);}
        public CanvasConditionGates.Verdict condition(UUID p,int n){return snapshot!=null&&p.equals(snapshot.program().id())?snapshot.values().get(n):null;}
    }
    @Test void prefixUsesPublishedVerdictAndOutputReadsCurrentValue(){var p=program(List.of(test(X,"has",0)));var plan=new CanvasConditionGates(p);var c=new Input();c.values.put("test:x",0d);c.snapshot=plan.sample(c);assertTrue(c.snapshot.open(-1));int reads=c.reads;
        assertEquals(7,p.triggerPriority(c));assertEquals(reads,c.reads,"event must not re-read the enable condition");assertTrue(p.evaluateFromTrigger(c,7).isEmpty());c.values.put("test:y",2d);assertEquals(1,p.evaluateFromTrigger(c,7).size());assertEquals(List.of(Y),plan.liveReferences());}
    @Test void missingIsDifferentFromZeroAndResamplingDoesNotGenerateEvents(){var p=program(List.of(test(X,"has",0)));var plan=new CanvasConditionGates(p);var c=new Input();c.snapshot=plan.sample(c);assertFalse(c.snapshot.open(-1));assertNull(p.triggerPriority(c));c.values.put("test:x",0d);c.snapshot=plan.sample(c);assertTrue(c.snapshot.open(-1));c.values.clear();c.snapshot=plan.sample(c);assertFalse(c.snapshot.open(-1));}
    @Test void changedThresholdClosesAndReopens(){var plan=new CanvasConditionGates(program(List.of(test(X,">=",5))));var c=new Input();for(double value:new double[]{4,5,8,2,5}){c.values.put("test:x",value);var s=plan.sample(c);assertEquals(value>=5,s.open(-1));assertEquals(value>=5?Set.of():Set.of(2),s.closedTriggers());}}
    @Test void unavailableSubjectCannotTakeNoBranch(){var p=program(List.of(test(X,"has",0)));var nodes=new ArrayList<>(p.nodes());var n=nodes.get(1);nodes.set(1,new CanvasEventProgram.Node(n.tests(),true,7,null,List.of(new CanvasItemProgram.Edge(2,false))));p=new CanvasEventProgram(p.owner(),p.event(),nodes,p.id(),null);var c=new Input();var plan=new CanvasConditionGates(p);assertTrue(plan.sample(c).open(-1));c.available=false;c.snapshot=plan.sample(c);assertFalse(c.snapshot.open(-1));assertNull(p.triggerPriority(c));}
    @Test void anyAndConsecutiveChecksRemainIndependent(){var p=program(List.of(test(X,"has",0),test(Y,"has",0)));var nodes=new ArrayList<>(p.nodes());var n=nodes.get(1);nodes.set(1,new CanvasEventProgram.Node(n.tests(),false,7,null,n.outputs()));p=new CanvasEventProgram(p.owner(),p.event(),nodes,p.id(),null);var plan=new CanvasConditionGates(p);var a=new Input();var b=new Input();a.values.put("test:y",0d);assertTrue(plan.sample(a).open(-1));assertFalse(plan.sample(b).open(-1));assertEquals(Set.of(X,Y),plan.references());}
    @Test void clocksAttributesAndRandomAreNeverFrozen(){for(var ref:List.of(StudioDataInput.builtin(VariableDomain.PLAYER,"health"),StudioDataInput.timer(new StudioDataInput.Subject(VariableDomain.PLAYER,null),"test:timer"),StudioDataInput.random("test"))){var plan=new CanvasConditionGates(program(List.of(test(ref,">",0))));assertFalse(plan.active());assertTrue(plan.references().isEmpty());}}
    @Test void cachedRequirementCannotBypassRegion(){var p=program(List.of(test(X,"has",0)));var nodes=new ArrayList<>(p.nodes());var n=nodes.get(2);var region=new CanvasRegion("actor","dimension","fixed","minecraft:overworld",0,0,0,0,0,0,0,0,0,0);nodes.set(2,new CanvasEventProgram.Node(n.tests(),true,Integer.MIN_VALUE,null,n.outputs(),region,true));p=new CanvasEventProgram(p.owner(),p.event(),nodes,p.id(),null);var c=new Input();c.values.put("test:x",1d);c.snapshot=new CanvasConditionGates(p).sample(c);assertTrue(c.snapshot.open(-1));assertNull(p.triggerPriority(c),"missing actual position is not inside");}
}
