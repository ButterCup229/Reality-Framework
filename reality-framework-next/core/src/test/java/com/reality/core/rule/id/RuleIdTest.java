package com.reality.core.rule.id;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RuleIdTest {

    @Test
    void testValidParse() {
        RuleId id = RuleId.parse("reality:darkness_drain");
        assertEquals("reality", id.namespace());
        assertEquals("darkness_drain", id.path());
        assertEquals("reality:darkness_drain", id.asString());
    }

    @Test
    void testDefaultNamespace() {
        RuleId id = RuleId.parse("hallucination");
        assertEquals("reality", id.namespace());
        assertEquals("hallucination", id.path());
        assertEquals("reality:hallucination", id.asString());
    }

    @Test
    void testCaseNormalization() {
        RuleId id = RuleId.parse("REALITY:DARKNESS_DRAIN");
        assertEquals("reality", id.namespace());
        assertEquals("darkness_drain", id.path());
        assertEquals("reality:darkness_drain", id.asString());
    }

    @Test
    void testInvalidIdentifier() {
        assertThrows(IllegalArgumentException.class, () -> RuleId.of("real ity", "rule"));
        assertThrows(IllegalArgumentException.class, () -> RuleId.of("reality", "rule!"));
        assertThrows(IllegalArgumentException.class, () -> RuleId.of("", "rule"));
        assertThrows(NullPointerException.class, () -> RuleId.parse(null));
    }

    @Test
    void testEqualsAndCompare() {
        RuleId id1 = RuleId.of("reality", "rule_a");
        RuleId id2 = RuleId.of("reality", "rule_a");
        RuleId id3 = RuleId.of("reality", "rule_b");

        assertEquals(id1, id2);
        assertEquals(id1.hashCode(), id2.hashCode());
        assertTrue(id1.compareTo(id3) < 0);
    }
}