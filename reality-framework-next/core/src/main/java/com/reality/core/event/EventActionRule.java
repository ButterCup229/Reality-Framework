package com.reality.core.event;

import com.reality.core.action.ActionDefinition;
import com.reality.core.rule.condition.Condition;
import com.reality.core.selector.TargetSelectorDefinition;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable rule defining: Event -> Condition -> Target Selector -> Action[].
 * As specified in T18 (Gate 2.5).
 */
public record EventActionRule(
        String ruleId,
        String eventId,
        EventType eventType,
        Condition condition,
        TargetSelectorDefinition targetSelector,
        List<ActionDefinition> actions,
        String scriptSource,
        boolean enabled,
        int priority,
        TimeSource timeSource,
        long intervalTicks
) {

    public EventActionRule {
        Objects.requireNonNull(ruleId, "ruleId must not be null");
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(targetSelector, "targetSelector must not be null");
        actions = actions != null ? Collections.unmodifiableList(List.copyOf(actions)) : List.of();
        if (eventType == EventType.INTERVAL) {
            Objects.requireNonNull(timeSource, "timeSource must not be null for INTERVAL rules");
            if (intervalTicks <= 0) {
                throw new IllegalArgumentException("intervalTicks must be greater than 0 for INTERVAL rules");
            }
            if ("*".equals(eventId)) {
                throw new IllegalArgumentException("INTERVAL rules must use a concrete eventId, not '*'");
            }
        } else if (timeSource != null || intervalTicks != 0L) {
            throw new IllegalArgumentException("Only INTERVAL rules may define a time source or interval ticks");
        }
    }

    public EventActionRule(
            String ruleId,
            String eventId,
            EventType eventType,
            Condition condition,
            TargetSelectorDefinition targetSelector,
            List<ActionDefinition> actions,
            boolean enabled,
            int priority
    ) {
        this(ruleId, eventId, eventType, condition, targetSelector, actions, null, enabled, priority, null, 0L);
    }

    public EventActionRule(
            String ruleId,
            String eventId,
            EventType eventType,
            Condition condition,
            TargetSelectorDefinition targetSelector,
            List<ActionDefinition> actions,
            String scriptSource,
            boolean enabled,
            int priority
    ) {
        this(ruleId, eventId, eventType, condition, targetSelector, actions, scriptSource, enabled, priority, null, 0L);
    }

    public static Builder builder(String ruleId, String eventId, EventType eventType) {
        return new Builder(ruleId, eventId, eventType);
    }

    public boolean matchesEvent(EventType type, String id) {
        return this.enabled && this.eventType == type && (this.eventId.equals("*") || this.eventId.equals(id));
    }

    public java.util.Optional<String> getScriptSource() {
        return java.util.Optional.ofNullable(scriptSource);
    }

    public boolean hasScript() {
        return scriptSource != null && !scriptSource.isBlank();
    }

    public static class Builder {
        private final String ruleId;
        private final String eventId;
        private final EventType eventType;
        private Condition condition;
        private TargetSelectorDefinition targetSelector = TargetSelectorDefinition.currentPlayer();
        private List<ActionDefinition> actions = List.of();
        private String scriptSource;
        private boolean enabled = true;
        private int priority = 0;
        private TimeSource timeSource;
        private long intervalTicks;

        public Builder(String ruleId, String eventId, EventType eventType) {
            this.ruleId = ruleId;
            this.eventId = eventId;
            this.eventType = eventType;
        }

        public Builder withCondition(Condition condition) {
            this.condition = condition;
            return this;
        }

        public Builder withTargetSelector(TargetSelectorDefinition targetSelector) {
            this.targetSelector = targetSelector;
            return this;
        }

        public Builder withActions(List<ActionDefinition> actions) {
            this.actions = actions;
            return this;
        }

        public Builder withScriptSource(String scriptSource) {
            this.scriptSource = scriptSource;
            return this;
        }

        public Builder withEnabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        public Builder withPriority(int priority) {
            this.priority = priority;
            return this;
        }

        /**
         * Configures a persisted schedule for an {@link EventType#INTERVAL} rule.
         * A schedule deliberately belongs to the rule itself so a reload cannot
         * infer product behaviour from a display name or a rule identifier.
         */
        public Builder withInterval(TimeSource timeSource, long intervalTicks) {
            this.timeSource = timeSource;
            this.intervalTicks = intervalTicks;
            return this;
        }

        public EventActionRule build() {
            return new EventActionRule(
                    ruleId, eventId, eventType, condition, targetSelector, actions,
                    scriptSource, enabled, priority, timeSource, intervalTicks
            );
        }
    }
}
