package com.reality.common.holder;

import com.reality.core.holder.HolderType;
import com.reality.core.holder.SimpleVariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Sparse holder storage with the same T01 normalisation and bounds as PLAYER.
 * The definition lookup remains a tiny platform-supplied function, keeping the
 * common holder implementation free of Minecraft and NeoForge imports.
 */
public final class DefinitionConstrainedVariableHolder extends SimpleVariableHolder {

    private final Function<VariableId, Optional<VariableDefinition>> definitionLookup;
    private final boolean rejectUnknownDefinitions;

    public DefinitionConstrainedVariableHolder(
            HolderType type,
            String holderId,
            Function<VariableId, Optional<VariableDefinition>> definitionLookup,
            boolean rejectUnknownDefinitions
    ) {
        super(type, holderId);
        this.definitionLookup = Objects.requireNonNull(definitionLookup, "definitionLookup must not be null");
        this.rejectUnknownDefinitions = rejectUnknownDefinitions;
    }

    @Override
    public double set(VariableId id, double value) {
        VariableDefinition definition = definitionFor(id);
        return super.set(id, definition == null ? value : definition.set(value));
    }

    @Override
    public double add(VariableId id, double delta) {
        VariableDefinition definition = definitionFor(id);
        if (definition == null) {
            return super.add(id, delta);
        }
        return super.set(id, definition.add(getRaw(id).orElse(0), delta));
    }

    @Override
    public void reset(VariableId id) {
        VariableDefinition definition = definitionFor(id);
        if (definition == null) {
            super.reset(id);
        } else {
            // Reset is a real variable action: preserve sparse storage while
            // restoring the definition's declared default rather than an
            // unrelated hard-coded zero.
            super.set(id, definition.defaultValue());
        }
    }

    private VariableDefinition definitionFor(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        Optional<VariableDefinition> definition = definitionLookup.apply(id);
        if (definition.isPresent()) {
            definition.get().domain().require(type());
            return definition.get();
        }
        if (rejectUnknownDefinitions) {
            throw new IllegalArgumentException("No registered variable definition for " + id);
        }
        return null;
    }
}
