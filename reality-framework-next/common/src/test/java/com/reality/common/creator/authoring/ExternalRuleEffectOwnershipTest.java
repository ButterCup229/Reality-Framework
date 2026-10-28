package com.reality.common.creator.authoring;

import com.reality.common.creator.content.TemporaryStatusTest;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.rule.ExternalRuleEffects;

import com.reality.core.holder.*;
import com.reality.core.variable.*;
import com.reality.common.storage.TemporaryModifierJson;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalRuleEffectOwnershipTest {
    @Test void onlyTheCurrentEnabledGenerationOwnsPersistentStatuses(){
        var rule=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule().enabled(true).generation(7);
        var origin=ExternalRuleEffects.source(rule);var active=Map.of(rule.id(),rule);
        assertTrue(ExternalRuleEffects.active(null,Map.of()));
        assertTrue(ExternalRuleEffects.active(origin,active));
        assertFalse(ExternalRuleEffects.active(origin,Map.of(rule.id(),rule.enabled(false))));
        assertFalse(ExternalRuleEffects.active(origin,Map.of(rule.id(),rule.generation(8))));
        assertFalse(ExternalRuleEffects.active(origin,Map.of()));
        var saved=new JsonObject();var entries=List.of(new TemporaryModifier("qa:one","qa:value",3,100,origin),new TemporaryModifier("qa:other","qa:value",4,120));
        TemporaryModifierJson.write(saved,entries);assertEquals(TemporaryModifier.validate(entries),TemporaryModifierJson.read(saved));
    }
    @Test void planningCapturesOwnershipWithoutChangingBaseValueOrTheNextPlan(){
        var rule=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule().enabled(true).generation(3);
        var holder=SimpleVariableHolder.player("one");holder.set(TemporaryStatusTest.X,50);
        var effect=TemporaryStatusTest.buff("qa:source",TemporaryStatusTest.X.toString(),10,100,true,0);
        var engine=new CanvasEffectEngine();engine.apply(ExternalRuleEffects.plan(rule,List.of(effect),Map.of(VariableDomain.PLAYER,holder),id->Optional.of(TemporaryStatusTest.definition(id,VariableDomain.PLAYER))));
        assertEquals(ExternalRuleEffects.source(rule),holder.modifiers().getFirst().source());assertEquals(50,holder.getRaw(TemporaryStatusTest.X).orElseThrow());
        holder.modifiers(holder.modifiers().stream().filter(m->ExternalRuleEffects.active(m.source(),Map.of())).toList());assertEquals(50,holder.get(TemporaryStatusTest.X));
        engine.apply(engine.planEffects(List.of(effect),Map.of(VariableDomain.PLAYER,holder),id->Optional.of(TemporaryStatusTest.definition(id,VariableDomain.PLAYER))));assertNull(holder.modifiers().getFirst().source());
    }
}
