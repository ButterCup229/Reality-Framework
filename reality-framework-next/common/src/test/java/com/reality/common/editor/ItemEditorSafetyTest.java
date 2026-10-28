package com.reality.common.editor;

import com.reality.core.action.*;
import com.reality.core.realityitem.*;
import com.reality.core.rule.model.TargetKey;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ItemEditorSafetyTest {
    @Test void consumeOtherVariableDoesNotAlsoChangeSan() {
        var behavior = ItemEditorSafety.consume("custom:energy",-4);
        assertEquals(0,behavior.consumptionSanityDelta());
        assertEquals(List.of(ActionDefinition.addVariable(com.reality.core.id.VariableId.parse("custom:energy"),-4)),behavior.onUseActions());
    }
    @Test void nonFiniteInputIsNeverSilentlyZero() {
        for (String value : List.of("NaN","Infinity","-Infinity","oops",""))
            assertThrows(IllegalArgumentException.class,() -> ItemEditorSafety.finite(value));
        assertEquals(-3.5,ItemEditorSafety.finite(" -3.5 "));
    }
    @Test void advancedActionsCannotBeFlattenedByQuickEditor() {
        var def = RealityItemDefinition.builder(RealityItemId.parse("test:item"),TargetKey.parse("minecraft:apple"))
                .defaultBehavior(RealityItemBehavior.consume(0,List.of(ActionDefinition.heal(2)))) .build();
        assertThrows(IllegalArgumentException.class,() -> ItemEditorSafety.requireEditable(def,true));
        assertThrows(IllegalArgumentException.class,() -> ItemEditorSafety.requireEditable(def,false));
    }
}
