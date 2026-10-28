package com.reality.common.realityobject;

import com.reality.common.spatial.SpatialIndex;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.Vector3d;
import com.reality.core.rule.context.ConditionEvaluationContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages spatial range tracking and activation state resolution for a single player.
 * Computes enter, update, and leave deltas so clients only receive objects within sync range.
 */
public class PlayerObjectTracker {

    public static final double DEFAULT_MAX_TRACKING_RADIUS = 128.0;

    private final UUID playerId;
    private final SpatialIndex spatialIndex;
    private final double maxTrackingRadius;

    private final Map<RealityObjectId, TrackedObjectState> trackedObjects = new ConcurrentHashMap<>();
    private String currentDimension = "";

    public record TrackedObjectState(RealityObjectDefinition definition, boolean active) {}

    public record TrackedObjectDelta(RealityObjectDefinition definition, boolean active) {}

    public record TrackerDelta(
            List<TrackedObjectDelta> entered,
            List<TrackedObjectDelta> updated,
            List<RealityObjectId> left
    ) {
        public static final TrackerDelta EMPTY = new TrackerDelta(List.of(), List.of(), List.of());

        public boolean hasChanges() {
            return !entered.isEmpty() || !updated.isEmpty() || !left.isEmpty();
        }
    }

    public PlayerObjectTracker(UUID playerId, SpatialIndex spatialIndex) {
        this(playerId, spatialIndex, DEFAULT_MAX_TRACKING_RADIUS);
    }

    public PlayerObjectTracker(UUID playerId, SpatialIndex spatialIndex, double maxTrackingRadius) {
        this.playerId = Objects.requireNonNull(playerId, "playerId must not be null");
        this.spatialIndex = Objects.requireNonNull(spatialIndex, "spatialIndex must not be null");
        if (!Double.isFinite(maxTrackingRadius) || maxTrackingRadius <= 0.0) {
            throw new IllegalArgumentException("maxTrackingRadius must be positive finite number: " + maxTrackingRadius);
        }
        this.maxTrackingRadius = maxTrackingRadius;
    }

    public UUID playerId() {
        return playerId;
    }

    public Map<RealityObjectId, TrackedObjectState> getTrackedObjects() {
        return Collections.unmodifiableMap(trackedObjects);
    }

    public boolean isTracked(RealityObjectId id) {
        return trackedObjects.containsKey(id);
    }

    /**
     * Updates the tracker given the player's current position and evaluation context.
     * Computes entered, updated, and left objects.
     */
    public synchronized TrackerDelta update(String dimension, Vector3d playerPos, ConditionEvaluationContext context) {
        Objects.requireNonNull(dimension, "dimension must not be null");
        Objects.requireNonNull(playerPos, "playerPos must not be null");
        Objects.requireNonNull(context, "context must not be null");

        List<TrackedObjectDelta> entered = new ArrayList<>();
        List<TrackedObjectDelta> updated = new ArrayList<>();
        List<RealityObjectId> left = new ArrayList<>();

        // If dimension changed, all currently tracked objects leave immediately
        if (!this.currentDimension.equals(dimension)) {
            left.addAll(trackedObjects.keySet());
            trackedObjects.clear();
            this.currentDimension = dimension;
        }

        // Query candidates in radius
        List<RealityObjectDefinition> candidates = spatialIndex.queryRange(dimension, playerPos, maxTrackingRadius);
        Set<RealityObjectId> inRangeIds = new HashSet<>();

        for (RealityObjectDefinition obj : candidates) {
            double syncRange = obj.rangePolicy().syncRange();
            double dist = playerPos.distanceTo(obj.position());

            if (dist <= syncRange) {
                inRangeIds.add(obj.id());
                boolean active = obj.isActive(context);
                TrackedObjectState prev = trackedObjects.get(obj.id());

                if (prev == null) {
                    // Newly entered sync range
                    entered.add(new TrackedObjectDelta(obj, active));
                    trackedObjects.put(obj.id(), new TrackedObjectState(obj, active));
                } else if (prev.active() != active || !prev.definition().equals(obj)) {
                    // Active state or definition modified
                    updated.add(new TrackedObjectDelta(obj, active));
                    trackedObjects.put(obj.id(), new TrackedObjectState(obj, active));
                }
            }
        }

        // Detect objects that were previously tracked but are now out of range or removed
        for (RealityObjectId trackedId : trackedObjects.keySet()) {
            if (!inRangeIds.contains(trackedId)) {
                left.add(trackedId);
            }
        }

        for (RealityObjectId leftId : left) {
            trackedObjects.remove(leftId);
        }

        return new TrackerDelta(entered, updated, left);
    }

    /**
     * Clears all tracked objects, generating leave deltas for everything currently tracked.
     */
    public synchronized TrackerDelta clear() {
        if (trackedObjects.isEmpty()) {
            return TrackerDelta.EMPTY;
        }
        List<RealityObjectId> left = new ArrayList<>(trackedObjects.keySet());
        trackedObjects.clear();
        return new TrackerDelta(List.of(), List.of(), left);
    }
}
