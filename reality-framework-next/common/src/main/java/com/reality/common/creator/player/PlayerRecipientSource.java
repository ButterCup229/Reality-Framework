package com.reality.common.creator.player;

import com.reality.core.holder.VariableHolder;
import java.util.List;

/** Supplied by the authoritative world holder, not by input packets or client selectors. */
public interface PlayerRecipientSource {
    List<VariableHolder> onlineEffectPlayers();
}
