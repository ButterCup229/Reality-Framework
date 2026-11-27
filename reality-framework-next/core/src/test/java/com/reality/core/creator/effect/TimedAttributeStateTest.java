package com.reality.core.creator.effect;

import com.reality.core.holder.RuleEffectSource;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TimedAttributeStateTest {
    static final CanvasNativeAttributes.Bounds B=CanvasNativeAttributes.ATTRIBUTES.get("max_health");
    static CanvasNativeAttributes.Action timed(String op,double value,int ticks,String key){return new CanvasNativeAttributes.Action(op,"max_health",value,ticks,key);}
    static TimedAttributeState tick(TimedAttributeState s){return s.advance(B,x->true,true);}
    @Test void overlappingLifetimesRestoreOnlyRemainingLayers(){
        var s=TimedAttributeState.baseline(20).add(timed("attribute_set",40,4,"a"),null).add(timed("attribute_add",10,2,"b"),null);
        assertEquals(50,s.applied());s=tick(tick(s));assertEquals(40,s.applied());s=tick(tick(s));assertEquals(20,s.applied());assertTrue(s.layers().isEmpty());
    }
    @Test void sameCardRefreshesInsteadOfStacking(){
        var action=timed("attribute_add",10,4,"a");var s=tick(TimedAttributeState.baseline(20).add(action,null)).add(action,null);
        assertEquals(30,s.applied());assertEquals(1,s.layers().size());assertEquals(4,s.layers().getFirst().remaining());
    }
    @Test void latestSetExpiresWithoutRevivingAnExpiredOlderSet(){
        var s=TimedAttributeState.baseline(20).add(timed("attribute_set",40,1,"a"),null).add(timed("attribute_set",60,3,"b"),null);
        s=tick(s);assertEquals(60,s.applied());assertEquals(20,tick(tick(s)).applied());
    }
    @Test void permanentSetSupersedesAndPermanentAdditionSurvivesExpiry(){
        var s=TimedAttributeState.baseline(20).add(timed("attribute_add",10,2,"a"),null);
        var set=s.add(new CanvasNativeAttributes.Action("attribute_set","max_health",70),null);assertTrue(set.layers().isEmpty());assertEquals(70,tick(set).applied());
        var add=s.add(new CanvasNativeAttributes.Action("attribute_add","max_health",5),null);assertEquals(35,add.applied());assertEquals(25,tick(tick(add)).applied());
    }
    @Test void externalWriteIsNotUndone(){
        var s=TimedAttributeState.baseline(20).add(timed("attribute_set",40,2,"a"),null).reconcile(73);
        assertTrue(s.layers().isEmpty());assertEquals(73,tick(s).applied());
    }
    @Test void sourceRemovalKeepsOtherRulesAndDoesNotAdvanceTime(){
        var a=new RuleEffectSource(UUID.randomUUID(),1);var b=new RuleEffectSource(UUID.randomUUID(),1);
        var s=TimedAttributeState.baseline(20).add(timed("attribute_add",5,10,"x"),a).add(timed("attribute_add",3,10,"x"),b);
        s=s.advance(B,b::equals,false);assertEquals(23,s.applied());assertEquals(10,s.layers().getFirst().remaining());
    }
    @Test void invalidTimingsAndResultsCannotMutateThePreviousState(){
        var s=TimedAttributeState.baseline(20);assertThrows(IllegalArgumentException.class,()->s.add(timed("attribute_add",-100,2,"a"),null));assertEquals(20,s.applied());
        assertThrows(IllegalArgumentException.class,()->timed("attribute_set",30,-1,"a"));assertThrows(IllegalArgumentException.class,()->timed("attribute_set",30,2,""));
        var damage=new CanvasEventProgram.Effect("damage",VariableDomain.PLAYER,null,1,0);
        assertThrows(IllegalArgumentException.class,()->damage.withAttributeDuration(2));
    }
    @Test void effectResolutionKeepsSeparateClocksAndRejectsConflictingSetDurations(){
        var a=new CanvasEventProgram.Effect("attribute_add",VariableDomain.PLAYER,"max_health",2,0,null,"a").withAttributeDuration(2);
        var b=new CanvasEventProgram.Effect("attribute_add",VariableDomain.PLAYER,"max_health",3,0,null,"b").withAttributeDuration(6);
        var actions=CanvasNativeAttributes.resolve(List.of(a,b));assertEquals(List.of(2,6),actions.stream().map(CanvasNativeAttributes.Action::duration).toList());
        var set=new CanvasEventProgram.Effect("attribute_set",VariableDomain.PLAYER,"max_health",40,0,null,"s");
        assertThrows(IllegalArgumentException.class,()->CanvasNativeAttributes.resolve(List.of(set.withAttributeDuration(2),set.withAttributeDuration(3))));
    }
}
