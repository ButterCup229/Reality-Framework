package com.reality.core.variable;

import com.reality.core.id.VariableId;

import java.util.List;
import java.util.Map;

/**
 * Opt-in example definitions for demos and tests; never injected by the game or client UI.
 * <p>
 * IMPORTANT: SAN is NOT hardcoded into engine branching logic.
 * It is provided purely as a reusable example definition, proving
 * that all variables (SAN, Fear, Corruption, etc.) share the exact same domain engine.
 */
public final class DefaultVariables {

    public static final VariableId SAN_ID = VariableId.of("reality", "san");
    public static final VariableDefinition SAN = new VariableDefinition(
            SAN_ID,
            "Sanity",
            VariableType.INT,
            0.0,
            100.0,
            100.0,
            "Player mental stability index. Lower values reveal distorted realities."
    );

    public static final VariableId FEAR_ID = VariableId.of("reality", "fear");
    public static final VariableDefinition FEAR = new VariableDefinition(
            FEAR_ID,
            "Fear",
            VariableType.FLOAT,
            0.0,
            10.0,
            0.0,
            "Psychological fear level induced by eerie environments or horrific occurrences."
    );

    public static final VariableId CORRUPTION_ID = VariableId.of("reality", "corruption");
    public static final VariableDefinition CORRUPTION = new VariableDefinition(
            CORRUPTION_ID,
            "Corruption",
            VariableType.INT,
            0.0,
            100.0,
            0.0,
            "Environmental or mental corruption metric."
    );

    private static final Map<VariableId, VariableDefinition> DEFAULTS = Map.of(
            SAN_ID, SAN,
            FEAR_ID, FEAR,
            CORRUPTION_ID, CORRUPTION
    );

    private DefaultVariables() {}

    /**
     * Returns an unmodifiable map of standard default variable definitions.
     */
    public static Map<VariableId, VariableDefinition> getDefaultSeeds() {
        return DEFAULTS;
    }

    /**
     * Returns the list of standard default seed definitions.
     */
    public static List<VariableDefinition> asList() {
        return List.of(SAN, FEAR, CORRUPTION);
    }
}
