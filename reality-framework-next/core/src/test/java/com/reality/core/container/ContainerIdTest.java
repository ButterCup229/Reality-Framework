package com.reality.core.container;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ContainerId Core Domain Tests")
class ContainerIdTest {

    @Test
    @DisplayName("Parse valid namespaced identifier")
    void testParseNamespaced() {
        ContainerId id = ContainerId.parse("reality:personal_chest_1");
        assertEquals("reality", id.namespace());
        assertEquals("personal_chest_1", id.path());
        assertEquals("reality:personal_chest_1", id.asString());
    }

    @Test
    @DisplayName("Parse identifier without namespace defaults to 'reality'")
    void testParseDefaultNamespace() {
        ContainerId id = ContainerId.parse("vault_alpha");
        assertEquals("reality", id.namespace());
        assertEquals("vault_alpha", id.path());
        assertEquals("reality:vault_alpha", id.asString());
    }

    @Test
    @DisplayName("Case insensitive parsing")
    void testCaseInsensitivity() {
        ContainerId id = ContainerId.parse("REALITY:Chest_01");
        assertEquals("reality", id.namespace());
        assertEquals("chest_01", id.path());
    }

    @Test
    @DisplayName("Reject invalid characters")
    void testInvalidCharacters() {
        assertThrows(IllegalArgumentException.class, () -> ContainerId.of("bad namespace", "vault"));
        assertThrows(IllegalArgumentException.class, () -> ContainerId.of("reality", "vault@special"));
        assertThrows(NullPointerException.class, () -> ContainerId.of(null, "vault"));
        assertThrows(NullPointerException.class, () -> ContainerId.of("reality", null));
    }

    @Test
    @DisplayName("Comparison and equality")
    void testComparisonAndEquality() {
        ContainerId a = ContainerId.of("reality", "chest_a");
        ContainerId b = ContainerId.of("reality", "chest_b");
        ContainerId a2 = ContainerId.of("reality", "chest_a");

        assertEquals(a, a2);
        assertEquals(a.hashCode(), a2.hashCode());
        assertTrue(a.compareTo(b) < 0);
        assertTrue(b.compareTo(a) > 0);
    }
}
