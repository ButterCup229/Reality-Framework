package com.reality.core.rule.condition;

import java.util.Objects;

/**
 * Standard binary comparison operators for numeric variable evaluation.
 */
public enum ComparisonOperator {
    LESS_THAN("<") {
        @Override
        public boolean test(double left, double right) {
            return left < right;
        }
    },
    LESS_THAN_OR_EQUAL("<=") {
        @Override
        public boolean test(double left, double right) {
            return left <= right;
        }
    },
    EQUAL("==") {
        @Override
        public boolean test(double left, double right) {
            return Math.abs(left - right) < 0.00001;
        }
    },
    GREATER_THAN_OR_EQUAL(">=") {
        @Override
        public boolean test(double left, double right) {
            return left >= right;
        }
    },
    GREATER_THAN(">") {
        @Override
        public boolean test(double left, double right) {
            return left > right;
        }
    },
    NOT_EQUAL("!=") {
        @Override
        public boolean test(double left, double right) {
            return Math.abs(left - right) >= 0.00001;
        }
    };

    private final String symbol;

    ComparisonOperator(String symbol) {
        this.symbol = symbol;
    }

    public String symbol() {
        return symbol;
    }

    public abstract boolean test(double left, double right);

    public static ComparisonOperator fromSymbol(String symbol) {
        Objects.requireNonNull(symbol, "symbol must not be null");
        for (ComparisonOperator op : values()) {
            if (op.symbol.equals(symbol) || op.name().equalsIgnoreCase(symbol)) {
                return op;
            }
        }
        throw new IllegalArgumentException("Unknown comparison operator: " + symbol);
    }
}
