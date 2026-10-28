package com.reality.core.rule.model;

/** Whether a matched rule supplied a property or lost it to a higher-precedence rule. */
public enum PropertyOverrideStatus {
    APPLIED,
    RETAINED_HIGHER_PRECEDENCE
}
