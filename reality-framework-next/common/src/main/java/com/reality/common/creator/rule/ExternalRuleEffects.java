package com.reality.common.creator.rule;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasBudgetTarget;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import java.util.*;
import java.util.function.Function;

/** Attach ownership while planning, including delayed/async outputs. No ambient thread state. */
public final class ExternalRuleEffects {
    private static final CanvasEffectEngine ENGINE=new CanvasEffectEngine();
    public static RuleEffectSource source(ExternalRule rule){return new RuleEffectSource(rule.id(),rule.generation());}
    public static CanvasEffectEngine.Holders holders(ExternalRule rule,CanvasEffectEngine.Holders delegate){
        var source=source(rule);
        return new CanvasEffectEngine.Holders(){
            public VariableHolder resolve(StudioDataInput.Subject subject){return delegate.resolve(subject);}
            public VariableHolder nativeTarget(StudioDataInput.Subject subject){return delegate.nativeTarget(subject);}
            public CanvasBudgetTarget budget(StudioDataInput.Subject subject,VariableId id){return delegate.budget(subject,id);}
            public RuleEffectSource statusSource(){return source;}
        };
    }
    public static List<CanvasEffectEngine.Write> plan(ExternalRule rule,List<CanvasEventProgram.Effect> effects,Map<VariableDomain,VariableHolder> holders,Function<VariableId,Optional<VariableDefinition>> definitions){
        return ENGINE.planEffectsForSubjects(effects,holders(rule,CanvasEffectEngine.legacy(holders)),definitions);
    }
    public static boolean active(RuleEffectSource source,Map<UUID,ExternalRule> rules){
        if(source==null)return true;
        var rule=rules.get(source.rule());return rule!=null&&rule.enabled()&&rule.generation()==source.generation();
    }
    private ExternalRuleEffects(){}
}
