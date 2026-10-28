package com.reality.common.creator.effect;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.reality.core.creator.graph.StudioDataInput.Role.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasEffectSubjectsTest {
    static final VariableId X=VariableId.parse("test:x"),W=VariableId.parse("test:w");
    static Optional<VariableDefinition> definition(VariableId id){return Optional.of(new VariableDefinition(id,"X",VariableType.FLOAT,0,0,0,"",id.equals(W)?VariableDomain.WORLD:VariableDomain.PLAYER,false,false));}
    static CanvasEventProgram.Effect effect(StudioDataInput.Role role,String card){return new CanvasEventProgram.Effect("add",VariableDomain.PLAYER,X.toString(),-1,0,null,card,role);}
    static SimpleVariableHolder player(String id){var h=SimpleVariableHolder.player(id);h.set(X,20);return h;}
    @Test void threeTargetsProduceThreeWorldOutputsAndNeverOverwriteActor(){
        var actor=player("actor");var world=new SimpleVariableHolder(HolderType.WORLD,"w");world.set(W,20);var engine=new CanvasEffectEngine();
        var effects=List.of(effect(TARGET,"target-card"),new CanvasEventProgram.Effect("add",VariableDomain.WORLD,W.toString(),-1,0,null,"world-card"));
        for(int n=0;n<3;n++){var target=player("target-"+n);engine.apply(engine.planEffectsForSubjects(effects,s->s.domain()==VariableDomain.WORLD?world:s.role()==TARGET?target:actor,CanvasEffectSubjectsTest::definition));assertEquals(19,target.get(X));}
        assertEquals(17,world.get(W));assertEquals(20,actor.get(X));
    }
    @Test void rolesPointingAtSamePhysicalHolderAddOncePerDistinctCard(){
        var actor=player("same");var engine=new CanvasEffectEngine();var effects=List.of(effect(ACTOR,"a"),effect(TARGET,"b"),effect(TARGET,"b"));
        var writes=engine.planEffectsForSubjects(effects,s->actor,CanvasEffectSubjectsTest::definition);assertEquals(1,writes.size());engine.apply(writes);assertEquals(18,actor.get(X));
    }
    @Test void missingTargetOrUnboundTargetCannotPartiallyWriteActorAndWorld(){
        var actor=player("a");var empty=SimpleVariableHolder.player("empty");var world=new SimpleVariableHolder(HolderType.WORLD,"w");world.set(W,20);var engine=new CanvasEffectEngine();
        var effects=List.of(effect(ACTOR,"a"),new CanvasEventProgram.Effect("add",VariableDomain.WORLD,W.toString(),-1,0),effect(TARGET,"b"));
        assertThrows(IllegalArgumentException.class,()->engine.planEffects(effects,Map.of(VariableDomain.PLAYER,actor,VariableDomain.WORLD,world),CanvasEffectSubjectsTest::definition));
        assertThrows(IllegalArgumentException.class,()->engine.planEffectsForSubjects(effects,s->s.domain()==VariableDomain.WORLD?world:s.role()==TARGET?empty:actor,CanvasEffectSubjectsTest::definition));assertEquals(20,actor.get(X));assertEquals(20,world.get(W));
    }
    @Test void aliasesDoNotBypassConflictDetectionOrDomainValidation(){
        var actor=player("a");var engine=new CanvasEffectEngine();var first=new CanvasEventProgram.Effect("set",VariableDomain.PLAYER,X.toString(),1,0,null,"a",ACTOR);var other=new CanvasEventProgram.Effect("set",VariableDomain.PLAYER,X.toString(),2,0,null,"b",TARGET);
        assertThrows(IllegalArgumentException.class,()->engine.planEffectsForSubjects(List.of(first,other),s->actor,CanvasEffectSubjectsTest::definition));
        var bad=new SimpleVariableHolder(HolderType.ENTITY,"e");assertThrows(IllegalArgumentException.class,()->engine.planEffectsForSubjects(List.of(effect(TARGET,"x")),s->bad,CanvasEffectSubjectsTest::definition));
        assertThrows(IllegalArgumentException.class,()->engine.planEffectsForSubjects(List.of(effect(ACTOR,"same"),effect(TARGET,"same")),s->actor,CanvasEffectSubjectsTest::definition));
    }
    @Test void legacyJsonOmitsRoleAndPreservesWaitSignatures(){
        String old="{\"kind\":\"VARIABLE\",\"source\":\"PLAYER\",\"key\":\"test:x\",\"constant\":0.0,\"inputs\":[]}";
        var input=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(old,StudioDataInput.class);assertNull(input.role());assertEquals(com.google.gson.JsonParser.parseString(old),com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(input));
        assertEquals("StudioDataInput[kind=VARIABLE, source=PLAYER, key=test:x, constant=0.0, inputs=[]]",input.toString());
        var effect=effect(TARGET,"x");assertEquals(effect,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(effect),CanvasEventProgram.Effect.class));
        var legacy=new CanvasEventProgram.Effect("add",VariableDomain.PLAYER,X.toString(),1,0);assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(legacy).getAsJsonObject().has("role"));
        assertEquals("Effect[operation=add, target=PLAYER, variable=test:x, value=1.0, priority=0, grantSource=null, sourceId=null]",legacy.toString());
    }
}
