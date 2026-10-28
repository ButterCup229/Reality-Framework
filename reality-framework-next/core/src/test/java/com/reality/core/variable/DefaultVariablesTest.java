package com.reality.core.variable;

import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DefaultVariablesTest {

    @Test
    void testStandardDefaultsExistAndAreValid() {
        assertNotNull(DefaultVariables.SAN);
        assertEquals(VariableId.of("reality", "san"), DefaultVariables.SAN.id());
        assertEquals(VariableType.INT, DefaultVariables.SAN.type());
        assertEquals(0.0, DefaultVariables.SAN.min());
        assertEquals(100.0, DefaultVariables.SAN.max());
        assertEquals(100.0, DefaultVariables.SAN.defaultValue());

        assertNotNull(DefaultVariables.FEAR);
        assertEquals(VariableId.of("reality", "fear"), DefaultVariables.FEAR.id());
        assertEquals(VariableType.FLOAT, DefaultVariables.FEAR.type());
        assertEquals(0.0, DefaultVariables.FEAR.min());
        assertEquals(10.0, DefaultVariables.FEAR.max());
        assertEquals(0.0, DefaultVariables.FEAR.defaultValue());

        assertNotNull(DefaultVariables.CORRUPTION);
        assertEquals(VariableId.of("reality", "corruption"), DefaultVariables.CORRUPTION.id());
    }

    @Test
    void testSanAndFearShareIdenticalApi() {
        VariableDefinition san = DefaultVariables.SAN;
        VariableDefinition fear = DefaultVariables.FEAR;

        // SAN: start 100, reduce 30 -> 70
        double newSan = san.add(san.defaultValue(), -30.0);
        assertEquals(70.0, newSan);

        // Fear: start 0.0, add 4.5 -> 4.5
        double newFear = fear.add(fear.defaultValue(), 4.5);
        assertEquals(4.5, newFear);

        // Clamp both cleanly at their independent bounds
        assertEquals(0.0, san.add(newSan, -150.0));
        assertEquals(10.0, fear.add(newFear, 20.0));

        // Format
        assertEquals("70", san.formatValue(newSan));
        assertEquals("4.50", fear.formatValue(newFear));
    }

    @Test
    void testCustomVariableUsesSameModelWithoutEngineSpecialCasing() {
        VariableDefinition custom = new VariableDefinition(
                VariableId.of("mod", "infection"),
                "Infection",
                VariableType.FLOAT,
                0.0,
                1.0,
                0.0,
                "Zombie infection rate"
        );

        assertEquals(0.5, custom.clamp(0.5));
        assertEquals(1.0, custom.add(0.8, 0.4));
    }
}
