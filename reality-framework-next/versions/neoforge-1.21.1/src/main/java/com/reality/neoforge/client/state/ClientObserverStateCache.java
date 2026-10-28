package com.reality.neoforge.client.state;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Local client-side read-only cache of the player's variable state.
 * <p>
 * Guarantees:
 * <ul>
 *   <li>Server authoritative: local client code cannot arbitrarily alter values; state is strictly updated from server packets.</li>
 *   <li>Observer calculations (HUD, future Reality resolution, etc.) query this cache for local player variables.</li>
 *   <li>Uninitialized variables fall back to definition's {@code defaultValue()}.</li>
 *   <li>Cleared cleanly on disconnection or level unload to avoid cross-world state leakage.</li>
 * </ul>
 */
public class ClientObserverStateCache {

    private static final ClientObserverStateCache INSTANCE = new ClientObserverStateCache();

    private final Map<VariableId, Double> variables = new ConcurrentHashMap<>();
    private volatile UUID observedPlayerId = null;

    public static ClientObserverStateCache getInstance() {
        return INSTANCE;
    }

    public UUID getObservedPlayerId() {
        return observedPlayerId;
    }

    /**
     * Reads a variable's value from the local cache. If the variable is not present in the cache,
     * the definition's default value is returned.
     *
     * @param definition the variable definition
     * @return current cached value or default
     */
    public double get(VariableDefinition definition) {
        Objects.requireNonNull(definition, "definition must not be null");
        Double val = variables.get(definition.id());
        return val != null ? val : definition.defaultValue();
    }

    /**
     * Reads a raw stored value without requiring a definition.
     *
     * @param id the variable ID
     * @return OptionalDouble containing the value if present
     */
    public OptionalDouble getRaw(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        Double val = variables.get(id);
        return val != null ? OptionalDouble.of(val) : OptionalDouble.empty();
    }

    /**
     * Returns an unmodifiable defensive snapshot of all currently cached variables.
     */
    public Map<VariableId, Double> getSnapshot() {
        return Collections.unmodifiableMap(new HashMap<>(variables));
    }

    /**
     * Applies a complete initial state snapshot received from the server.
     *
     * @param localPlayerId  UUID supplied by the receiving client connection context
     * @param targetPlayerId target player UUID
     * @param newVariables   map of variables and values
     * @return true only when the packet is addressed to this client
     */
    @FunctionalInterface
    public interface VariableChangeListener {
        void onVariableChanged(VariableId variableId, double oldValue, double newValue);
    }

    private final java.util.List<VariableChangeListener> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    public void addListener(VariableChangeListener listener) {
        if (listener != null) listeners.add(listener);
    }

    public void removeListener(VariableChangeListener listener) {
        listeners.remove(listener);
    }

    public synchronized boolean applySnapshot(
            UUID localPlayerId,
            UUID targetPlayerId,
            Map<VariableId, Double> newVariables
    ) {
        Objects.requireNonNull(localPlayerId, "localPlayerId must not be null");
        Objects.requireNonNull(targetPlayerId, "targetPlayerId must not be null");
        if (!localPlayerId.equals(targetPlayerId)) {
            return false;
        }

        Map<VariableId, Double> oldSnapshot = new HashMap<>(this.variables);
        Map<VariableId, Double> validated = validateSnapshot(newVariables);
        this.observedPlayerId = localPlayerId;
        this.variables.clear();
        this.variables.putAll(validated);

        java.util.Set<VariableId> changedIds = new java.util.HashSet<>(oldSnapshot.keySet());
        changedIds.addAll(validated.keySet());
        for (VariableId id : changedIds) {
            Double old = oldSnapshot.get(id);
            Double next = validated.get(id);
            if (!Objects.equals(old, next)) {
                for (VariableChangeListener l : listeners) {
                    try {
                        l.onVariableChanged(id, old == null ? 0.0 : old, next == null ? 0.0 : next);
                    } catch (Exception ignored) {}
                }
            }
        }

        return true;
    }

    /**
     * Applies an incremental single-variable update received from the server.
     *
     * @param localPlayerId  UUID supplied by the receiving client connection context
     * @param targetPlayerId target player UUID
     * @param variableId     variable ID
     * @param value          new clamped value
     * @return true only when the packet is addressed to this client
     */
    public synchronized boolean applyUpdate(
            UUID localPlayerId,
            UUID targetPlayerId,
            VariableId variableId,
            double value
    ) {
        Objects.requireNonNull(localPlayerId, "localPlayerId must not be null");
        Objects.requireNonNull(targetPlayerId, "targetPlayerId must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Client cache value must be finite");
        }
        if (!localPlayerId.equals(targetPlayerId)) {
            return false;
        }
        this.observedPlayerId = localPlayerId;
        Double oldVal = this.variables.put(variableId, value);
        double previous = oldVal != null ? oldVal : 0.0;

        if (oldVal == null || Double.compare(previous, value) != 0) {
            for (VariableChangeListener l : listeners) {
                try {
                    l.onVariableChanged(variableId, previous, value);
                } catch (Exception ignored) {}
            }
        }

        return true;
    }

    /**
     * Resets the cache upon disconnect or world change.
     */
    public synchronized boolean applyRemoval(UUID localPlayerId,UUID targetPlayerId,VariableId id){
        Objects.requireNonNull(localPlayerId);Objects.requireNonNull(targetPlayerId);Objects.requireNonNull(id);if(!localPlayerId.equals(targetPlayerId))return false;
        var previous=variables.remove(id);if(previous!=null)for(var listener:listeners)try{listener.onVariableChanged(id,previous,0);}catch(Exception ignored){}return true;
    }

    public synchronized void clear() {
        this.variables.clear();
        this.observedPlayerId = null;
    }

    private static Map<VariableId, Double> validateSnapshot(Map<VariableId, Double> newVariables) {
        Objects.requireNonNull(newVariables, "newVariables must not be null");
        Map<VariableId, Double> validated = new HashMap<>();
        for (Map.Entry<VariableId, Double> entry : newVariables.entrySet()) {
            VariableId id = Objects.requireNonNull(entry.getKey(), "snapshot variable ID must not be null");
            Double value = Objects.requireNonNull(entry.getValue(), "snapshot variable value must not be null");
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("Client snapshot value must be finite: " + id);
            }
            validated.put(id, value);
        }
        return validated;
    }
}
