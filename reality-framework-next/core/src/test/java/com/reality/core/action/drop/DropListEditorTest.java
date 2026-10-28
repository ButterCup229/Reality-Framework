package com.reality.core.action.drop;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DropListEditorTest {

    @Test
    void testRemoveEntry() {
        List<DropEntry> initial = List.of(
                new DropEntry("minecraft:cobblestone", 1),
                new DropEntry("minecraft:dirt", 2)
        );

        List<DropEditAction> edits = List.of(DropEditAction.remove("minecraft:cobblestone"));
        List<DropEntry> result = DropListEditor.applyEdits(initial, edits);

        assertEquals(1, result.size());
        assertEquals("minecraft:dirt", result.get(0).itemId());
        assertEquals(2, result.get(0).count());
    }

    @Test
    void testRemoveEntryByShortId() {
        List<DropEntry> initial = List.of(
                new DropEntry("minecraft:cobblestone", 1)
        );

        List<DropEditAction> edits = List.of(DropEditAction.remove("cobblestone"));
        List<DropEntry> result = DropListEditor.applyEdits(initial, edits);

        assertTrue(result.isEmpty());
    }

    @Test
    void testAddEntry() {
        List<DropEntry> initial = List.of(
                new DropEntry("minecraft:cobblestone", 1)
        );

        List<DropEditAction> edits = List.of(DropEditAction.add("minecraft:diamond", 2));
        List<DropEntry> result = DropListEditor.applyEdits(initial, edits);

        assertEquals(2, result.size());
        assertEquals("minecraft:cobblestone", result.get(0).itemId());
        assertEquals("minecraft:diamond", result.get(1).itemId());
        assertEquals(2, result.get(1).count());
    }

    @Test
    void testModifyEntryCount() {
        List<DropEntry> initial = List.of(
                new DropEntry("minecraft:cobblestone", 1)
        );

        List<DropEditAction> edits = List.of(DropEditAction.modify("minecraft:cobblestone", 5));
        List<DropEntry> result = DropListEditor.applyEdits(initial, edits);

        assertEquals(1, result.size());
        assertEquals("minecraft:cobblestone", result.get(0).itemId());
        assertEquals(5, result.get(0).count());
    }

    @Test
    void testModifyEntryItemAndCount() {
        List<DropEntry> initial = List.of(
                new DropEntry("minecraft:cobblestone", 1)
        );

        List<DropEditAction> edits = List.of(DropEditAction.modify("minecraft:cobblestone", "reality:eldritch_flesh", 2));
        List<DropEntry> result = DropListEditor.applyEdits(initial, edits);

        assertEquals(1, result.size());
        assertEquals("reality:eldritch_flesh", result.get(0).itemId());
        assertEquals(2, result.get(0).count());
    }

    @Test
    void testReplaceFlowDeleteAndAdd() {
        // Vanilla drops: Cobblestone x1
        // Edit flow: Delete Cobblestone, Add Diamond x1
        // Expected final: Diamond x1 (No replace enum mode needed)
        List<DropEntry> initial = List.of(
                new DropEntry("minecraft:cobblestone", 1)
        );

        List<DropEditAction> edits = List.of(
                DropEditAction.remove("minecraft:cobblestone"),
                DropEditAction.add("minecraft:diamond", 1)
        );
        List<DropEntry> result = DropListEditor.applyEdits(initial, edits);

        assertEquals(1, result.size());
        assertEquals("minecraft:diamond", result.get(0).itemId());
        assertEquals(1, result.get(0).count());
    }

    @Test
    void testClearAllDrops() {
        List<DropEntry> initial = List.of(
                new DropEntry("minecraft:cobblestone", 1),
                new DropEntry("minecraft:dirt", 2)
        );

        List<DropEditAction> edits = List.of(DropEditAction.clear());
        List<DropEntry> result = DropListEditor.applyEdits(initial, edits);

        assertTrue(result.isEmpty());
    }

    @Test
    void testDropEntryValidation() {
        assertThrows(NullPointerException.class, () -> new DropEntry(null, 1));
        assertThrows(IllegalArgumentException.class, () -> new DropEntry("", 1));
        assertThrows(IllegalArgumentException.class, () -> new DropEntry("minecraft:stone", 0));
        assertThrows(IllegalArgumentException.class, () -> new DropEntry("minecraft:stone", -1));
    }
}
