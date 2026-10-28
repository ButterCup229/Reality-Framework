package com.reality.core.action.drop;

import com.reality.core.rule.action.RuleAction;

import java.util.Objects;
import java.util.Optional;

/**
 * Domain action representing a direct edit to a drop list.
 * Can be used standalone or as part of a rule's action set.
 */
public record DropEditAction(
        DropEditType type,
        String targetItemId,
        DropEntry newEntry
) implements RuleAction {

    public DropEditAction {
        Objects.requireNonNull(type, "type must not be null");
        if (type == DropEditType.REMOVE || type == DropEditType.MODIFY) {
            Objects.requireNonNull(targetItemId, "targetItemId must not be null for REMOVE or MODIFY");
            if (targetItemId.isBlank()) {
                throw new IllegalArgumentException("targetItemId must not be blank");
            }
        }
        if (type == DropEditType.ADD || type == DropEditType.MODIFY) {
            Objects.requireNonNull(newEntry, "newEntry must not be null for ADD or MODIFY");
        }
    }

    public static DropEditAction remove(String targetItemId) {
        return new DropEditAction(DropEditType.REMOVE, targetItemId, null);
    }

    public static DropEditAction add(String itemId, int count) {
        return new DropEditAction(DropEditType.ADD, null, new DropEntry(itemId, count));
    }

    public static DropEditAction modify(String targetItemId, int newCount) {
        return new DropEditAction(DropEditType.MODIFY, targetItemId, new DropEntry(targetItemId, newCount));
    }

    public static DropEditAction modify(String targetItemId, String newItemId, int newCount) {
        return new DropEditAction(DropEditType.MODIFY, targetItemId, new DropEntry(newItemId, newCount));
    }

    public static DropEditAction clear() {
        return new DropEditAction(DropEditType.CLEAR, null, null);
    }

    public Optional<String> getTargetItemId() {
        return Optional.ofNullable(targetItemId);
    }

    public Optional<DropEntry> getNewEntry() {
        return Optional.ofNullable(newEntry);
    }
}
