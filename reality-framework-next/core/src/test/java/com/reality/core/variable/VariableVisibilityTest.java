package com.reality.core.variable;

import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VariableVisibilityTest {
    @Test void definitionsAreVisibleUnlessExplicitlyHidden() {
        assertTrue(DefaultVariables.SAN.playerVisible());
        var definition = new VariableDefinition(VariableId.parse("test:visibility"), "Test", VariableType.FLOAT,
                0, 100, 50, "", VariableDomain.PLAYER, true, true);
        assertTrue(definition.playerVisible());
        assertFalse(definition.withPlayerVisible(false).playerVisible());
        assertEquals(definition, definition.withPlayerVisible(false).withPlayerVisible(true));
    }

    @Test void hidingNeverChangesNumericSemantics() {
        var visible = DefaultVariables.SAN;
        var hidden = visible.withPlayerVisible(false);
        for (double value : new double[]{-10, 0, 20, 50, 150, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertEquals(visible.clamp(value), hidden.clamp(value));
            assertEquals(visible.set(value), hidden.set(value));
            assertEquals(visible.add(40, value), hidden.add(40, value));
            assertEquals(visible.formatValue(value), hidden.formatValue(value));
        }
    }
}
