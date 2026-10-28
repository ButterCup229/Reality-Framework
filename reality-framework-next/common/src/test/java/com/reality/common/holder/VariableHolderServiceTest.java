package com.reality.common.holder;

import com.reality.core.holder.AutoBindingDefinition;
import com.reality.core.holder.HolderType;
import com.reality.core.holder.VariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VariableHolderServiceTest {

    @Test
    void testAutoBindingApplication() {
        VariableHolderService service = new VariableHolderService();

        VariableId san = VariableId.parse("reality:sanity");
        service.registerAutoBinding(AutoBindingDefinition.ofPlayer(san, 100.0, 0.0, 100.0));

        VariableId killCount = VariableId.parse("custom:kill_count");
        service.registerAutoBinding(AutoBindingDefinition.ofItem("reality:weapon", killCount, 0.0, 0.0, 1000.0));

        // Player holder should automatically get SAN = 100
        VariableHolder player = service.getOrCreateHolder(HolderType.PLAYER, "player-1", List.of());
        assertTrue(player.has(san));
        assertEquals(100.0, player.get(san));

        // Modify player SAN to 80
        player.set(san, 80.0);

        // Fetching again should NOT reset to 100
        VariableHolder fetched = service.getOrCreateHolder(HolderType.PLAYER, "player-1", List.of());
        assertEquals(80.0, fetched.get(san));

        // Item without matching tag should NOT get kill_count
        VariableHolder itemNoTag = service.getOrCreateHolder(HolderType.ITEM, "item-1", List.of("other_tag"));
        assertFalse(itemNoTag.has(killCount));

        // Item WITH matching tag should get kill_count = 0
        VariableHolder itemWithTag = service.getOrCreateHolder(HolderType.ITEM, "item-2", List.of("reality:weapon"));
        assertTrue(itemWithTag.has(killCount));
        assertEquals(0.0, itemWithTag.get(killCount));
    }

    @Test
    void strictNonPlayerHoldersUseTheSharedVariableDefinitionBounds() {
        VariableId san = VariableId.parse("reality:sanity");
        VariableDefinition definition = new VariableDefinition(
                san, "SAN", VariableType.INT, 0.0, 100.0, 100.0, "test"
        );
        VariableHolderService service = new VariableHolderService(
                id -> java.util.Optional.ofNullable(Map.of(san, definition).get(id)), true
        );
        VariableHolder world = service.getWorldHolder();

        assertEquals(100.0, world.set(san, 999.0));
        assertEquals(0.0, world.add(san, -999.0));
        world.reset(san);
        assertEquals(100.0, world.get(san));
        assertThrows(IllegalArgumentException.class, () -> world.set(VariableId.parse("reality:unknown"), 1.0));
    }
}
