package com.reality.common.script.javascript;

import java.util.Objects;

/** Validated proposal, never a committed world modification. */
public record JavaScriptAction(JavaScriptRole target, Operation operation, String variable,
                               double value, String statusId, int durationTicks, Double pitch) {
    public JavaScriptAction(JavaScriptRole target, Operation operation, String variable, double value, String statusId, int durationTicks) {
        this(target, operation, variable, value, statusId, durationTicks, null);
    }
    public enum Operation { ADD, SET, GRANT, STATUS, BUFF, ROTATION }
    public JavaScriptAction {
        Objects.requireNonNull(target); Objects.requireNonNull(operation);
        Objects.requireNonNull(variable); Objects.requireNonNull(statusId);
        if (!Double.isFinite(value) || variable.length() > 128) throw new IllegalArgumentException("INVALID_SCRIPT_ACTION");
        boolean status = operation == Operation.STATUS || operation == Operation.BUFF;
        if (status) {
            if (durationTicks < 1 || statusId.length() > 128 || !statusId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
                throw new IllegalArgumentException("INVALID_SCRIPT_STATUS");
        } else if (!statusId.isEmpty() || durationTicks != 0) throw new IllegalArgumentException("UNEXPECTED_STATUS_FIELDS");
        if ((operation == Operation.ROTATION) != (pitch != null)) throw new IllegalArgumentException("UNEXPECTED_PITCH");
        if (operation == Operation.ROTATION) {
            if (target != JavaScriptRole.ACTOR || !variable.isEmpty() || !Float.isFinite((float)value)
                    || !Double.isFinite(pitch) || Math.abs(pitch)>90) throw new IllegalArgumentException("INVALID_ROTATION");
        } else if (operation == Operation.STATUS) {
            if (!variable.isEmpty() || target == JavaScriptRole.WORLD || target == JavaScriptRole.SELF || value < 1 || value > 256 || value != Math.rint(value))
                throw new IllegalArgumentException("INVALID_NATIVE_STATUS");
        } else if (variable.isBlank()) throw new IllegalArgumentException("MISSING_VARIABLE");
    }
}
