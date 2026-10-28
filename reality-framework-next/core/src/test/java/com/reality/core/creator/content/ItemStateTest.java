package com.reality.core.creator.content;

import com.reality.core.creator.graph.CardGraph;
import com.reality.core.creator.graph.StudioCondition;
import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ItemStateTest {
    private static final StudioDataInput.Context EMPTY=new StudioDataInput.Context(){public boolean available(VariableDomain d){return true;}public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.empty();}public OptionalDouble builtin(VariableDomain d,String k){return OptionalDouble.empty();}};
    private StudioCondition yes(){return StudioCondition.compare(StudioDataInput.constant(1),ComparisonOperator.EQUAL,StudioDataInput.constant(1));}
    private ItemState state(String name,ItemState.FoodMode mode,ItemBlueprint.Food food){return new ItemState(UUID.randomUUID(),name,true,yes(),"minecraft:apple",null,null,mode,food);}
    private ItemBlueprint blueprint(List<ItemState> states){return new ItemBlueprint(UUID.randomUUID(),"基础名称","minecraft:dirt","基础说明",new ItemBlueprint.Capabilities(new ItemBlueprint.Food(4,2,32,true,false)),states,Map.of());}
    @Test void defaultFallbackHasNoFakeStateIdentity(){var result=blueprint(List.of(ItemState.create())).resolve(EMPTY);assertNull(result.stateId());assertEquals("minecraft:dirt",result.appearance());assertEquals(StudioCondition.Verdict.UNAVAILABLE,result.trace().getFirst().verdict());}
    @Test void firstMatchingStateWinsAndInheritsUnmodifiedFields(){var first=state("优先",ItemState.FoodMode.INHERIT,null);var other=state("其次",ItemState.FoodMode.DISABLED,null);var result=blueprint(List.of(first,other)).resolve(EMPTY);assertEquals(first.id(),result.stateId());assertEquals("基础名称",result.name());assertEquals("基础说明",result.description());assertNotNull(result.capabilities().food());assertEquals("minecraft:apple",result.appearance());}
    @Test void disableIsDifferentFromInherit(){assertNull(blueprint(List.of(state("禁用",ItemState.FoodMode.DISABLED,null))).resolve(EMPTY).capabilities().food());}
    @Test void overrideCanEnableCapabilityAbsentInDefault(){var food=new ItemBlueprint.Food(-5,-10,1,true,false);var item=new ItemBlueprint(UUID.randomUUID(),"X","minecraft:dirt","",ItemBlueprint.Capabilities.empty(),List.of(state("可食",ItemState.FoodMode.OVERRIDE,food)),Map.of());assertEquals(food,item.resolve(EMPTY).capabilities().food());}
    @Test void disabledStateNeverMasksLaterState(){var s=state("停用",ItemState.FoodMode.DISABLED,null);var disabled=new ItemState(s.id(),s.name(),false,s.condition(),s.appearance(),s.displayName(),s.description(),s.foodMode(),s.food());var later=state("下一项",ItemState.FoodMode.INHERIT,null);assertEquals(later.id(),blueprint(List.of(disabled,later)).resolve(EMPTY).stateId());}
    @Test void descriptionCanBeExplicitlyEmpty(){var s=new ItemState(UUID.randomUUID(),"状态",true,yes(),null,"改名","",ItemState.FoodMode.INHERIT,null);var result=blueprint(List.of(s)).resolve(EMPTY);assertEquals("改名",result.name());assertEquals("",result.description());}
    @Test void overrideRequiresParametersAndNonOverrideRejectsHiddenFood(){var food=new ItemBlueprint.Food(1,1,1,true,true);assertThrows(IllegalArgumentException.class,()->state("坏覆盖",ItemState.FoodMode.OVERRIDE,null));assertThrows(IllegalArgumentException.class,()->state("隐含参数",ItemState.FoodMode.DISABLED,food));}
    @Test void legacyMissingFieldsAdaptOnlyInMemory(){var base=blueprint(null);assertEquals(List.of(),base.states());assertEquals(Map.of(),base.layout());}
    @Test void rejectsDuplicateStateIdentityAndInvalidInitialValues(){var s=ItemState.create();assertThrows(IllegalArgumentException.class,()->blueprint(List.of(s,s)));assertThrows(IllegalArgumentException.class,()->new ItemBlueprint(UUID.randomUUID(),"X","minecraft:dirt","",ItemBlueprint.Capabilities.empty(),List.of(),Map.of("test:x",Double.NaN)));}
    @Test void layoutCannotAffectConditionPriority(){var s=state("first",ItemState.FoodMode.INHERIT,null);var b=blueprint(List.of(s,state("second",ItemState.FoodMode.DISABLED,null)));var moved=new ItemBlueprint(b.id(),b.name(),b.appearance(),b.description(),b.capabilities(),b.states(),b.initialValues(),Map.of(s.id(),new ItemBlueprint.Position(-10000,10000)));assertEquals(b.resolve(EMPTY),moved.resolve(EMPTY));}
    @Test void scheduleSupportsEveryTickAndDoesNotRunInOtherLocation(){var schedule=new CardGraph.TickSchedule(1,CardGraph.TickLocation.GROUND);assertTrue(schedule.due(123,CardGraph.TickLocation.GROUND));assertFalse(schedule.due(123,CardGraph.TickLocation.INVENTORY));assertThrows(IllegalArgumentException.class,()->new CardGraph.TickSchedule(0,CardGraph.TickLocation.MAIN_HAND));}
    @Test void intervalIsExplicitAndModuloBased(){var schedule=new CardGraph.TickSchedule(7,CardGraph.TickLocation.OFF_HAND);assertTrue(schedule.due(14,CardGraph.TickLocation.OFF_HAND));assertFalse(schedule.due(15,CardGraph.TickLocation.OFF_HAND));}
}
