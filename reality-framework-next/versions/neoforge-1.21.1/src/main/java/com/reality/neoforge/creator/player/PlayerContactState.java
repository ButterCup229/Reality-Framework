package com.reality.neoforge.creator.player;

/** Resolved server-owned player metadata; never persisted as a permanent permission. */
public interface PlayerContactState {
    int NO_ATTACK_CONTACT=1, NO_ENTITY_COLLISION=2;
    int reality$contactFlags();
    void reality$contactFlags(int flags);
    PlayerBehaviorPolicy reality$contactPolicy();
    void reality$contactPolicy(PlayerBehaviorPolicy policy);
}
