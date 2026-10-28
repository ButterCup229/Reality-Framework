package com.reality.core.variable;

/**
 * Supported data types for Reality Framework variables.
 */
public enum VariableType {
    INT {
        @Override
        public double normalize(double value) {
            return Math.round(value);
        }

        @Override
        public String format(double value) {
            return String.valueOf((long) Math.round(value));
        }

        @Override
        public boolean isIntegral() {
            return true;
        }
    },
    FLOAT {
        @Override
        public double normalize(double value) {
            return value;
        }

        @Override
        public String format(double value) {
            return String.format("%.2f", value);
        }

        @Override
        public boolean isIntegral() {
            return false;
        }
    };

    /**
     * Normalizes a raw double value according to type rules (e.g. rounding for INT).
     */
    public abstract double normalize(double value);

    /**
     * Formats the value into a human-readable representation for UI or logs.
     */
    public abstract String format(double value);

    /**
     * Returns true if this variable represents discrete integer steps.
     */
    public abstract boolean isIntegral();
}
