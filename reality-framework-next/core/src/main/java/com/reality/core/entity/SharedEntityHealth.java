package com.reality.core.entity;

/** Converts player-facing health units to the one native, authoritative health pool. */
public final class SharedEntityHealth {
    private SharedEntityHealth() {}

    public static double displayed(double nativeHealth, double nativeMax, double viewerMax) {
        requirePositive(nativeMax);
        requirePositive(viewerMax);
        if (!Double.isFinite(nativeHealth)) throw new IllegalArgumentException("health must be finite");
        return Math.clamp(nativeHealth / nativeMax, 0.0, 1.0) * viewerMax;
    }

    public static double toNativeDamage(double effectiveDamage, double nativeMax, double attackerViewMax) {
        requirePositive(nativeMax);
        requirePositive(attackerViewMax);
        if (!Double.isFinite(effectiveDamage) || effectiveDamage < 0) {
            throw new IllegalArgumentException("damage must be finite and non-negative");
        }
        // Overkill must survive conversion, especially when native absorption is present.
        return Math.min(effectiveDamage / attackerViewMax * nativeMax, Double.MAX_VALUE);
    }

    private static void requirePositive(double value) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException("maximum health must be finite and positive");
        }
    }
}
