package com.reality.common.container;

import com.reality.core.container.ContainerId;
import com.reality.core.container.PersonalContainerDefinition;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory implementation of {@link PersonalContainerRegistry}.
 */
public class DefaultPersonalContainerRegistry implements PersonalContainerRegistry {

    private final Map<ContainerId, PersonalContainerDefinition> definitions = new ConcurrentHashMap<>();
    private final Map<String, ContainerId> locationIndex = new ConcurrentHashMap<>();

    @Override
    public void register(PersonalContainerDefinition definition) {
        Objects.requireNonNull(definition, "definition must not be null");
        PersonalContainerDefinition previous = definitions.put(definition.id(), definition);
        if (previous != null && previous.location().isPresent()) {
            locationIndex.remove(previous.location().get().asKey());
        }
        definition.location().ifPresent(loc -> locationIndex.put(loc.asKey(), definition.id()));
    }

    @Override
    public boolean unregister(ContainerId id) {
        Objects.requireNonNull(id, "id must not be null");
        PersonalContainerDefinition removed = definitions.remove(id);
        if (removed != null) {
            removed.location().ifPresent(loc -> locationIndex.remove(loc.asKey()));
            return true;
        }
        return false;
    }

    @Override
    public Optional<PersonalContainerDefinition> get(ContainerId id) {
        if (id == null) return Optional.empty();
        return Optional.ofNullable(definitions.get(id));
    }

    @Override
    public boolean has(ContainerId id) {
        if (id == null) return false;
        return definitions.containsKey(id);
    }

    @Override
    public Collection<PersonalContainerDefinition> getAll() {
        return Collections.unmodifiableCollection(definitions.values());
    }

    @Override
    public Optional<PersonalContainerDefinition> findByLocation(String dimension, int x, int y, int z) {
        if (dimension == null) return Optional.empty();
        String key = dimension + ":" + x + "," + y + "," + z;
        ContainerId id = locationIndex.get(key);
        if (id == null) return Optional.empty();
        return get(id);
    }

    @Override
    public void clear() {
        definitions.clear();
        locationIndex.clear();
    }
}
