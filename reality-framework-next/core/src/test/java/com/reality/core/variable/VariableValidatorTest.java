package com.reality.core.variable;

import com.reality.core.validation.ValidationResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VariableValidatorTest {

    @Test
    void testValidParametersPass() {
        ValidationResult res = VariableValidator.validate(
                "reality:fear",
                "Fear Level",
                VariableType.FLOAT,
                0.0,
                10.0,
                0.0,
                "Fear metric"
        );

        assertTrue(res.isValid());
        assertTrue(res.errors().isEmpty());
        assertEquals("Valid", res.summary());
    }

    @Test
    void testInvalidParametersReportClearErrors() {
        ValidationResult res = VariableValidator.validate(
                "INVALID ID WITH SPACES",
                "",
                null,
                100.0,
                10.0,
                500.0,
                null
        );

        assertFalse(res.isValid());
        assertFalse(res.errors().isEmpty());

        String summary = res.summary();
        assertTrue(summary.contains("Variable ID is invalid"));
        assertTrue(summary.contains("Display name cannot be empty"));
        assertTrue(summary.contains("Variable type must be specified"));
        assertTrue(summary.contains("Minimum bound"));
        assertTrue(summary.contains("Description cannot be null"));
    }

    @Test
    void testIntegerBoundsAreValidatedAfterNormalization() {
        ValidationResult res = VariableValidator.validate(
                "reality:collapsed",
                "Collapsed Integer",
                VariableType.INT,
                0.1,
                0.4,
                0.2,
                "This definition would collapse to a zero-width integer range"
        );

        assertFalse(res.isValid());
        assertTrue(res.summary().contains("after INT normalization"));
    }
}
