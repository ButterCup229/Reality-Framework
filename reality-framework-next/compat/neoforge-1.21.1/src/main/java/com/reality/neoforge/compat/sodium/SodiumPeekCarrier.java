package com.reality.neoforge.compat.sodium;

/** Implemented on a task-owned Sodium context, never on the current world. */
public interface SodiumPeekCarrier {
    SodiumPeekSection reality$peekSection();
    void reality$attachPeekSection(SodiumPeekSection section);
}
