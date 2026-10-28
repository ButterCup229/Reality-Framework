package com.reality.common.holder;

import com.reality.core.holder.AutoBindingDefinition;
import com.reality.core.holder.HolderType;
import com.reality.core.holder.VariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.Optional;

/**
 * Service managing in-memory variable holders and auto-binding definitions.
 * Pure Java service adhering to T18 (Gate 2.5).
 */
public class VariableHolderService {

    private final Map<String, VariableHolder> holders = new ConcurrentHashMap<>();
    private final List<AutoBindingDefinition> autoBindings = new CopyOnWriteArrayList<>();
    private final Function<VariableId, Optional<VariableDefinition>> definitionLookup;
    private final boolean rejectUnknownDefinitions;
    private final VariableHolder worldHolder;

    public VariableHolderService() {
        this(id -> Optional.empty(), false);
    }

    /**
     * The NeoForge adapter supplies the shared T01/T02 definition registry.
     * Tests and standalone pure-Java usage may deliberately choose the legacy
     * non-strict constructor above.
     */
    public VariableHolderService(
            Function<VariableId, Optional<VariableDefinition>> definitionLookup,
            boolean rejectUnknownDefinitions
    ) {
        this.definitionLookup = Objects.requireNonNull(definitionLookup, "definitionLookup must not be null");
        this.rejectUnknownDefinitions = rejectUnknownDefinitions;
        this.worldHolder = new DefinitionConstrainedVariableHolder(
                HolderType.WORLD, "world", definitionLookup, rejectUnknownDefinitions
        );
        holders.put("world", worldHolder);
    }

    public VariableHolder getWorldHolder() {
        return worldHolder;
    }

    public void registerAutoBinding(AutoBindingDefinition definition) {
        Objects.requireNonNull(definition, "definition must not be null");
        autoBindings.add(definition);
    }

    public List<AutoBindingDefinition> getAutoBindings() {
        return Collections.unmodifiableList(autoBindings);
    }

    /**
     * Gets or creates a VariableHolder for the given holder type and id,
     * applying any applicable auto-binding definitions if newly created.
     */
    public VariableHolder getOrCreateHolder(HolderType type, String holderId, List<String> tags) {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(holderId, "holderId must not be null");

        String key = makeKey(type, holderId);
        return holders.computeIfAbsent(key, k -> {
            VariableHolder holder = new DefinitionConstrainedVariableHolder(
                    type, holderId, definitionLookup, rejectUnknownDefinitions
            );
            applyAutoBindings(holder, tags);
            return holder;
        });
    }

    public VariableHolder registerHolder(VariableHolder holder, List<String> tags) {
        Objects.requireNonNull(holder, "holder must not be null");
        String key = makeKey(holder.type(), holder.holderId());
        applyAutoBindings(holder, tags);
        holders.put(key, holder);
        return holder;
    }

    public VariableHolder getHolder(HolderType type, String holderId) {
        return holders.get(makeKey(type, holderId));
    }

    /** Snapshot of currently materialised holders of one type, for bounded selectors. */
    public List<VariableHolder> getHolders(HolderType type) {
        Objects.requireNonNull(type, "type must not be null");
        return holders.values().stream()
                .filter(holder -> holder.type() == type)
                .toList();
    }

    public void removeHolder(HolderType type, String holderId) {
        holders.remove(makeKey(type, holderId));
    }

    public void applyAutoBindings(VariableHolder holder, List<String> tags) {
        List<String> safeTags = tags != null ? tags : List.of();
        for (AutoBindingDefinition binding : autoBindings) {
            if (binding.targetHolderType() == holder.type()) {
                boolean tagMatch = binding.filterTag().isEmpty() || safeTags.contains(binding.filterTag().get());
                if (tagMatch && !holder.has(binding.variableId())) {
                    holder.set(binding.variableId(), binding.defaultValue());
                }
            }
        }
    }

    private String makeKey(HolderType type, String id) {
        return type.name() + ":" + id;
    }
}
