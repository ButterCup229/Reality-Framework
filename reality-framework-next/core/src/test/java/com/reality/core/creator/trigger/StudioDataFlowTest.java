package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioCondition;
import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class StudioDataFlowTest {
    private static StudioDataInput v(VariableDomain domain){return StudioDataInput.variable(domain,"test:x");}
    private static final StudioDataInput.Context CONTEXT=new StudioDataInput.Context(){
        public boolean available(VariableDomain source){return source!=VariableDomain.ENTITY;}
        public OptionalDouble variable(VariableDomain source,VariableId id){return id.path().equals("x")?OptionalDouble.of(switch(source){case PLAYER->20;case WORLD->30;case ITEM->4;default->0;}):OptionalDouble.empty();}
        public OptionalDouble builtin(VariableDomain source,String key){return source==VariableDomain.PLAYER&&key.equals("health")?OptionalDouble.of(12):OptionalDouble.empty();}
    };
    @Test void mixedSourcesCanBeCombinedWithoutNameCollisions(){var sum=StudioDataInput.calculate(StudioDataInput.Kind.ADD,v(VariableDomain.PLAYER),v(VariableDomain.WORLD));var result=StudioDataInput.calculate(StudioDataInput.Kind.MULTIPLY,sum,v(VariableDomain.ITEM));assertEquals(200,result.read(CONTEXT).orElseThrow());assertEquals(3,result.references().size());}
    @Test void bothSidesCanReadValues(){var c=StudioCondition.compare(v(VariableDomain.PLAYER),ComparisonOperator.LESS_THAN,v(VariableDomain.WORLD));assertEquals(StudioCondition.Verdict.YES,c.evaluate(CONTEXT,new ArrayList<>()));}
    @Test void nativePropertiesAndCustomValuesCanMix(){var c=StudioCondition.compare(StudioDataInput.builtin(VariableDomain.PLAYER,"health"),ComparisonOperator.LESS_THAN,v(VariableDomain.PLAYER));assertEquals(StudioCondition.Verdict.YES,c.evaluate(CONTEXT,new ArrayList<>()));}
    @Test void unavailableSourceNeverBecomesZero(){assertTrue(v(VariableDomain.ENTITY).read(CONTEXT).isEmpty());}
    @Test void missingIsNotZero(){var c=StudioCondition.compare(StudioDataInput.variable(VariableDomain.PLAYER,"test:missing"),ComparisonOperator.EQUAL,StudioDataInput.constant(0));assertEquals(StudioCondition.Verdict.UNAVAILABLE,c.evaluate(CONTEXT,new ArrayList<>()));}
    @Test void negationDoesNotConvertMissingDataToSuccess(){var c=StudioCondition.compare(v(VariableDomain.ENTITY),ComparisonOperator.LESS_THAN,StudioDataInput.constant(1));assertEquals(StudioCondition.Verdict.UNAVAILABLE,StudioCondition.group(StudioCondition.Kind.NOT,List.of(c)).evaluate(CONTEXT,new ArrayList<>()));}
    @Test void hasAndNotHasRequireContext(){for(var kind:List.of(StudioCondition.Kind.HAS,StudioCondition.Kind.NOT_HAS)){var c=new StudioCondition(UUID.randomUUID(),kind,v(VariableDomain.ENTITY),ComparisonOperator.EQUAL,StudioDataInput.constant(0),List.of());assertEquals(StudioCondition.Verdict.UNAVAILABLE,c.evaluate(CONTEXT,new ArrayList<>()));}}
    @Test void notHasOnAvailableSourceCanSucceed(){var c=new StudioCondition(UUID.randomUUID(),StudioCondition.Kind.NOT_HAS,StudioDataInput.variable(VariableDomain.ITEM,"test:missing"),ComparisonOperator.EQUAL,StudioDataInput.constant(0),List.of());assertEquals(StudioCondition.Verdict.YES,c.evaluate(CONTEXT,new ArrayList<>()));}
    @Test void emptyGroupCannotActivateState(){assertEquals(StudioCondition.Verdict.UNAVAILABLE,StudioCondition.group(StudioCondition.Kind.ALL,List.of()).evaluate(CONTEXT,new ArrayList<>()));}
    @Test void logicalGroupsAndTraceHaveStableNodeIdentities(){var yes=StudioCondition.compare(StudioDataInput.constant(1),ComparisonOperator.EQUAL,StudioDataInput.constant(1));var no=StudioCondition.compare(StudioDataInput.constant(0),ComparisonOperator.EQUAL,StudioDataInput.constant(1));var trace=new ArrayList<StudioCondition.Trace>();assertEquals(StudioCondition.Verdict.YES,StudioCondition.group(StudioCondition.Kind.ANY,List.of(yes,no)).evaluate(CONTEXT,trace));assertEquals(3,trace.size());assertEquals(yes.id(),trace.getFirst().id());}
    @Test void duplicateIdsAreRejected(){var c=StudioCondition.compare(StudioDataInput.constant(1),ComparisonOperator.EQUAL,StudioDataInput.constant(1));assertThrows(IllegalArgumentException.class,()->StudioCondition.group(StudioCondition.Kind.ALL,List.of(c,c)));}
    @Test void divisionByZeroIsUnavailable(){assertTrue(StudioDataInput.calculate(StudioDataInput.Kind.DIVIDE,StudioDataInput.constant(1),StudioDataInput.constant(0)).read(CONTEXT).isEmpty());}
    @Test void overflowIsUnavailableRatherThanClamped(){assertTrue(StudioDataInput.calculate(StudioDataInput.Kind.MULTIPLY,StudioDataInput.constant(Double.MAX_VALUE),StudioDataInput.constant(2)).read(CONTEXT).isEmpty());}
    @Test void supportedArithmetic(){assertEquals(16,StudioDataInput.calculate(StudioDataInput.Kind.SUBTRACT,v(VariableDomain.PLAYER),v(VariableDomain.ITEM)).read(CONTEXT).orElseThrow());assertEquals(5,StudioDataInput.calculate(StudioDataInput.Kind.DIVIDE,v(VariableDomain.PLAYER),v(VariableDomain.ITEM)).read(CONTEXT).orElseThrow());assertEquals(4,StudioDataInput.calculate(StudioDataInput.Kind.MIN,v(VariableDomain.PLAYER),v(VariableDomain.ITEM)).read(CONTEXT).orElseThrow());assertEquals(20,StudioDataInput.calculate(StudioDataInput.Kind.MAX,v(VariableDomain.PLAYER),v(VariableDomain.ITEM)).read(CONTEXT).orElseThrow());}
    @Test void noNonFiniteConstants(){assertThrows(IllegalArgumentException.class,()->StudioDataInput.constant(Double.NaN));assertThrows(IllegalArgumentException.class,()->StudioDataInput.constant(Double.POSITIVE_INFINITY));}
}
