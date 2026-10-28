package com.reality.core.rule.action;

import java.util.Objects;

/**
 * Triggers an audio playback event for the observer.
 */
public record SoundEffectAction(
        String soundId,
        float volume,
        float pitch
) implements RuleAction {

    public SoundEffectAction {
        Objects.requireNonNull(soundId, "soundId must not be null");
        if (volume < 0.0f) {
            throw new IllegalArgumentException("volume must be non-negative: " + volume);
        }
    }

    public static SoundEffectAction of(String soundId) {
        return new SoundEffectAction(soundId, 1.0f, 1.0f);
    }
}
