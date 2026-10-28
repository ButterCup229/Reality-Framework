package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalBlockEventTest;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.effect.NativeAttributeTarget;
import com.reality.common.creator.effect.ReversibleChange;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.effect.CanvasNativeAttributes;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.holder.*;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class NativeAttributeEffectsTest {
    static final class Target extends SimpleVariableHolder implements NativeAttributeTarget {
        List<CanvasNativeAttributes.Action> planned;int applied;boolean reject;
        Target(String id){super(HolderType.PLAYER,id);}
        public ReversibleChange planNativeAttributes(List<CanvasNativeAttributes.Action> actions){if(reject)throw new IllegalArgumentException("unsupported");planned=actions;return new ReversibleChange(){public void apply(){applied++;}public void restore(){applied--;}};}
    }
    static CanvasEventProgram.Effect e(String id,String op,StudioDataInput.Role role,double value){return new CanvasEventProgram.Effect(op,VariableDomain.PLAYER,null,value,0,null,id,role);}
    @Test void trueRecipientsDeduplicateSameCardAndPlanAllBeforeApply(){
        var a=new Target("a");var b=new Target("b");var engine=new CanvasEffectEngine();
        CanvasEffectEngine.Holders holders=s->s.role()==StudioDataInput.Role.TARGET?b:a;
        var damage=e("one","damage",null,2);
        var writes=engine.planEffectsForSubjects(List.of(damage,damage,e("two","damage",null,3),e("three","food_add",StudioDataInput.Role.TARGET,1)),holders,id->Optional.empty());
        assertEquals(0,a.applied);assertEquals(0,b.applied);assertEquals(5,a.planned.getFirst().value());
        engine.apply(writes);assertEquals(1,a.applied);assertEquals(1,b.applied);
        b.reject=true;
        assertThrows(IllegalArgumentException.class,()->engine.planEffectsForSubjects(List.of(damage,e("three","heal",StudioDataInput.Role.TARGET,1)),holders,id->Optional.empty()));
        assertEquals(1,a.applied);assertEquals(1,b.applied);
    }
    @Test void missingTargetNeverFallsBackToActor(){
        var a=new Target("a");
        assertThrows(IllegalArgumentException.class,()->new CanvasEffectEngine().planEffectsForSubjects(List.of(e("one","heal",StudioDataInput.Role.TARGET,2)),s->s.role()==StudioDataInput.Role.TARGET?null:a,id->Optional.empty()));
        assertEquals(0,a.applied);
    }
    @Test void actualPlacedBlockCompilerAcceptsAllThreeBuffKindsAndRoundTrips(){
        for(String kind:List.of("native_value","attribute","status")){
            var doc=ExternalBlockEventTest.document();var t=ExternalBlockEventTest.node(doc,"change");t.addProperty("event","interact");t.remove("watches");t.add("players",com.google.gson.JsonParser.parseString("{\"mode\":\"user\"}"));
            var n=ExternalBlockEventTest.node(doc,"effect");n.addProperty("effect",kind);n.addProperty("target","actor");n.addProperty("value",2);n.addProperty("nativeOperation","damage");n.addProperty("attribute","attack_damage");n.addProperty("attributeMode","set");n.addProperty("text","minecraft:strength");
            var block=ExternalBlockEventTest.block(doc);var e=block.events().getFirst().program().nodes().getLast().effect();
            assertEquals(kind.equals("attribute")?"attribute_set":kind.equals("native_value")?"damage":"status",e.operation());
            assertEquals(block,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(block),BlockBlueprint.class));
            n.addProperty("target","world");assertThrows(IllegalArgumentException.class,()->ExternalBlockEventTest.block(doc));
            n.addProperty("target","observer");assertThrows(IllegalArgumentException.class,()->ExternalBlockEventTest.block(doc));
            n.addProperty("target","self");assertThrows(IllegalArgumentException.class,()->ExternalBlockEventTest.block(doc));
            n.addProperty("target","actor");t.addProperty("event","tick");assertThrows(IllegalArgumentException.class,()->ExternalBlockEventTest.block(doc));
        }
    }
    @Test void malformedValueSubcardCannotSmuggleAnAttributeOperation(){
        var doc=ExternalBlockEventTest.document();var n=ExternalBlockEventTest.node(doc,"effect");n.addProperty("effect","native_value");n.addProperty("nativeOperation","attribute_set");n.addProperty("target","actor");
        assertThrows(IllegalArgumentException.class,()->ExternalBlockEventTest.block(doc));
    }
}
