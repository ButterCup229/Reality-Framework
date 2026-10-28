package com.reality.core.action;

import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ActionDefinitionTest {

    @Test
    void testVariableActions() {
        VariableId san = VariableId.parse("reality:sanity");
        ActionDefinition setAct = ActionDefinition.setVariable(san, 80.0);
        assertEquals(ActionType.SET_VARIABLE, setAct.type());
        assertTrue(setAct.type().isVariableAction());
        assertEquals("reality:sanity", setAct.key());
        assertEquals(80.0, setAct.numberValue());

        ActionDefinition addAct = ActionDefinition.addVariable(san, -10.0);
        assertEquals(ActionType.ADD_VARIABLE, addAct.type());
        assertEquals(-10.0, addAct.numberValue());

        ActionDefinition resetAct = ActionDefinition.resetVariable(san);
        assertEquals(ActionType.RESET_VARIABLE, resetAct.type());

        ActionDefinition removeAct = ActionDefinition.removeVariable(san);
        assertEquals(ActionType.REMOVE_VARIABLE, removeAct.type());
        assertTrue(removeAct.type().isVariableAction());
        assertEquals("reality:sanity", removeAct.key());
    }

    @Test
    void testServerAndVisualActions() {
        ActionDefinition potion = ActionDefinition.potionBuff("minecraft:slowness", 200, 1);
        assertEquals(ActionType.POTION_BUFF, potion.type());
        assertTrue(potion.type().isServerAction());
        assertEquals("minecraft:slowness", potion.key());
        assertEquals(200.0, potion.numberValue());
        assertEquals("1", potion.textValue());

        ActionDefinition enchant = ActionDefinition.enchantment("minecraft:sharpness", 3);
        assertEquals(ActionType.ENCHANTMENT, enchant.type());
        assertEquals("minecraft:sharpness", enchant.key());
        assertEquals(3.0, enchant.numberValue());

        ActionDefinition model = ActionDefinition.setModel("reality:models/corrupted_zombie.json");
        assertEquals(ActionType.SET_MODEL, model.type());
        assertTrue(model.type().isVisualAction());
        assertEquals("reality:models/corrupted_zombie.json", model.textValue());
    }
}
