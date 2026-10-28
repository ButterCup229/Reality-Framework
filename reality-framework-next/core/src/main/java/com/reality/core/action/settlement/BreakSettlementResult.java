package com.reality.core.action.settlement;

import com.reality.core.action.ActionDefinition;
import com.reality.core.action.drop.DropEntry;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Authoritative domain result of a block/object break settlement at the completion instant.
 */
public record BreakSettlementResult(
        boolean allowed,
        List<DropEntry> dropEntries,
        Optional<String> postBreakBlock,
        List<ActionDefinition> postBreakActions
) {

    public BreakSettlementResult {
        Objects.requireNonNull(dropEntries, "dropEntries must not be null");
        Objects.requireNonNull(postBreakBlock, "postBreakBlock must not be null");
        Objects.requireNonNull(postBreakActions, "postBreakActions must not be null");
        dropEntries = List.copyOf(dropEntries);
        postBreakActions = List.copyOf(postBreakActions);
    }

    public static BreakSettlementResult allow(List<DropEntry> drops) {
        return new BreakSettlementResult(true, drops, Optional.empty(), List.of());
    }

    public static BreakSettlementResult allow(List<DropEntry> drops, Optional<String> postBreakBlock, List<ActionDefinition> actions) {
        return new BreakSettlementResult(true, drops, postBreakBlock, actions);
    }

    public static BreakSettlementResult deny() {
        return new BreakSettlementResult(false, List.of(), Optional.empty(), List.of());
    }
}
