package com.reality.core.rule.action;

import java.util.Objects;

/**
 * Applies a potion / status effect to the observer.
 */
public record PotionEffectAction(
        String effectId,
        int durationTicks,
        int amplifier,
        boolean ambient,
        boolean visible
) implements RuleAction {

    public PotionEffectAction {
        Objects.requireNonNull(effectId, "effectId must not be null");
        if (durationTicks <= 0) {
            throw new IllegalArgumentException("durationTicks must be positive: " + durationTicks);
        }
        if (amplifier < 0) {
            throw new IllegalArgumentException("amplifier must be non-negative: " + amplifier);
        }
    }

    public static PotionEffectAction of(String effectId, int durationTicks, int amplifier) {
        return new PotionEffectAction(effectId, durationTicks, amplifier, false, true);
    }
}
