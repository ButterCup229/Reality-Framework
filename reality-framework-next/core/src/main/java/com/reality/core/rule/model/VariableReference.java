package com.reality.core.rule.model;

import com.reality.core.id.VariableId;

import java.util.Objects;

/**
 * Immutable reference to a variable, combining its target scope and variable id.
 * <p>
 * This foundation abstraction allows conditions and actions to reference variables
 * without coupling directly to player instances, paving the way for T18 (Gate 2.5).
 */
public record VariableReference(VariableTargetType targetType, VariableId variableId) {

    public VariableReference {
        Objects.requireNonNull(targetType, "targetType must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");
    }

    public static VariableReference player(VariableId variableId) {
        return new VariableReference(VariableTargetType.PLAYER_SELF, variableId);
    }

    public static VariableReference player(String rawVariableId) {
        return new VariableReference(VariableTargetType.PLAYER_SELF, VariableId.parse(rawVariableId));
    }

    public static VariableReference observer(VariableId variableId) {
        return new VariableReference(VariableTargetType.OBSERVER, variableId);
    }

    public static VariableReference executor(VariableId variableId) {
        return new VariableReference(VariableTargetType.EXECUTOR, variableId);
    }

    public static VariableReference target(VariableId variableId) {
        return new VariableReference(VariableTargetType.TARGET, variableId);
    }

    public static VariableReference heldItem(VariableId variableId) {
        return new VariableReference(VariableTargetType.HELD_ITEM, variableId);
    }

    public static VariableReference world(VariableId variableId) {
        return new VariableReference(VariableTargetType.WORLD, variableId);
    }

    public static VariableReference global(VariableId variableId) {
        return new VariableReference(VariableTargetType.GLOBAL, variableId);
    }

    public static VariableReference of(VariableTargetType targetType, VariableId variableId) {
        return new VariableReference(targetType, variableId);
    }

    public static VariableReference parse(String raw) {
        Objects.requireNonNull(raw, "raw must not be null");
        int atIdx = raw.indexOf('@');
        if (atIdx >= 0) {
            String targetStr = raw.substring(0, atIdx).trim().toUpperCase();
            String idStr = raw.substring(atIdx + 1).trim();
            VariableTargetType type = parseTargetType(targetStr);
            return new VariableReference(type, VariableId.parse(idStr));
        }
        int dotIdx = raw.indexOf('.');
        if (dotIdx >= 0 && (raw.indexOf(':') < 0 || dotIdx < raw.indexOf(':'))) {
            String targetStr = raw.substring(0, dotIdx).trim().toUpperCase();
            String idStr = raw.substring(dotIdx + 1).trim();
            VariableTargetType type = null;
            try { type = parseTargetType(targetStr); } catch (IllegalArgumentException notSubject) { /* Namespaces can contain dots. */ }
            if (type != null) return new VariableReference(type, VariableId.parse(idStr));
        }
        int firstColon = raw.indexOf(':');
        int lastColon = raw.lastIndexOf(':');
        if (firstColon >= 0 && firstColon != lastColon) {
            String targetCandidate = raw.substring(0, firstColon).trim();
            try {
                VariableTargetType type = parseTargetType(targetCandidate);
                String idStr = raw.substring(firstColon + 1).trim();
                return new VariableReference(type, VariableId.parse(idStr));
            } catch (IllegalArgumentException ignored) {
                // Not a target type prefix, proceed to default
            }
        }
        return new VariableReference(VariableTargetType.PLAYER_SELF, VariableId.parse(raw.trim()));
    }

    private static VariableTargetType parseTargetType(String str) {
        return switch (str.toUpperCase()) {
            case "PLAYER", "PLAYER_SELF" -> VariableTargetType.PLAYER_SELF;
            case "OBSERVER" -> VariableTargetType.OBSERVER;
            case "EXECUTOR" -> VariableTargetType.EXECUTOR;
            case "TARGET" -> VariableTargetType.TARGET;
            case "HOLDER" -> VariableTargetType.HOLDER;
            case "HELDITEM", "HELD_ITEM" -> VariableTargetType.HELD_ITEM;
            case "WORLD" -> VariableTargetType.WORLD;
            case "SOURCE" -> VariableTargetType.SOURCE;
            case "GLOBAL" -> VariableTargetType.GLOBAL;
            default -> throw new IllegalArgumentException("Unknown variable target type / subject: " + str);
        };
    }

    public String asString() {
        return targetType.name().toLowerCase() + "@" + variableId.asString();
    }

    @Override
    public String toString() {
        return asString();
    }
}
