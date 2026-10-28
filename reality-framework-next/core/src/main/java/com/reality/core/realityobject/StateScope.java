package com.reality.core.realityobject;

/**
 * Defines the state evaluation scope for a Reality Object.
 * <ul>
 *     <li>{@link #PLAYER}: Activation and state are evaluated per-player (observer dependent).</li>
 *     <li>{@link #WORLD}: Activation and state are shared globally across the world.</li>
 *     <li>{@link #GROUP}: Reserved for group/team-scoped evaluation.</li>
 * </ul>
 */
public enum StateScope {
    PLAYER,
    WORLD,
    GROUP
}
