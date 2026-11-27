package com.reality.common.creator.effect;

import com.reality.core.creator.effect.CanvasNativeAttributes;
import java.util.List;

/** Real living recipient only; the platform validates every action before applying any. */
public interface NativeAttributeTarget {
    ReversibleChange planNativeAttributes(List<CanvasNativeAttributes.Action> actions);
    default ReversibleChange planNativeAttributes(List<CanvasNativeAttributes.Action> actions,com.reality.core.holder.RuleEffectSource source){return planNativeAttributes(actions);}
}
