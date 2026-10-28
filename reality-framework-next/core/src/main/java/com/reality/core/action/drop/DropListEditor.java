package com.reality.core.action.drop;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Pure domain utility for applying direct edits to a drop list.
 */
public final class DropListEditor {

    private DropListEditor() {}

    /**
     * Applies the given list of edits to the initial drops sequentially.
     *
     * @param initialDrops initial list of drops (e.g. from vanilla block loot)
     * @param edits list of edit actions to apply
     * @return unmodifiable list of final drops
     */
    public static List<DropEntry> applyEdits(List<DropEntry> initialDrops, List<DropEditAction> edits) {
        Objects.requireNonNull(initialDrops, "initialDrops must not be null");
        Objects.requireNonNull(edits, "edits must not be null");

        List<DropEntry> current = new ArrayList<>(initialDrops);

        for (DropEditAction edit : edits) {
            switch (edit.type()) {
                case REMOVE -> {
                    String target = edit.targetItemId();
                    current.removeIf(entry -> matches(entry.itemId(), target));
                }
                case MODIFY -> {
                    String target = edit.targetItemId();
                    DropEntry replacement = edit.newEntry();
                    for (int i = 0; i < current.size(); i++) {
                        if (matches(current.get(i).itemId(), target)) {
                            current.set(i, replacement);
                        }
                    }
                }
                case ADD -> {
                    current.add(edit.newEntry());
                }
                case CLEAR -> {
                    current.clear();
                }
            }
        }

        return Collections.unmodifiableList(current);
    }

    private static boolean matches(String itemId, String target) {
        if (itemId.equals(target)) {
            return true;
        }
        // Support short id matching if namespace is omitted (e.g. "cobblestone" matches "minecraft:cobblestone")
        if (!target.contains(":") && itemId.contains(":")) {
            String path = itemId.substring(itemId.indexOf(':') + 1);
            return path.equals(target);
        }
        return false;
    }
}
