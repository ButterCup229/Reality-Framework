package com.reality.common.creator.player;

import com.reality.common.creator.effect.ReversibleChange;

import com.reality.core.creator.trigger.CanvasEventProgram;
import java.util.List;

/** Platform capability whose changes participate in the ordinary effect transaction. */
public interface PlayerDisplayTarget {
    ReversibleChange planPlayerDisplays(List<CanvasEventProgram.Effect> effects);
    default ReversibleChange planPlayerDisplays(List<CanvasEventProgram.Effect> effects,com.reality.core.holder.RuleEffectSource source){return planPlayerDisplays(effects);}
}
