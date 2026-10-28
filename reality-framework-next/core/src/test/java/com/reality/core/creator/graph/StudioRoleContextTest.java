package com.reality.core.creator.graph;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ItemResolutionCache;
import com.reality.core.creator.content.ItemState;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.core.rule.condition.ComparisonOperator;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.reality.core.creator.graph.StudioDataInput.Role.*;
import static org.junit.jupiter.api.Assertions.*;

class StudioRoleContextTest {
    static final StudioDataInput.Subject ACT=new StudioDataInput.Subject(VariableDomain.PLAYER,ACTOR),TGT=new StudioDataInput.Subject(VariableDomain.PLAYER,TARGET),OBS=new StudioDataInput.Subject(VariableDomain.PLAYER,OBSERVER);
    static final VariableId X=VariableId.parse("test:x");
    static class Context implements StudioDataInput.Context {
        double value;boolean present=true;Context(double value){this.value=value;}
        public boolean available(VariableDomain d){return d==VariableDomain.PLAYER;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return present&&id.equals(X)?OptionalDouble.of(value):OptionalDouble.empty();}
        public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.of(value);}
    }
    @Test void actorObserverTargetReadSameIdWithoutColliding(){
        var a=new Context(10);var b=new Context(20);var c=new Context(30);var input=new StudioRoleContext(a,Map.of(ACT,a,TGT,b,OBS,c));
        assertEquals(10,StudioDataInput.variable(ACT,"test:x").read(input).orElseThrow());assertEquals(20,StudioDataInput.variable(TGT,"test:x").read(input).orElseThrow());assertEquals(30,StudioDataInput.builtin(OBS,"health").read(input).orElseThrow());
        assertEquals(30,StudioDataInput.calculate(StudioDataInput.Kind.ADD,StudioDataInput.variable(ACT,"test:x"),StudioDataInput.variable(TGT,"test:x")).read(input).orElseThrow());
        assertTrue(StudioDataInput.variable(TGT,"test:x").read(a).isEmpty());assertTrue(StudioDataInput.variable(OBS,"test:x").read(a).isEmpty());
    }
    @Test void sameDomainRolesRemainSeparateOnColdCacheAndHits(){
        var a=new Context(10);var b=new Context(20);var input=new StudioRoleContext(a,Map.of(ACT,a,TGT,b));
        var condition=StudioCondition.compare(StudioDataInput.variable(ACT,"test:x"),ComparisonOperator.LESS_THAN,StudioDataInput.variable(TGT,"test:x"));
        var state=new ItemState(UUID.randomUUID(),"selected",true,condition,"minecraft:apple",null,null,ItemState.FoodMode.INHERIT,null);
        var item=new ItemBlueprint(UUID.randomUUID(),"roles","minecraft:stone","",ItemBlueprint.Capabilities.empty(),List.of(state),Map.of());var cache=new ItemResolutionCache(2,4);
        assertEquals("minecraft:apple",cache.resolve(item,input).appearance());assertEquals("minecraft:apple",cache.resolve(item,input).appearance());
        b.value=5;assertEquals("minecraft:stone",cache.resolve(item,input).appearance());b.value=20;assertEquals("minecraft:apple",cache.resolve(item,input).appearance());
        assertEquals(2,cache.evaluations());assertEquals(2,cache.hits());
        assertEquals("minecraft:stone",cache.resolve(item,new StudioRoleContext(a,Map.of(ACT,a))).appearance());
    }
    @Test void absentTargetDoesNotSelectEitherBranchIncludingMissingAndNo(){
        var a=new Context(10);var ref=StudioDataInput.variable(TGT,"test:x");var test=new CanvasItemProgram.Test(ref,"missing",StudioDataInput.constant(0));
        assertNull(CanvasItemProgram.test(List.of(test),true,a));
        var b=new Context(20);b.present=false;var input=new StudioRoleContext(a,Map.of(ACT,a,TGT,b));assertEquals(true,CanvasItemProgram.test(List.of(test),true,input));
        var output=new CanvasEventProgram.Effect("add",VariableDomain.WORLD,"test:w",1,0);
        for(boolean yes:List.of(true,false)){
            var graph=new CanvasEventProgram(UUID.randomUUID(),com.reality.core.event.EventType.ON_USE_COMPLETE,List.of(new CanvasEventProgram.Node(List.of(test),true,0,null,List.of(new CanvasItemProgram.Edge(1,yes))),new CanvasEventProgram.Node(List.of(),true,0,output,List.of())));
            assertTrue(graph.evaluate(a).isEmpty());
        }
    }
    @Test void rolesValidateDomainAndDefaultRemainsCompatible(){
        assertThrows(IllegalArgumentException.class,()->new StudioDataInput.Subject(VariableDomain.WORLD,TARGET));
        assertEquals(StudioDataInput.variable(VariableDomain.PLAYER,"test:x"),StudioDataInput.variable(new StudioDataInput.Subject(VariableDomain.PLAYER,DEFAULT),"test:x"));
        var base=new Context(10);assertEquals(10,StudioDataInput.variable(ACT,"test:x").read(base).orElseThrow());
        assertNull(new StudioRoleContext(base,Map.of(TGT,new Context(20))).position("target"));
    }
}
