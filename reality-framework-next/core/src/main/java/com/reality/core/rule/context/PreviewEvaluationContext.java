package com.reality.core.rule.context;

import com.reality.core.rule.model.VariableReference;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Read-only, per-view overrides. Never writes to a holder or invokes event/action evaluation. */
public record PreviewEvaluationContext(ConditionEvaluationContext base,
                                       Map<VariableReference, Double> overrides)
        implements ConditionEvaluationContext {
    public PreviewEvaluationContext {
        Objects.requireNonNull(base);
        overrides = Map.copyOf(overrides);
        if (overrides.values().stream().anyMatch(v -> !Double.isFinite(v)))
            throw new IllegalArgumentException("Preview values must be finite");
    }
    @Override public UUID observerId() { return base.observerId(); }
    @Override public Optional<Double> getVariableValue(VariableReference ref) {
        return overrides.containsKey(ref) ? Optional.of(overrides.get(ref)) : base.getVariableValue(ref);
    }
    @Override public long gameTime() { return base.gameTime(); }
    @Override public int lightLevel() { return base.lightLevel(); }
    @Override public Optional<Object> getAttribute(String key) { return base.getAttribute(key); }
}
