package com.reality.neoforge.creator.content;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasBudgetTarget;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import java.util.UUID;

/** Explicit origin captured at planning time, including asynchronous and sustained effects. */
public final class ContentApplicationEffects {
    public static CanvasEffectEngine.Holders holders(UUID template,CanvasEffectEngine.Holders delegate){
        var source=CreatorWorkbenchService.contentSource(template);if(source==null)return delegate;
        return new CanvasEffectEngine.Holders(){
            public VariableHolder resolve(StudioDataInput.Subject subject){return delegate.resolve(subject);}
            public VariableHolder nativeTarget(StudioDataInput.Subject subject){return delegate.nativeTarget(subject);}
            public CanvasBudgetTarget budget(StudioDataInput.Subject subject,VariableId id){return delegate.budget(subject,id);}
            public RuleEffectSource statusSource(){return source;}
        };
    }
    private ContentApplicationEffects(){}
}
