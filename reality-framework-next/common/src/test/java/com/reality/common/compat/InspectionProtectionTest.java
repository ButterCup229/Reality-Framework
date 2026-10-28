package com.reality.common.compat;

import com.reality.core.rule.model.*;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.condition.OrCondition;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InspectionProtectionTest {
    private RuleDefinition rule(boolean enabled,TargetSelector selector,Map<String,RulePropertyValue> properties){
        return new RuleDefinition(RuleId.of("compatqa", UUID.randomUUID().toString()),"test","",selector,0,0,1,0,enabled,new OrCondition(List.of()),properties,List.of());
    }
    @Test void doesNotHideUnrelatedBlocksOrActionOnlyRules(){
        var stone=TargetKey.of("minecraft","stone");var dirt=TargetKey.of("minecraft","dirt");
        var visual=rule(true,TargetSelector.type(stone),Map.of("visual_block",new RulePropertyValue.Text("minecraft:glass")));
        var rules=new RuleSet(1,0,"",List.of(visual));
        assertTrue(InspectionProtection.protectedByRules(rules,TargetDescriptor.ofBlock(stone)));
        assertFalse(InspectionProtection.protectedByRules(rules,TargetDescriptor.ofBlock(dirt)));
        assertFalse(InspectionProtection.protectedByRules(new RuleSet(2,0,"",List.of(visual.withEnabled(false))),TargetDescriptor.ofBlock(stone)));
        assertFalse(InspectionProtection.protectedByRules(new RuleSet(3,0,"",List.of(rule(true,TargetSelector.global(),Map.of()))),TargetDescriptor.ofBlock(stone)));
    }
    @Test void matchesInstancesAndTagsWithoutReadingConditionInputs(){
        var type=TargetKey.of("other_mod","machine");var instance=TargetKey.of("instance","one");var tag=TargetKey.of("other_mod","storage");
        var target=new TargetDescriptor(instance,type,Set.of(tag));
        for(var selector:List.of(TargetSelector.instance(instance),TargetSelector.groupOrTag(tag),TargetSelector.global()))
            assertTrue(InspectionProtection.protectedByRules(new RuleSet(1,0,"",List.of(rule(true,selector,Map.of("visible",new RulePropertyValue.Flag(false))))),target));
    }
}
