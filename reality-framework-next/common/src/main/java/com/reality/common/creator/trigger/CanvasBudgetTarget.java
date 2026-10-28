package com.reality.common.creator.trigger;

/** An explicitly bound timing value. Its transaction retains both balance and clock phase. */
public interface CanvasBudgetTarget {
    String identity();
    Change plan(String operation, double value);
    interface Change {
        void apply();
        void restore();
    }
}
