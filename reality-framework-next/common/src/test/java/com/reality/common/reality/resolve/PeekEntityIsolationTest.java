package com.reality.common.reality.resolve;

import com.reality.core.rule.context.*;
import com.reality.core.rule.condition.*;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PeekEntityIsolationTest {
    @Test void alternateAppearanceKeepsRealContextAndUnrelatedPropertiesSeparate() {
        var ref=VariableReference.player("reality:perception");
        var real=SimpleEvaluationContext.builder(UUID.randomUUID()).withVariable(ref,80).build();
        var preview=new PreviewEvaluationContext(real,Map.of(ref,20d));
        var type=TargetKey.of("minecraft","villager");
        var descriptor=TargetDescriptor.ofEntity(UUID.randomUUID(),type);
        var rule=new RuleDefinition(RuleId.of("reality","peek"),"peek","",TargetSelector.type(type),1,0,1,0,true,
                new ComparisonCondition(ref,ComparisonOperator.LESS_THAN_OR_EQUAL,30),
                Map.of("visual_entity",RulePropertyValue.text("minecraft:sheep"),
                        "attack_damage",RulePropertyValue.number(1000)),List.of());
        var resolver=new EntityVisualResolver();
        assertTrue(resolver.resolve(descriptor,List.of(rule),real).disguisedEntityType().isEmpty());
        assertEquals(TargetKey.of("minecraft","sheep"),resolver.resolve(descriptor,List.of(rule),preview).disguisedEntityType().orElseThrow());
        assertEquals(80d,real.getVariableValue(ref).orElseThrow());
        assertTrue(resolver.resolve(descriptor,List.of(rule),real).disguisedEntityType().isEmpty());
    }
}
