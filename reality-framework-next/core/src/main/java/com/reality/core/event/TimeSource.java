package com.reality.core.event;

/**
 * Defines the time source for scheduled and interval events.
 * As specified in T18 Section 18:
 * - GAME_TIME: In-world game ticks. Pauses when world is paused/stopped.
 * - ACTIVE_PLAY_TIME: Accumulated only while player is online and in active play.
 * - REAL_TIME: Wall-clock real time (reserved).
 */
public enum TimeSource {
    GAME_TIME,
    ACTIVE_PLAY_TIME,
    REAL_TIME
}
