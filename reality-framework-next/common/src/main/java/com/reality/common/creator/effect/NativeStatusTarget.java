package com.reality.common.creator.effect;

import com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus;
import java.util.List;

/** Optional platform capability; core/common never import game classes. */
public interface NativeStatusTarget {
    /** Validate and snapshot without mutating. All entries have one ID and one enabled flag. */
    Change planNativeStatus(List<NativeStatus> statuses);
    default Change planNativeStatus(List<NativeStatus> statuses,com.reality.core.holder.VariableHolder actor){return planNativeStatus(statuses);}
    default Change planNativeStatus(List<NativeStatus> statuses,com.reality.core.holder.VariableHolder actor,com.reality.core.holder.RuleEffectSource source){return planNativeStatus(statuses,actor);}
    interface Change extends ReversibleChange {}
}
