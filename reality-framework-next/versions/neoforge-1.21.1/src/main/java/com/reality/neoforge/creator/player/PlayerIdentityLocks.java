package com.reality.neoforge.creator.player;

import com.reality.core.creator.rule.ExternalRule;
import net.minecraft.server.level.ServerPlayer;

/** Root identity gate shared by actual events, automatic clocks and delayed work. */
public final class PlayerIdentityLocks {
    public static boolean matches(ExternalRule rule, ServerPlayer player) {
        return rule.matchesPlayer(player==null?null:player.getUUID(),player==null?null:player.getGameProfile().getName());
    }
    private PlayerIdentityLocks() {}
}
