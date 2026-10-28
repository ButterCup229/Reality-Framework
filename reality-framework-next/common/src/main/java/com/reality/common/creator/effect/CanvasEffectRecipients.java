package com.reality.common.creator.effect;

import com.reality.common.creator.player.PlayerRecipientSource;

import com.reality.common.creator.effect.CanvasEffectEngine.Holders;
import com.reality.core.creator.trigger.CanvasEventProgram.Effect;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.holder.HolderType;
import com.reality.core.holder.VariableHolder;
import com.reality.core.variable.VariableDomain;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Per-plan recipient expansion. Snapshot online players once; never replace the actor globally. */
final class CanvasEffectRecipients {
    private final Holders holders;
    private List<VariableHolder> online;

    CanvasEffectRecipients(Holders holders) { this.holders = holders; }

    List<Holders> resolve(Effect effect) {
        var recipients = effect.recipients();
        if (recipients == null) return List.of(holders);
        List<VariableHolder> candidates;
        if (recipients.mode().equals("event")) {
            var selected = effect.nativeAttribute() || effect.nativeStatus() != null
                    ? holders.nativeTarget(effect.subject()) : holders.resolve(effect.subject());
            if (selected == null || selected.type() != HolderType.PLAYER)
                throw new IllegalArgumentException("玩家黑名单需要实际玩家目标");
            candidates = List.of(selected);
        } else {
            if (online == null) {
                var world = holders.resolve(new StudioDataInput.Subject(VariableDomain.WORLD, null));
                if (!(world instanceof PlayerRecipientSource source))
                    throw new IllegalArgumentException("当前运行环境未提供在线玩家选择");
                online = List.copyOf(source.onlineEffectPlayers());
            }
            candidates = online;
        }
        var unique = new LinkedHashMap<String, Holders>();
        for (var candidate : candidates) {
            if (candidate.type() != HolderType.PLAYER) throw new IllegalArgumentException("效果接收者必须是玩家");
            if (recipients.accepts(UUID.fromString(candidate.holderId()), candidate.playerName()))
                unique.putIfAbsent(candidate.holderId(), subject -> subject.equals(effect.subject())
                        ? candidate : holders.resolve(subject));
        }
        return List.copyOf(unique.values());
    }
}
