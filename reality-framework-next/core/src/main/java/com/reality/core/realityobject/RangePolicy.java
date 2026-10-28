package com.reality.core.realityobject;

/**
 * Defines the operational distance thresholds for various object systems.
 */
public record RangePolicy(
        double syncRange,
        double renderRange,
        double collisionRange,
        double interactionRange,
        double simulationRange
) {

    public static final RangePolicy DEFAULT = new RangePolicy(64.0, 48.0, 16.0, 6.0, 32.0);

    public RangePolicy {
        if (!Double.isFinite(syncRange) || syncRange < 0.0) {
            throw new IllegalArgumentException("syncRange must be non-negative finite number: " + syncRange);
        }
        if (!Double.isFinite(renderRange) || renderRange < 0.0) {
            throw new IllegalArgumentException("renderRange must be non-negative finite number: " + renderRange);
        }
        if (!Double.isFinite(collisionRange) || collisionRange < 0.0) {
            throw new IllegalArgumentException("collisionRange must be non-negative finite number: " + collisionRange);
        }
        if (!Double.isFinite(interactionRange) || interactionRange < 0.0) {
            throw new IllegalArgumentException("interactionRange must be non-negative finite number: " + interactionRange);
        }
        if (!Double.isFinite(simulationRange) || simulationRange < 0.0) {
            throw new IllegalArgumentException("simulationRange must be non-negative finite number: " + simulationRange);
        }
    }

    public static RangePolicy of(double syncRange, double renderRange, double collisionRange, double interactionRange, double simulationRange) {
        return new RangePolicy(syncRange, renderRange, collisionRange, interactionRange, simulationRange);
    }
}
