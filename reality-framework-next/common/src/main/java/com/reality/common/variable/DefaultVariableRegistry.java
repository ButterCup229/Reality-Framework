package com.reality.common.variable;

import com.reality.core.id.VariableId;
import com.reality.core.variable.DefaultVariables;
import com.reality.core.variable.VariableDefinition;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Default thread-safe implementation of {@link VariableRegistry}.
 * Starts empty. Example definitions are opt-in for explicit demos and tests only.
 */
public class DefaultVariableRegistry implements VariableRegistry {

    private final Map<VariableId, VariableDefinition> definitions = new ConcurrentHashMap<>();

    public DefaultVariableRegistry() {
        this(false);
    }

    public DefaultVariableRegistry(boolean loadDefaultSeeds) {
        if (loadDefaultSeeds) {
            for (VariableDefinition seed : DefaultVariables.getDefaultSeeds().values()) {
                register(seed);
            }
        }
    }

    private static final VariableDefinition DEFAULT_KILL_COUNT = new VariableDefinition(
            VariableId.of("reality", "kill_count"),
            "Kill Count",
            com.reality.core.variable.VariableType.INT,
            0.0,
            1_000_000.0,
            0.0,
            "Tracked entity kills."
    );

    @Override
    public Optional<VariableDefinition> find(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        VariableDefinition def = definitions.get(id);
        if (def == null && "reality".equals(id.namespace()) && "sanity".equals(id.path())) {
            return Optional.ofNullable(definitions.get(DefaultVariables.SAN_ID));
        }
        if (def == null && "reality".equals(id.namespace()) && "kill_count".equals(id.path())) {
            return Optional.of(DEFAULT_KILL_COUNT);
        }
        return Optional.ofNullable(def);
    }

    @Override
    public boolean contains(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        if (definitions.containsKey(id)) return true;
        if ("reality".equals(id.namespace()) && "kill_count".equals(id.path())) return true;
        return "reality".equals(id.namespace()) && "sanity".equals(id.path()) && definitions.containsKey(DefaultVariables.SAN_ID);
    }

    @Override
    public void register(VariableDefinition definition) {
        Objects.requireNonNull(definition, "definition must not be null");
        definitions.put(definition.id(), definition);
    }

    @Override
    public Collection<VariableDefinition> all() {
        return Collections.unmodifiableCollection(definitions.values());
    }
}
