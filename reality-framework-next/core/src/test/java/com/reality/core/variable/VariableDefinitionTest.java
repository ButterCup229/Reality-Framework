package com.reality.core.variable;

import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VariableDefinitionTest {

    private final VariableId testId = VariableId.of("test", "metric");

    @Test
    void testValidIntDefinition() {
        VariableDefinition def = new VariableDefinition(
                testId,
                "Test Metric",
                VariableType.INT,
                0.0,
                100.0,
                50.0,
                "A sample integer metric"
        );

        assertEquals(testId, def.id());
        assertEquals("Test Metric", def.displayName());
        assertEquals(VariableType.INT, def.type());
        assertEquals(0.0, def.min());
        assertEquals(100.0, def.max());
        assertEquals(50.0, def.defaultValue());
        assertEquals("50", def.formatValue(50.0));
    }

    @Test
    void testValidFloatDefinition() {
        VariableDefinition def = new VariableDefinition(
                testId,
                "Float Metric",
                VariableType.FLOAT,
                -10.5,
                10.5,
                0.0,
                "A sample float metric"
        );

        assertEquals(-10.5, def.min());
        assertEquals(10.5, def.max());
        assertEquals(0.0, def.defaultValue());
    }

    @Test
    void testInvalidBoundsThrowException() {
        // min >= max
        assertThrows(IllegalArgumentException.class, () ->
                new VariableDefinition(testId, "Invalid", VariableType.INT, 100.0, 50.0, 75.0, "desc"));
        assertThrows(IllegalArgumentException.class, () ->
                new VariableDefinition(testId, "Invalid", VariableType.INT, 50.0, 50.0, 50.0, "desc"));

        // default < min
        assertThrows(IllegalArgumentException.class, () ->
                new VariableDefinition(testId, "Invalid", VariableType.INT, 10.0, 100.0, 5.0, "desc"));

        // default > max
        assertThrows(IllegalArgumentException.class, () ->
                new VariableDefinition(testId, "Invalid", VariableType.INT, 10.0, 100.0, 105.0, "desc"));

        // NaN
        assertThrows(IllegalArgumentException.class, () ->
                new VariableDefinition(testId, "Invalid", VariableType.INT, Double.NaN, 100.0, 50.0, "desc"));
        assertThrows(IllegalArgumentException.class, () ->
                new VariableDefinition(testId, "Invalid", VariableType.FLOAT, 0.0, Double.POSITIVE_INFINITY, 50.0, "desc"));
        assertThrows(IllegalArgumentException.class, () ->
                new VariableDefinition(testId, "Invalid", VariableType.FLOAT, 0.0, 100.0, Double.NEGATIVE_INFINITY, "desc"));

        // Blank name
        assertThrows(IllegalArgumentException.class, () ->
                new VariableDefinition(testId, "   ", VariableType.INT, 0.0, 100.0, 50.0, "desc"));
    }

    @Test
    void testClampBehavior() {
        VariableDefinition def = new VariableDefinition(
                testId, "Clamp Test", VariableType.INT, 0.0, 100.0, 50.0, "desc"
        );

        assertEquals(0.0, def.clamp(-25.0));
        assertEquals(0.0, def.clamp(0.0));
        assertEquals(50.0, def.clamp(50.0));
        assertEquals(100.0, def.clamp(100.0));
        assertEquals(100.0, def.clamp(150.0));
        assertEquals(50.0, def.clamp(Double.NaN)); // Fallback to default
    }

    @Test
    void testAddAndSetOperations() {
        VariableDefinition def = new VariableDefinition(
                testId, "Ops Test", VariableType.INT, 0.0, 100.0, 50.0, "desc"
        );

        // Add within bounds
        assertEquals(70.0, def.add(50.0, 20.0));
        assertEquals(30.0, def.add(50.0, -20.0));

        // Add with overflow / underflow clamping
        assertEquals(100.0, def.add(80.0, 50.0));
        assertEquals(0.0, def.add(20.0, -50.0));

        // Set with clamping
        assertEquals(85.0, def.set(85.0));
        assertEquals(100.0, def.set(200.0));
        assertEquals(0.0, def.set(-50.0));
        assertEquals(50.0, def.set(Double.NaN));
        assertEquals(50.0, def.add(50.0, Double.NaN));
        assertEquals(50.0, def.add(Double.NaN, 20.0));
        assertEquals(100.0, def.set(Double.POSITIVE_INFINITY));
        assertEquals(0.0, def.set(Double.NEGATIVE_INFINITY));
    }

    @Test
    void testIntNormalizesFractions() {
        VariableDefinition def = new VariableDefinition(
                testId, "Int Normalizer", VariableType.INT, 0.0, 100.0, 50.0, "desc"
        );

        assertEquals(55.0, def.clamp(54.8));
        assertEquals(54.0, def.clamp(54.2));
    }

    @Test
    void testIntBoundsMustRemainValidAfterNormalization() {
        assertThrows(IllegalArgumentException.class, () ->
                new VariableDefinition(testId, "Collapsed", VariableType.INT, 0.1, 0.4, 0.2, "desc"));
    }
}
