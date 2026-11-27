package com.reality.common.creator.player;

import com.reality.common.creator.effect.ReversibleChange;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.holder.RuleEffectSource;
import java.util.List;

/** Plans an event selection, not a mid-consumption swap of native inventory slots. */
public interface PlayerInventoryTarget {
    ReversibleChange planPlayerInventory(List<CanvasEventProgram.Effect> effects,RuleEffectSource source);
}
