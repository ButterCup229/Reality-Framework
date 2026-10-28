package com.reality.core.holder;

import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VariableHolderTest {

    @Test
    void testSimpleVariableHolderOperations() {
        VariableHolder holder = new SimpleVariableHolder(HolderType.PLAYER, "test-player-uuid");
        assertEquals(HolderType.PLAYER, holder.type());
        assertEquals("test-player-uuid", holder.holderId());

        VariableId san = VariableId.parse("reality:sanity");
        assertFalse(holder.has(san));
        assertEquals(0.0, holder.get(san));
        assertTrue(holder.getRaw(san).isEmpty());

        // Set
        holder.set(san, 75.0);
        assertTrue(holder.has(san));
        assertEquals(75.0, holder.get(san));
        assertEquals(75.0, holder.getRaw(san).orElseThrow());

        // Add
        holder.add(san, -15.0);
        assertEquals(60.0, holder.get(san));

        // Snapshot
        Map<VariableId, Double> snap = holder.snapshot();
        assertEquals(1, snap.size());
        assertEquals(60.0, snap.get(san));

        // Reset
        holder.reset(san);
        assertFalse(holder.has(san));
        assertEquals(0.0, holder.get(san));
    }

    @Test
    void testAutoBindingDefinition() {
        VariableId san = VariableId.parse("reality:sanity");
        AutoBindingDefinition def = AutoBindingDefinition.ofPlayer(san, 100.0, 0.0, 100.0);

        assertEquals(HolderType.PLAYER, def.targetHolderType());
        assertTrue(def.filterTag().isEmpty());
        assertEquals(100.0, def.defaultValue());
        assertEquals(0.0, def.min());
        assertEquals(100.0, def.max());

        assertEquals(50.0, def.clamp(50.0));
        assertEquals(0.0, def.clamp(-10.0));
        assertEquals(100.0, def.clamp(120.0));

        // Item with tag
        VariableId killCount = VariableId.parse("custom:kill_count");
        AutoBindingDefinition itemDef = AutoBindingDefinition.ofItem("reality:weapon", killCount, 0.0, 0.0, 9999.0);
        assertEquals(HolderType.ITEM, itemDef.targetHolderType());
        assertEquals("reality:weapon", itemDef.filterTag().orElseThrow());
    }

    @Test
    void testAutoBindingValidation() {
        VariableId san = VariableId.parse("reality:sanity");
        assertThrows(IllegalArgumentException.class, () ->
                new AutoBindingDefinition(HolderType.PLAYER, null, san, 100.0, 50.0, 10.0) // min > max
        );
        assertThrows(IllegalArgumentException.class, () ->
                new AutoBindingDefinition(HolderType.PLAYER, null, san, 150.0, 0.0, 100.0) // default > max
        );
        assertThrows(IllegalArgumentException.class, () ->
                new AutoBindingDefinition(HolderType.PLAYER, null, san, Double.NaN, 0.0, 100.0)
        );
    }

    @Test
    void rejectsNonFiniteValuesBeforeTheyCanPolluteGenericHolderState() {
        VariableHolder holder = new SimpleVariableHolder(HolderType.ITEM, "item-1");
        VariableId id = VariableId.parse("reality:kill_count");

        assertThrows(IllegalArgumentException.class, () -> holder.set(id, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> holder.add(id, Double.POSITIVE_INFINITY));
        assertFalse(holder.has(id));
    }
}
