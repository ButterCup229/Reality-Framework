package com.reality.core.id;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class VariableIdTest {

    @Test
    void testValidIdCreationAndParsing() {
        VariableId id1 = VariableId.of("reality", "san");
        assertEquals("reality", id1.namespace());
        assertEquals("san", id1.path());
        assertEquals("reality:san", id1.asString());

        VariableId id2 = VariableId.parse("custom_mod:fear-level.1");
        assertEquals("custom_mod", id2.namespace());
        assertEquals("fear-level.1", id2.path());
        assertEquals("custom_mod:fear-level.1", id2.asString());

        VariableId id3 = VariableId.parse("simple_name");
        assertEquals("reality", id3.namespace());
        assertEquals("simple_name", id3.path());
    }

    @Test
    void testCaseInsensitiveNormalization() {
        VariableId id = VariableId.of("REALITY", "SAN");
        assertEquals("reality", id.namespace());
        assertEquals("san", id.path());
        assertEquals("reality:san", id.asString());
        assertEquals(VariableId.of("reality", "san"), id);
    }

    @Test
    void testNormalizationDoesNotDependOnSystemLocale() {
        Locale originalLocale = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));

            assertEquals("reality:item", VariableId.of("REALITY", "ITEM").asString());
            assertEquals("reality:item", VariableId.parse("REALITY:ITEM").asString());
        } finally {
            Locale.setDefault(originalLocale);
        }
    }

    @Test
    void testInvalidCharactersThrowException() {
        assertThrows(NullPointerException.class, () -> VariableId.of(null, "san"));
        assertThrows(NullPointerException.class, () -> VariableId.of("reality", null));

        assertThrows(IllegalArgumentException.class, () -> VariableId.of("real ity", "san"));
        assertThrows(IllegalArgumentException.class, () -> VariableId.of("reality", "san!"));
        assertThrows(IllegalArgumentException.class, () -> VariableId.of("reality", "san/sub"));
        assertThrows(IllegalArgumentException.class, () -> VariableId.of("", "san"));
        assertThrows(IllegalArgumentException.class, () -> VariableId.of("reality", ""));
    }

    @Test
    void testEqualityAndComparison() {
        VariableId a = VariableId.of("reality", "a");
        VariableId b = VariableId.of("reality", "b");
        VariableId c = VariableId.of("custom", "z");

        assertEquals(a, VariableId.of("reality", "a"));
        assertNotEquals(a, b);
        assertTrue(a.compareTo(b) < 0);
        assertTrue(a.compareTo(c) > 0); // "reality" > "custom"
    }
}
