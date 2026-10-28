package com.reality.neoforge.client.ui.hud;

import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HudVariableLabelTest {
    @Test void boundedAndUnboundedLabelsDoNotExposeInternalIds() {
        for (boolean bounded : new boolean[]{true, false}) {
            var d = new VariableDefinition(VariableId.parse("reality:player.afac22fe-3655-464b-b05e-6a3863fd0911"),
                    "恐惧", VariableType.FLOAT, 0, 100, 0, "", VariableDomain.PLAYER, true, bounded, true);
            String label = HudVariableLabel.format(d, 97);
            assertTrue(label.startsWith("恐惧: "));
            assertFalse(label.contains("afac22fe"));
            assertFalse(label.contains("player."));
            assertEquals(bounded, label.contains(" / "));
        }
    }
}
