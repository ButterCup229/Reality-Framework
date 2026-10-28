package com.reality.neoforge.client.ui.hud;

import com.reality.core.variable.VariableDefinition;

/** Player-facing text never exposes the database's technical identity. */
public final class HudVariableLabel {
    private HudVariableLabel() {}
    public static String format(VariableDefinition definition, double value) {
        return definition.displayName() + ": " + definition.formatValue(value)
                + (definition.maximumEnabled() ? " / " + definition.formatValue(definition.max()) : "");
    }
}
