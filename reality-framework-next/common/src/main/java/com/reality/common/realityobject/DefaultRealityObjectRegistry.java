package com.reality.common.realityobject;

import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe default in-memory implementation of {@link RealityObjectRegistry}.
 */
public class DefaultRealityObjectRegistry implements RealityObjectRegistry {

    private final Map<RealityObjectId, RealityObjectDefinition> definitions = new ConcurrentHashMap<>();

    @Override
    public void register(RealityObjectDefinition definition) {
        Objects.requireNonNull(definition, "definition must not be null");
        definitions.put(definition.id(), definition);
    }

    @Override
    public Optional<RealityObjectDefinition> find(RealityObjectId id) {
        Objects.requireNonNull(id, "id must not be null");
        return Optional.ofNullable(definitions.get(id));
    }

    @Override
    public Collection<RealityObjectDefinition> all() {
        return Collections.unmodifiableCollection(definitions.values());
    }

    @Override
    public boolean has(RealityObjectId id) {
        Objects.requireNonNull(id, "id must not be null");
        return definitions.containsKey(id);
    }

    @Override
    public boolean unregister(RealityObjectId id) {
        Objects.requireNonNull(id, "id must not be null");
        return definitions.remove(id) != null;
    }

    @Override
    public void clear() {
        definitions.clear();
    }
}
