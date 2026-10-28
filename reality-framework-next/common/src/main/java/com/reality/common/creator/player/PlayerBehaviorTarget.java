package com.reality.common.creator.player;

import com.reality.common.creator.effect.ReversibleChange;

import com.reality.core.creator.trigger.CanvasEventProgram;
import java.util.List;

/** Transactional timed behavior receiver, implemented only by an actual server player. */
public interface PlayerBehaviorTarget {
    ReversibleChange planPlayerBehaviors(List<CanvasEventProgram.Effect> effects);
}
