package com.reality.common.creator.player;

import com.reality.common.creator.effect.ReversibleChange;

import com.reality.core.creator.trigger.CanvasEventProgram;
import java.util.List;

/** Transactional timed behavior receiver, implemented only by an actual server player. */
public interface PlayerBehaviorTarget {
    ReversibleChange planPlayerBehaviors(List<CanvasEventProgram.Effect> effects);
    /** Source is captured by the event transaction, so consuming the last item does not lose ownership. */
    default ReversibleChange planPlayerBehaviors(List<CanvasEventProgram.Effect> effects,com.reality.core.holder.RuleEffectSource source){return planPlayerBehaviors(effects);}
}
