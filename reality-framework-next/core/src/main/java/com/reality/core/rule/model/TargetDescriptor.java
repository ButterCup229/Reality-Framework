package com.reality.core.rule.model;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Platform-neutral facts about one target. Adapters supply this data without exposing
 * Minecraft classes to the rules domain.
 */
public record TargetDescriptor(
        TargetKey instanceKey,
        TargetKey typeKey,
        Set<TargetKey> groupOrTagKeys
) {
    public TargetDescriptor {
        Objects.requireNonNull(instanceKey, "instanceKey must not be null");
        Objects.requireNonNull(typeKey, "typeKey must not be null");
        Objects.requireNonNull(groupOrTagKeys, "groupOrTagKeys must not be null");
        LinkedHashSet<TargetKey> copied = new LinkedHashSet<>();
        for (TargetKey key : groupOrTagKeys) {
            copied.add(Objects.requireNonNull(key, "groupOrTagKeys must not contain null"));
        }
        groupOrTagKeys = Set.copyOf(copied);
    }

    public static TargetDescriptor ofType(TargetKey typeKey) {
        return new TargetDescriptor(typeKey, typeKey, Set.of());
    }

    public static TargetDescriptor ofBlock(TargetKey typeKey) {
        return ofType(typeKey);
    }

    public static TargetDescriptor ofEntity(java.util.UUID entityUuid, TargetKey typeKey) {
        java.util.Objects.requireNonNull(entityUuid, "entityUuid must not be null");
        java.util.Objects.requireNonNull(typeKey, "typeKey must not be null");
        return new TargetDescriptor(TargetKey.of("entity", entityUuid.toString().toLowerCase()), typeKey, Set.of());
    }
}
