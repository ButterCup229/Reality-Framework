package com.reality.core.realityobject;

import com.reality.core.rule.condition.Condition;
import com.reality.core.rule.context.ConditionEvaluationContext;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable definition of a Reality Object in 3D space.
 */
public record RealityObjectDefinition(
        RealityObjectId id,
        String dimension,
        Vector3d position,
        Vector3d rotation,
        Vector3d scale,
        SpatialBounds localBounds,
        String renderDefinitionRef,
        Optional<Condition> activationCondition,
        StateScope stateScope,
        CollisionDescriptor collisionDescriptor,
        InteractionCapability interactionCapability,
        RangePolicy rangePolicy,
        Map<String, String> properties
) {

    public RealityObjectDefinition {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(dimension, "dimension must not be null");
        Objects.requireNonNull(position, "position must not be null");
        Objects.requireNonNull(rotation, "rotation must not be null");
        Objects.requireNonNull(scale, "scale must not be null");
        Objects.requireNonNull(localBounds, "localBounds must not be null");
        Objects.requireNonNull(renderDefinitionRef, "renderDefinitionRef must not be null");
        Objects.requireNonNull(activationCondition, "activationCondition must not be null");
        Objects.requireNonNull(stateScope, "stateScope must not be null");
        Objects.requireNonNull(collisionDescriptor, "collisionDescriptor must not be null");
        Objects.requireNonNull(interactionCapability, "interactionCapability must not be null");
        Objects.requireNonNull(rangePolicy, "rangePolicy must not be null");
        Objects.requireNonNull(properties, "properties must not be null");

        properties = Collections.unmodifiableMap(new HashMap<>(properties));
    }

    /**
     * Computes the axis-aligned bounding box of this object in world coordinates.
     */
    public SpatialBounds getWorldBounds() {
        return localBounds.offset(position);
    }

    /**
     * Evaluates whether this object is active under the given evaluation context.
     * If no activation condition is present, returns true.
     */
    public boolean isActive(ConditionEvaluationContext context) {
        if (activationCondition.isEmpty()) {
            return true;
        }
        Objects.requireNonNull(context, "context must not be null");
        return activationCondition.get().evaluate(context);
    }

    public static Builder builder(RealityObjectId id, String dimension, Vector3d position) {
        return new Builder(id, dimension, position);
    }

    public static final class Builder {
        private final RealityObjectId id;
        private final String dimension;
        private final Vector3d position;
        private Vector3d rotation = Vector3d.ZERO;
        private Vector3d scale = Vector3d.ONE;
        private SpatialBounds localBounds = SpatialBounds.unitBlock();
        private String renderDefinitionRef = "reality:default";
        private Optional<Condition> activationCondition = Optional.empty();
        private StateScope stateScope = StateScope.PLAYER;
        private CollisionDescriptor collisionDescriptor = CollisionDescriptor.fullBlock();
        private InteractionCapability interactionCapability = InteractionCapability.none();
        private RangePolicy rangePolicy = RangePolicy.DEFAULT;
        private final Map<String, String> properties = new HashMap<>();

        public Builder(RealityObjectId id, String dimension, Vector3d position) {
            this.id = Objects.requireNonNull(id, "id must not be null");
            this.dimension = Objects.requireNonNull(dimension, "dimension must not be null");
            this.position = Objects.requireNonNull(position, "position must not be null");
        }

        public Builder rotation(Vector3d rotation) {
            this.rotation = Objects.requireNonNull(rotation, "rotation must not be null");
            return this;
        }

        public Builder scale(Vector3d scale) {
            this.scale = Objects.requireNonNull(scale, "scale must not be null");
            return this;
        }

        public Builder localBounds(SpatialBounds localBounds) {
            this.localBounds = Objects.requireNonNull(localBounds, "localBounds must not be null");
            return this;
        }

        public Builder renderDefinitionRef(String renderDefinitionRef) {
            this.renderDefinitionRef = Objects.requireNonNull(renderDefinitionRef, "renderDefinitionRef must not be null");
            return this;
        }

        public Builder activationCondition(Condition condition) {
            this.activationCondition = Optional.ofNullable(condition);
            return this;
        }

        public Builder activationCondition(Optional<Condition> condition) {
            this.activationCondition = Objects.requireNonNull(condition, "condition must not be null");
            return this;
        }

        public Builder stateScope(StateScope stateScope) {
            this.stateScope = Objects.requireNonNull(stateScope, "stateScope must not be null");
            return this;
        }

        public Builder collisionDescriptor(CollisionDescriptor collisionDescriptor) {
            this.collisionDescriptor = Objects.requireNonNull(collisionDescriptor, "collisionDescriptor must not be null");
            return this;
        }

        public Builder interactionCapability(InteractionCapability interactionCapability) {
            this.interactionCapability = Objects.requireNonNull(interactionCapability, "interactionCapability must not be null");
            return this;
        }

        public Builder rangePolicy(RangePolicy rangePolicy) {
            this.rangePolicy = Objects.requireNonNull(rangePolicy, "rangePolicy must not be null");
            return this;
        }

        public Builder property(String key, String value) {
            this.properties.put(Objects.requireNonNull(key, "key must not be null"), Objects.requireNonNull(value, "value must not be null"));
            return this;
        }

        public Builder properties(Map<String, String> props) {
            this.properties.putAll(props);
            return this;
        }

        public RealityObjectDefinition build() {
            return new RealityObjectDefinition(
                    id, dimension, position, rotation, scale, localBounds,
                    renderDefinitionRef, activationCondition, stateScope,
                    collisionDescriptor, interactionCapability, rangePolicy,
                    properties
            );
        }
    }
}
