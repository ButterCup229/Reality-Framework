package com.reality.common.network.model;

import com.reality.core.id.VariableId;
import com.reality.core.metadata.RealityVersions;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure data model representing a full snapshot of a player's variable state.
 * Dispatched from server to client upon player connection or world synchronization.
 */
public record PlayerVariableSnapshotModel(
        int protocolVersion,
        UUID playerId,
        Map<VariableId, Double> variables
) {
    public static final int MAX_VARIABLES_PER_SNAPSHOT = 1_024;
    public static final int MAX_VARIABLE_ID_LENGTH = 128;

    public PlayerVariableSnapshotModel {
        Objects.requireNonNull(playerId, "playerId must not be null");
        if (variables == null) {
            variables = Map.of();
        } else {
            if (variables.size() > MAX_VARIABLES_PER_SNAPSHOT) {
                throw new IllegalArgumentException("Snapshot has too many variables: " + variables.size());
            }
            Map<VariableId, Double> defensive = new HashMap<>();
            for (Map.Entry<VariableId, Double> entry : variables.entrySet()) {
                Objects.requireNonNull(entry.getKey(), "VariableId must not be null");
                if (entry.getKey().asString().length() > MAX_VARIABLE_ID_LENGTH) {
                    throw new IllegalArgumentException("Variable ID exceeds protocol length limit: " + entry.getKey());
                }
                double val = entry.getValue();
                if (!Double.isFinite(val)) {
                    throw new IllegalArgumentException("Variable value must be finite: " + val);
                }
                defensive.put(entry.getKey(), val);
            }
            variables = Collections.unmodifiableMap(defensive);
        }
    }

    public static PlayerVariableSnapshotModel of(UUID playerId, Map<VariableId, Double> variables) {
        return new PlayerVariableSnapshotModel(RealityVersions.PROTOCOL_VERSION, playerId, variables);
    }
}
