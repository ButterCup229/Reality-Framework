package com.reality.neoforge.client.state;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Client-side read-only catalog of variable definitions synced from the authoritative server.
 * Ensures the client UI always displays verified server definitions.
 */
public class ClientVariableDefinitionCache {

    private static final ClientVariableDefinitionCache INSTANCE = new ClientVariableDefinitionCache();

    private final Map<VariableId, VariableDefinition> definitions = new ConcurrentHashMap<>();
    private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();

    public static ClientVariableDefinitionCache getInstance() {
        return INSTANCE;
    }

    public ClientVariableDefinitionCache() {
        resetToDefaults();
    }

    public Collection<VariableDefinition> all() {
        return Collections.unmodifiableCollection(new ArrayList<>(definitions.values()));
    }

    public Optional<VariableDefinition> find(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        return Optional.ofNullable(definitions.get(id));
    }

    public boolean contains(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        return definitions.containsKey(id);
    }

    /**
     * Replaces current definitions with the synced collection from server.
     */
    public synchronized void setDefinitions(Collection<VariableDefinition> newDefinitions) {
        Objects.requireNonNull(newDefinitions, "newDefinitions must not be null");
        definitions.clear();
        for (VariableDefinition def : newDefinitions) {
            definitions.put(def.id(), def);
        }
        notifyListeners();
    }

    /**
     * Clears the catalog. Only authoritative server definitions may populate it.
     */
    public synchronized void resetToDefaults() {
        definitions.clear();
        notifyListeners();
    }

    public void addListener(Runnable listener) {
        if (listener != null) {
            changeListeners.add(listener);
        }
    }

    public void removeListener(Runnable listener) {
        if (listener != null) {
            changeListeners.remove(listener);
        }
    }

    private void notifyListeners() {
        for (Runnable listener : changeListeners) {
            try {
                listener.run();
            } catch (Exception e) {
                // Ignore listener exception to avoid crashing network thread
            }
        }
    }
}
