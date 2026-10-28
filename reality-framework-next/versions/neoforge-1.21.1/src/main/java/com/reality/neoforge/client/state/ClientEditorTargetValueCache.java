package com.reality.neoforge.client.state;

import com.reality.core.id.VariableId;

import java.util.Objects;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Short-lived editor-only responses for creator-selected online players. This
 * is not an observer cache and never authorizes or persists a value locally.
 */
public final class ClientEditorTargetValueCache {

    private static final ClientEditorTargetValueCache INSTANCE = new ClientEditorTargetValueCache();

    private final ConcurrentMap<Key, Double> values = new ConcurrentHashMap<>();

    private ClientEditorTargetValueCache() {
    }

    public static ClientEditorTargetValueCache getInstance() {
        return INSTANCE;
    }

    public void put(UUID playerId, VariableId variableId, double value) {
        Objects.requireNonNull(playerId, "playerId must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Editor value must be finite");
        }
        values.put(new Key(playerId, variableId), value);
    }

    public OptionalDouble find(UUID playerId, VariableId variableId) {
        Objects.requireNonNull(playerId, "playerId must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");
        Double value = values.get(new Key(playerId, variableId));
        return value == null ? OptionalDouble.empty() : OptionalDouble.of(value);
    }

    public void clear() {
        values.clear();
    }

    private record Key(UUID playerId, VariableId variableId) {
    }
}
