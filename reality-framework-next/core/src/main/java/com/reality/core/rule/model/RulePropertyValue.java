package com.reality.core.rule.model;

import java.util.Objects;

/**
 * Supported immutable values for a target property override.
 */
public sealed interface RulePropertyValue permits RulePropertyValue.Text, RulePropertyValue.Numeric, RulePropertyValue.Flag {
    static Text text(String value) {
        return new Text(value);
    }

    static Numeric number(double value) {
        return new Numeric(value);
    }

    static Flag flag(boolean value) {
        return new Flag(value);
    }

    record Text(String value) implements RulePropertyValue {
        public Text {
            Objects.requireNonNull(value, "value must not be null");
        }
    }

    record Numeric(double value) implements RulePropertyValue {
        public Numeric {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("numeric property value must be finite");
            }
        }
    }

    record Flag(boolean value) implements RulePropertyValue {}
}
