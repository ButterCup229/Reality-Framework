package com.reality.core.action.settlement;

import com.reality.core.action.ActionDefinition;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Authoritative domain result of a block/item placement settlement at the execution instant.
 */
public record PlaceSettlementResult(
        boolean allowed,
        Optional<String> placedBlock,
        int consumeCount,
        List<ActionDefinition> postPlaceActions
) {

    public PlaceSettlementResult {
        Objects.requireNonNull(placedBlock, "placedBlock must not be null");
        Objects.requireNonNull(postPlaceActions, "postPlaceActions must not be null");
        if (consumeCount < 0) {
            throw new IllegalArgumentException("consumeCount must not be negative: " + consumeCount);
        }
        postPlaceActions = List.copyOf(postPlaceActions);
    }

    public static PlaceSettlementResult allow(Optional<String> placedBlock, int consumeCount) {
        return new PlaceSettlementResult(true, placedBlock, consumeCount, List.of());
    }

    public static PlaceSettlementResult allow(Optional<String> placedBlock, int consumeCount, List<ActionDefinition> actions) {
        return new PlaceSettlementResult(true, placedBlock, consumeCount, actions);
    }

    public static PlaceSettlementResult deny() {
        return new PlaceSettlementResult(false, Optional.empty(), 0, List.of());
    }
}
