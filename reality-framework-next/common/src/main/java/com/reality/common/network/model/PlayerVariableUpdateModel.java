package com.reality.common.network.model;

import com.reality.core.id.VariableId;
import com.reality.core.metadata.RealityVersions;

import java.util.Objects;
import java.util.UUID;

/**
 * Pure data model representing an incremental update of a single variable.
 * Dispatched from server to client when an active player's variable changes.
 */
public record PlayerVariableUpdateModel(
        int protocolVersion,
        UUID playerId,
        VariableId variableId,
        double value, boolean removed
) {
    public PlayerVariableUpdateModel(int protocolVersion,UUID playerId,VariableId variableId,double value){this(protocolVersion,playerId,variableId,value,false);}
    public static PlayerVariableUpdateModel removal(UUID playerId,VariableId id){return new PlayerVariableUpdateModel(RealityVersions.PROTOCOL_VERSION,playerId,id,0,true);}
    public PlayerVariableUpdateModel {
        Objects.requireNonNull(playerId, "playerId must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");
        if (variableId.asString().length() > PlayerVariableSnapshotModel.MAX_VARIABLE_ID_LENGTH) {
            throw new IllegalArgumentException("Variable ID exceeds protocol length limit: " + variableId);
        }
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Variable update value must be finite: " + value);
        }
    }

    public static PlayerVariableUpdateModel of(UUID playerId, VariableId variableId, double value) {
        return new PlayerVariableUpdateModel(RealityVersions.PROTOCOL_VERSION, playerId, variableId, value);
    }
}
