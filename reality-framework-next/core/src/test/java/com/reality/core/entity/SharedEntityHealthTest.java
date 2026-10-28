package com.reality.core.entity;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SharedEntityHealthTest {
    @Test void twoPlayersShareProgressButNotDisplayedUnits() {
        double nativeHealth = 20;
        nativeHealth -= SharedEntityHealth.toNativeDamage(50, 20, 100);
        assertEquals(50, SharedEntityHealth.displayed(nativeHealth, 20, 100), 1e-8);
        assertEquals(100, SharedEntityHealth.displayed(nativeHealth, 20, 200), 1e-8);
        nativeHealth -= SharedEntityHealth.toNativeDamage(50, 20, 200);
        assertEquals(25, SharedEntityHealth.displayed(nativeHealth, 20, 100), 1e-8);
        assertEquals(50, SharedEntityHealth.displayed(nativeHealth, 20, 200), 1e-8);
    }
    @Test void changingViewMaximumCannotHealNativeEntity() {
        assertEquals(50, SharedEntityHealth.displayed(10, 20, 100));
        assertEquals(500, SharedEntityHealth.displayed(10, 20, 1000));
        assertEquals(0, SharedEntityHealth.displayed(0, 20, 1000));
    }
    @Test void overkillAndInvalidValuesAreBounded() {
        assertEquals(2e8, SharedEntityHealth.toNativeDamage(1e9, 20, 100));
        assertEquals(Double.MAX_VALUE, SharedEntityHealth.toNativeDamage(Double.MAX_VALUE, 100, 1));
        assertThrows(IllegalArgumentException.class, () -> SharedEntityHealth.toNativeDamage(Double.NaN, 20, 100));
        assertThrows(IllegalArgumentException.class, () -> SharedEntityHealth.displayed(10, 20, 0));
        assertThrows(IllegalArgumentException.class, () -> SharedEntityHealth.toNativeDamage(-1, 20, 100));
    }
}
