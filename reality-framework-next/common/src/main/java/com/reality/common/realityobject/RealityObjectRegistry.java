package com.reality.common.realityobject;

import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;

import java.util.Collection;
import java.util.Optional;

/**
 * Registry interface managing registered Reality Object definitions.
 */
public interface RealityObjectRegistry {

    /**
     * Registers a Reality Object definition.
     */
    void register(RealityObjectDefinition definition);

    /**
     * Finds a definition by identifier.
     */
    Optional<RealityObjectDefinition> find(RealityObjectId id);

    /**
     * Returns all registered definitions.
     */
    Collection<RealityObjectDefinition> all();

    /**
     * Returns true if a definition with the given id exists.
     */
    boolean has(RealityObjectId id);

    /**
     * Unregisters a definition by id.
     * @return true if an existing definition was removed.
     */
    boolean unregister(RealityObjectId id);

    /**
     * Clears all registered definitions.
     */
    void clear();
}
