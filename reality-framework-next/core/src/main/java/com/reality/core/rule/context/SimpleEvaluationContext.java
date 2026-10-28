package com.reality.core.rule.context;

import com.reality.core.rule.model.VariableReference;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Standard in-memory implementation of {@link ConditionEvaluationContext}, ideal for tests
 * and snapshot-based evaluation.
 */
public record SimpleEvaluationContext(
        UUID observerId,
        Map<VariableReference, Double> variables,
        long gameTime,
        int lightLevel,
        Map<String, Object> attributes
) implements ConditionEvaluationContext {

    public SimpleEvaluationContext {
        Objects.requireNonNull(observerId, "observerId must not be null");
        Objects.requireNonNull(variables, "variables must not be null");
        Objects.requireNonNull(attributes, "attributes must not be null");
        variables.forEach((reference, value) -> {
            Objects.requireNonNull(reference, "variable reference must not be null");
            if (value == null || !Double.isFinite(value)) {
                throw new IllegalArgumentException("variable values must be finite");
            }
        });
        if (lightLevel < 0 || lightLevel > 15) {
            throw new IllegalArgumentException("lightLevel must be between 0 and 15");
        }
        variables = Collections.unmodifiableMap(new HashMap<>(variables));
        attributes = Collections.unmodifiableMap(new HashMap<>(attributes));
    }

    @Override
    public Optional<Double> getVariableValue(VariableReference ref) {
        return Optional.ofNullable(variables.get(ref));
    }

    @Override
    public Optional<Object> getAttribute(String key) {
        return Optional.ofNullable(attributes.get(key));
    }

    public static Builder builder(UUID observerId) {
        return new Builder(observerId);
    }

    public static class Builder {
        private final UUID observerId;
        private final Map<VariableReference, Double> variables = new HashMap<>();
        private long gameTime = 0;
        private int lightLevel = 15;
        private final Map<String, Object> attributes = new HashMap<>();

        public Builder(UUID observerId) {
            this.observerId = Objects.requireNonNull(observerId, "observerId must not be null");
        }

        public Builder withVariable(VariableReference ref, double value) {
            Objects.requireNonNull(ref, "ref must not be null");
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("value must be finite");
            }
            this.variables.put(ref, value);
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
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException("attribute key must not be blank");
            }
            Objects.requireNonNull(value, "value must not be null");
            this.attributes.put(key, value);
            return this;
        }

        public SimpleEvaluationContext build() {
            return new SimpleEvaluationContext(observerId, variables, gameTime, lightLevel, attributes);
        }
    }
}
