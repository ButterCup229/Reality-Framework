package com.reality.common.creator.effect;

/** Same-step native commit/rollback. Successful earlier steps are never refunded. */
public interface ReversibleChange {
    void apply();
    void restore();
}
