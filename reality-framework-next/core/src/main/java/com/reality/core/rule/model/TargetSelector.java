package com.reality.core.rule.model;

import java.util.Objects;

/**
 * Chooses a target layer without tying the rule domain to a game object implementation.
 */
public record TargetSelector(TargetScope scope, TargetKey key) {
    public TargetSelector {
        Objects.requireNonNull(scope, "scope must not be null");
        if (scope == TargetScope.GLOBAL && key != null) {
            throw new IllegalArgumentException("GLOBAL selector must not have a key");
        }
        if (scope != TargetScope.GLOBAL && key == null) {
            throw new IllegalArgumentException(scope + " selector requires a key");
        }
    }

    public static TargetSelector global() {
        return new TargetSelector(TargetScope.GLOBAL, null);
    }

    public static TargetSelector type(TargetKey key) {
        return new TargetSelector(TargetScope.TYPE, key);
    }

    public static TargetSelector groupOrTag(TargetKey key) {
        return new TargetSelector(TargetScope.GROUP_OR_TAG, key);
    }

    public static TargetSelector instance(TargetKey key) {
        return new TargetSelector(TargetScope.INSTANCE, key);
    }

    public boolean matches(TargetDescriptor target) {
        Objects.requireNonNull(target, "target must not be null");
        return switch (scope) {
            case GLOBAL -> true;
            case TYPE -> key.equals(target.typeKey());
            case GROUP_OR_TAG -> target.groupOrTagKeys().contains(key);
            case INSTANCE -> key.equals(target.instanceKey());
        };
    }
}
