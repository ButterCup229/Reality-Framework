package com.reality.neoforge.compat.sodium;

/** A worker-local slice may temporarily hold one task's immutable view. */
public interface SodiumPeekSlice {
    SodiumPeekSection reality$peekSection();
}
