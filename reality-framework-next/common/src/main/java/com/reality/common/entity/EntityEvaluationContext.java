package com.reality.common.entity;

import com.reality.core.holder.VariableHolder;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import java.util.*;

/** Read holders on demand: player definition defaults exist; missing entity/world variables do not. */
public final class EntityEvaluationContext implements ConditionEvaluationContext {
    private final UUID observerId;
    private final VariableHolder observer, target, world;
    private final long gameTime;
    private final int light;
    private final Map<VariableReference, Optional<Double>> values = new HashMap<>();
    public EntityEvaluationContext(UUID observerId, VariableHolder observer, VariableHolder target,
                                   VariableHolder world, long gameTime, int light) {
        this.observerId = Objects.requireNonNull(observerId);
        this.observer = observer; this.target = target; this.world = world;
        this.gameTime = gameTime; this.light = Math.clamp(light, 0, 15);
    }
    @Override public UUID observerId() { return observerId; }
    @Override public long gameTime() { return gameTime; }
    @Override public int lightLevel() { return light; }
    @Override public Optional<Object> getAttribute(String key) { return Optional.empty(); }
    @Override public Optional<Double> getVariableValue(VariableReference ref) {
        return values.computeIfAbsent(ref, r -> {
            VariableHolder holder = switch (r.targetType()) {
                case OBSERVER, PLAYER_SELF -> observer;
                case TARGET, HOLDER -> target;
                case WORLD, GLOBAL -> world;
                default -> null;
            };
            if (holder == null || !holder.has(r.variableId())) return Optional.empty();
            double value = holder.get(r.variableId());
            return Double.isFinite(value) ? Optional.of(value) : Optional.empty();
        });
    }
}
