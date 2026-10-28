package com.reality.core.realityitem;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RealityItemIdTest {

    @Test
    @DisplayName("Parse valid namespace:path and bare path")
    void testParseValid() {
        RealityItemId id1 = RealityItemId.parse("reality:eldritch_flesh");
        assertEquals("reality", id1.namespace());
        assertEquals("eldritch_flesh", id1.path());
        assertEquals("reality:eldritch_flesh", id1.asString());

        RealityItemId id2 = RealityItemId.parse("cursed_amulet");
        assertEquals("reality", id2.namespace());
        assertEquals("cursed_amulet", id2.path());
    }

    @Test
    @DisplayName("Throws on invalid characters or empty string")
    void testInvalid() {
        assertThrows(NullPointerException.class, () -> RealityItemId.parse(null));
        assertThrows(IllegalArgumentException.class, () -> RealityItemId.of("bad*ns", "bad"));
        assertThrows(IllegalArgumentException.class, () -> RealityItemId.of("reality", "bad space"));
    }

    @Test
    @DisplayName("Comparable and equality")
    void testEquality() {
        RealityItemId id1 = RealityItemId.of("reality", "item_a");
        RealityItemId id2 = RealityItemId.of("reality", "item_a");
        RealityItemId id3 = RealityItemId.of("reality", "item_b");

        assertEquals(id1, id2);
        assertEquals(id1.hashCode(), id2.hashCode());
        assertTrue(id1.compareTo(id3) < 0);
    }
}
