package com.reality.common.variable;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;

import java.util.Collection;
import java.util.Optional;

/**
 * Registry interface for variable definitions available in the runtime environment.
 */
public interface VariableRegistry {

    /**
     * Finds a variable definition by its ID.
     *
     * @param id the variable ID to search for
     * @return an Optional containing the definition if registered, empty otherwise
     */
    Optional<VariableDefinition> find(VariableId id);

    /**
     * Gets a variable definition by ID, throwing an IllegalArgumentException if not found.
     *
     * @param id the variable ID
     * @return the definition
     * @throws IllegalArgumentException if definition is not registered
     */
    default VariableDefinition getOrThrow(VariableId id) {
        return find(id).orElseThrow(() -> new IllegalArgumentException("Unknown variable definition: " + id));
    }

    /**
     * Checks whether a variable definition with the specified ID is registered.
     *
     * @param id the variable ID
     * @return true if registered, false otherwise
     */
    boolean contains(VariableId id);

    /**
     * Registers a new or updated variable definition.
     *
     * @param definition the definition to register
     */
    void register(VariableDefinition definition);

    /**
     * Returns an unmodifiable collection of all currently registered definitions.
     *
     * @return all definitions
     */
    Collection<VariableDefinition> all();
}
