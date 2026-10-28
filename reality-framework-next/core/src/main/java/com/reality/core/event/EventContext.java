package com.reality.core.event;

import com.reality.core.holder.VariableHolder;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import com.reality.core.rule.model.VariableTargetType;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Execution context generated when an event is triggered.
 * <p>
 * Decouples game events from rule evaluation and actions.
 * Implements {@link ConditionEvaluationContext} to allow multi-variable conditions
 * to resolve variables from OBSERVER, EXECUTOR, TARGET, HELD_ITEM, WORLD, etc.
 */
public class EventContext implements ConditionEvaluationContext {

    private final EventType eventType;
    private final String eventId;
    private final String deduplicationKey;
    private final VariableHolder observer;
    private final VariableHolder executor;
    private final VariableHolder target;
    private final VariableHolder heldItem;
    private final VariableHolder source;
    private final VariableHolder world;
    private final long gameTime;
    private final int lightLevel;
    private final Map<String, Object> attributes;

    private EventContext(Builder builder) {
        this.eventType = Objects.requireNonNull(builder.eventType, "eventType must not be null");
        this.eventId = Objects.requireNonNull(builder.eventId, "eventId must not be null");
        this.deduplicationKey = builder.deduplicationKey;
        this.observer = builder.observer;
        this.executor = builder.executor;
        this.target = builder.target;
        this.heldItem = builder.heldItem;
        this.source = builder.source;
        this.world = builder.world;
        this.gameTime = builder.gameTime;
        this.lightLevel = builder.lightLevel;
        this.attributes = Collections.unmodifiableMap(new LinkedHashMap<>(builder.attributes));
    }

    public static Builder builder(EventType eventType, String eventId) {
        return new Builder(eventType, eventId);
    }

    public EventType eventType() {
        return eventType;
    }

    public String eventId() {
        return eventId;
    }

    /**
     * Optional stable key for a game event that must be processed at most once.
     * It is deliberately separate from {@link #eventId()}, which identifies the
     * configured rule/event definition rather than one game occurrence.
     */
    public Optional<String> deduplicationKey() {
        return Optional.ofNullable(deduplicationKey);
    }

    public Optional<VariableHolder> observerHolder() {
        return Optional.ofNullable(observer);
    }

    public Optional<VariableHolder> executorHolder() {
        return Optional.ofNullable(executor);
    }

    public Optional<VariableHolder> targetHolder() {
        return Optional.ofNullable(target);
    }

    public Optional<VariableHolder> heldItemHolder() {
        return Optional.ofNullable(heldItem);
    }

    public Optional<VariableHolder> sourceHolder() {
        return Optional.ofNullable(source);
    }

    public Optional<VariableHolder> worldHolder() {
        return Optional.ofNullable(world);
    }

    @Override
    public UUID observerId() {
        if (observer != null) {
            try {
                return UUID.fromString(observer.holderId());
            } catch (IllegalArgumentException e) {
                return UUID.nameUUIDFromBytes(observer.holderId().getBytes(StandardCharsets.UTF_8));
            }
        }
        if (executor != null) {
            try {
                return UUID.fromString(executor.holderId());
            } catch (IllegalArgumentException e) {
                return UUID.nameUUIDFromBytes(executor.holderId().getBytes(StandardCharsets.UTF_8));
            }
        }
        return UUID.nameUUIDFromBytes(eventId.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Optional<Double> getVariableValue(VariableReference ref) {
        Objects.requireNonNull(ref, "ref must not be null");
        VariableHolder holder = resolveHolderFor(ref.targetType());
        if (holder != null && holder.has(ref.variableId())) {
            return Optional.of(holder.get(ref.variableId()));
        }
        return Optional.empty();
    }

    public VariableHolder resolveHolderFor(VariableTargetType targetType) {
        return switch (targetType) {
            case OBSERVER, PLAYER_SELF -> observer != null ? observer : executor;
            case EXECUTOR -> executor != null ? executor : observer;
            case TARGET -> target;
            case HELD_ITEM -> heldItem;
            case WORLD, GLOBAL -> world;
            case SOURCE -> source;
            case HOLDER -> target != null ? target : (executor != null ? executor : observer);
        };
    }

    @Override
    public long gameTime() {
        return gameTime;
    }

    @Override
    public int lightLevel() {
        return lightLevel;
    }

    @Override
    public Optional<Object> getAttribute(String key) {
        return Optional.ofNullable(attributes.get(key));
    }

    public static class Builder {
        private final EventType eventType;
        private final String eventId;
        private String deduplicationKey;
        private VariableHolder observer;
        private VariableHolder executor;
        private VariableHolder target;
        private VariableHolder heldItem;
        private VariableHolder source;
        private VariableHolder world;
        private long gameTime = 0;
        private int lightLevel = 15;
        private final Map<String, Object> attributes = new LinkedHashMap<>();

        public Builder(EventType eventType, String eventId) {
            this.eventType = eventType;
            this.eventId = eventId;
        }

        public Builder withObserver(VariableHolder observer) {
            this.observer = observer;
            return this;
        }

        public Builder withDeduplicationKey(String deduplicationKey) {
            if (deduplicationKey == null || deduplicationKey.isBlank()) {
                throw new IllegalArgumentException("deduplicationKey must not be blank");
            }
            this.deduplicationKey = deduplicationKey;
            return this;
        }

        public Builder withExecutor(VariableHolder executor) {
            this.executor = executor;
            return this;
        }

        public Builder withTarget(VariableHolder target) {
            this.target = target;
            return this;
        }

        public Builder withHeldItem(VariableHolder heldItem) {
            this.heldItem = heldItem;
            return this;
        }

        public Builder withSource(VariableHolder source) {
            this.source = source;
            return this;
        }

        public Builder withWorld(VariableHolder world) {
            this.world = world;
            return this;
        }

        public Builder withGameTime(long gameTime) {
            this.gameTime = gameTime;
            return this;
        }

        public Builder withLightLevel(int lightLevel) {
            this.lightLevel = lightLevel;
            return this;
        }

        public Builder withAttribute(String key, Object value) {
            this.attributes.put(key, value);
            return this;
        }

        public EventContext build() {
            return new EventContext(this);
        }
    }
}
