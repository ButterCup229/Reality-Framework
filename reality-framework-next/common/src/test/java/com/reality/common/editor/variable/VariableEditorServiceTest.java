package com.reality.common.editor.variable;

import com.reality.core.validation.ValidationResult;
import com.reality.core.variable.DefaultVariables;
import com.reality.core.variable.VariableType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("VariableEditorService Tests")
class VariableEditorServiceTest {

    private VariableEditorService service;

    @BeforeEach
    void setUp() {
        service = new VariableEditorService();
    }

    @Test
    @DisplayName("Valid definition inputs pass validation successfully")
    void testValidDefinitionPasses() {
        ValidationResult result = service.validateDefinition(
                "custom:mana",
                "Mana",
                VariableType.FLOAT,
                0.0,
                100.0,
                50.0,
                "Magical energy points"
        );

        assertTrue(result.isValid());
        assertTrue(result.errors().isEmpty());
    }

    @Test
    @DisplayName("Invalid ID syntax returns failure with diagnostic error")
    void testInvalidIdRejected() {
        ValidationResult result = service.validateDefinition(
                "INVALID ID WITH SPACES",
                "Mana",
                VariableType.FLOAT,
                0.0,
                100.0,
                50.0,
                "Magical energy points"
        );

        assertFalse(result.isValid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("Variable ID is invalid")));
    }

    @Test
    @DisplayName("Out of range bounds and default values return clear diagnostic errors")
    void testOutOfRangeBoundsRejected() {
        ValidationResult boundsResult = service.validateDefinition(
                "reality:test",
                "Test",
                VariableType.INT,
                100.0,
                10.0, // min > max
                50.0,
                "Description"
        );
        assertFalse(boundsResult.isValid());
        assertTrue(boundsResult.errors().stream().anyMatch(e -> e.contains("must be strictly less than maximum bound")));

        ValidationResult defaultResult = service.validateDefinition(
                "reality:test",
                "Test",
                VariableType.INT,
                0.0,
                100.0,
                500.0, // default > max
                "Description"
        );
        assertFalse(defaultResult.isValid());
        assertTrue(defaultResult.errors().stream().anyMatch(e -> e.contains("must fall within range")));
    }

    @Test
    @DisplayName("Non-finite values are rejected by validateValue")
    void testValidateValueRejectsNonFinite() {
        assertFalse(service.validateValue(Double.NaN).isValid());
        assertFalse(service.validateValue(Double.POSITIVE_INFINITY).isValid());
        assertFalse(service.validateValue(Double.NEGATIVE_INFINITY).isValid());
        assertTrue(service.validateValue(42.0).isValid());
    }

    @Test
    @DisplayName("clampValue safely bounds raw values using definition rules")
    void testClampValue() {
        assertEquals(100.0, service.clampValue(DefaultVariables.SAN, 150.0));
        assertEquals(0.0, service.clampValue(DefaultVariables.SAN, -50.0));
        assertEquals(75.0, service.clampValue(DefaultVariables.SAN, 75.0));
    }

    @Test
    @DisplayName("Creator threshold and network-safe text limits are validated in the common service")
    void testPermissionThresholdAndTextLimits() {
        assertFalse(service.isCreatorPermissionLevel(VariableEditorService.CREATOR_PERMISSION_LEVEL - 1));
        assertTrue(service.isCreatorPermissionLevel(VariableEditorService.CREATOR_PERMISSION_LEVEL));

        ValidationResult result = service.validateDefinition(
                "custom:mana", "M".repeat(VariableEditorService.MAX_DISPLAY_NAME_LENGTH + 1),
                VariableType.FLOAT, 0.0, 100.0, 50.0, "description");
        assertFalse(result.isValid());
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("Display name must be at most")));
    }
}
