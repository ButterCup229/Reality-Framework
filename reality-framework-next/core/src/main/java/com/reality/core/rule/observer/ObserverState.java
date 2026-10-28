package com.reality.core.rule.observer;

import com.reality.core.rule.id.RuleId;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks runtime execution state for an observer (e.g. player),
 * including rule cooldown timestamps and transient stage flags.
 */
public class ObserverState {

    private final UUID observerId;
    private final Map<RuleId, Long> lastTriggeredTicks = new ConcurrentHashMap<>();

    public ObserverState(UUID observerId) {
        this.observerId = Objects.requireNonNull(observerId, "observerId must not be null");
    }

    public UUID observerId() {
        return observerId;
    }

    /**
     * Checks if the specified rule is currently on cooldown for this observer.
     */
    public boolean isOnCooldown(RuleId ruleId, long currentTick, int cooldownTicks) {
        if (cooldownTicks <= 0) {
            return false;
        }
        Long last = lastTriggeredTicks.get(ruleId);
        if (last == null) {
            return false;
        }
        return (currentTick - last) < cooldownTicks;
    }

    /**
     * Records that the rule has just been triggered at the given game tick.
     */
    public void recordTrigger(RuleId ruleId, long currentTick) {
        lastTriggeredTicks.put(ruleId, currentTick);
    }

    /**
     * Clears recorded cooldowns (e.g. on respawn or reset).
     */
    public void reset() {
        lastTriggeredTicks.clear();
    }
}
