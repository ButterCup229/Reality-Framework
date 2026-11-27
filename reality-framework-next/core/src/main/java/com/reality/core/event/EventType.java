package com.reality.core.event;

/**
 * Enumeration of supported events in the Reality Framework.
 * Defined in T18 (Gate 2.5), covering local behavior events and global scheduled events.
 */
public enum EventType {
    // Local / Target events
    ON_KILL_ENTITY,
    ON_DAMAGE,
    ON_DAMAGED,
    ON_EAT_COMPLETE,
    ON_DRINK_COMPLETE,
    ON_USE_COMPLETE,
    ON_INTERACT,
    ON_BREAK_COMPLETE,
    ON_PLACE_COMPLETE,
    ON_PICKUP,
    ON_EQUIP,
    ON_UNEQUIP,

    // Global / Timed events
    INTERVAL,
    WORLD_LOAD,
    PLAYER_JOIN,
    PLAYER_LEAVE,
    DAY_CHANGED,
    ON_USE_AIR,
    ON_DROP,
    ON_ENTER_RANGE,
    ON_LEAVE_RANGE,
    ON_ENTER_DIMENSION,
    ON_LEAVE_DIMENSION,
    ON_EQUIPMENT_TICK,
    ON_BLOCK,
    ON_POTION_DRINK,
    ON_POTION_HIT,
    ON_POTION_PULSE,
    VARIABLE_CHANGED,
    ON_DEATH,
    CONDITION_SUSTAINED,
    WEATHER_CHANGED,
    ON_SNEAK_USE,
    ON_ATTACK_AIR,
    ON_SNEAK_ATTACK_AIR,
    ON_KEY_PRESS,
    ON_KEY_RELEASE,
    ON_JUMP,
    ON_SNEAK_START,
    ON_SNEAK_END,
    ON_SPRINT_START,
    ON_SPRINT_END,
    PLAYER_DEATH_INTERCEPTED;

    public boolean isGlobal() {
        return this == INTERVAL || this == WORLD_LOAD || this == WEATHER_CHANGED || this == PLAYER_JOIN || this == PLAYER_LEAVE || this == DAY_CHANGED;
    }

    public boolean isLocal() {
        return !isGlobal();
    }
}
