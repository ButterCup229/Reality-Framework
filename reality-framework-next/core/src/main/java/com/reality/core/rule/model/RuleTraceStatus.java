package com.reality.core.rule.model;

/** Outcome of considering a rule during one target-property resolution. */
public enum RuleTraceStatus {
    DISABLED,
    TARGET_MISMATCH,
    CONDITION_NOT_MET,
    MATCHED
}
