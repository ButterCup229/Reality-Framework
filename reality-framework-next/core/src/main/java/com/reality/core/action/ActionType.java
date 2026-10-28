package com.reality.core.action;

/**
 * Enumeration of action types executable by the Reality Framework.
 * Defined in T18 Sections 21, 22, 29, 30, 31, 36.
 */
public enum ActionType {
    // Variable Actions
    SET_VARIABLE,
    ADD_VARIABLE,
    RESET_VARIABLE,
    CLAMP_VARIABLE,
    REMOVE_VARIABLE,

    // Server / Gameplay Actions
    POTION_BUFF,
    DAMAGE,
    HEAL,
    KILL,
    ENCHANTMENT,

    // Visual / Reality Actions (for client / M3)
    SET_MODEL,
    SET_TEXTURE,
    SET_GLOW,
    SET_VISIBLE,
    SET_NAME,

    // Server-authorized visual event; playback is synchronized by the platform adapter.
    PLAY_ITEM_ANIMATION;

    public boolean isVariableAction() {
        return this == SET_VARIABLE || this == ADD_VARIABLE || this == RESET_VARIABLE || this == CLAMP_VARIABLE || this == REMOVE_VARIABLE;
    }

    public boolean isServerAction() {
        return this == POTION_BUFF || this == DAMAGE || this == HEAL || this == KILL || this == ENCHANTMENT || this == PLAY_ITEM_ANIMATION;
    }

    public boolean isVisualAction() {
        return this == SET_MODEL || this == SET_TEXTURE || this == SET_GLOW || this == SET_VISIBLE || this == SET_NAME;
    }
}
