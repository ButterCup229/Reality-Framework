package com.reality.common.creator.media;

import com.reality.common.creator.effect.ReversibleChange;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.holder.RuleEffectSource;
import java.util.List;
public interface PlayerMediaTarget {
    ReversibleChange planMedia(List<CanvasEventProgram.Effect> effects, RuleEffectSource source);
}
