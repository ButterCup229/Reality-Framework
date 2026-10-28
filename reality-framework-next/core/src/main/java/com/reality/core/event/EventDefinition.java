package com.reality.core.event;

import java.util.Objects;
import java.util.Optional;

/**
 * Immutable definition of an event configuration.
 */
public record EventDefinition(
        String eventId,
        EventType type,
        TimeSource timeSource,
        long intervalTicks,
        String description
) {

    public EventDefinition {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(type, "type must not be null");
        if (type == EventType.INTERVAL) {
            Objects.requireNonNull(timeSource, "timeSource must not be null for INTERVAL event");
            if (intervalTicks <= 0) {
                throw new IllegalArgumentException("intervalTicks must be greater than 0 for INTERVAL event");
            }
        }
    }

    public static EventDefinition local(String eventId, EventType type) {
        if (type.isGlobal()) {
            throw new IllegalArgumentException("Cannot create local event with global type: " + type);
        }
        return new EventDefinition(eventId, type, null, 0, "");
    }

    public static EventDefinition interval(String eventId, TimeSource timeSource, long intervalTicks, String description) {
        return new EventDefinition(eventId, EventType.INTERVAL, timeSource, intervalTicks, description);
    }

    public static EventDefinition global(String eventId, EventType type, String description) {
        return new EventDefinition(eventId, type, null, 0, description);
    }

    public Optional<TimeSource> getTimeSource() {
        return Optional.ofNullable(timeSource);
    }
}
