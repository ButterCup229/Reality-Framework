package com.reality.core.target;

import com.reality.core.rule.model.TargetKey;

import java.util.Objects;
import java.util.UUID;

/**
 * Pure Java target identity for entities (reserved interface for T07 / future Gate 2.5).
 * Uses persistent UUIDs rather than transient runtime entity IDs.
 */
public record EntityTargetIdentity(UUID entityUuid, TargetKey typeKey) {

    public EntityTargetIdentity {
        Objects.requireNonNull(entityUuid, "entityUuid must not be null");
        Objects.requireNonNull(typeKey, "typeKey must not be null");
    }

    public static EntityTargetIdentity of(UUID entityUuid, TargetKey typeKey) {
        return new EntityTargetIdentity(entityUuid, typeKey);
    }

    /**
     * Stable INSTANCE key based on entity UUID.
     * Example: {@code entity:c0a80101-0000-0000-0000-000000000001}
     */
    public TargetKey toInstanceKey() {
        return TargetKey.of("entity", entityUuid.toString().toLowerCase());
    }

    public static EntityTargetIdentity fromInstanceKey(TargetKey instanceKey, TargetKey typeKey) {
        Objects.requireNonNull(instanceKey, "instanceKey must not be null");
        if (!"entity".equalsIgnoreCase(instanceKey.namespace())) {
            throw new IllegalArgumentException("Entity instance key must have 'entity' namespace: " + instanceKey);
        }
        UUID uuid = UUID.fromString(instanceKey.path());
        return new EntityTargetIdentity(uuid, typeKey);
    }
}