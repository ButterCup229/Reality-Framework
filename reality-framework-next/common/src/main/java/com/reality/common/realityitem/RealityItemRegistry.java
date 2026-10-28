package com.reality.common.realityitem;

import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.core.realityitem.RealityItemId;

import java.util.Collection;
import java.util.Optional;

/**
 * Registry managing Reality Item definitions.
 */
public interface RealityItemRegistry {

    void register(RealityItemDefinition definition);

    Optional<RealityItemDefinition> find(RealityItemId id);

    Collection<RealityItemDefinition> all();

    boolean has(RealityItemId id);

    default void clear() {}

    default void resetToDefaultSeeds() {}

    default void registerAll(Collection<RealityItemDefinition> definitions) {
        if (definitions != null) {
            for (RealityItemDefinition def : definitions) {
                register(def);
            }
        }
    }
}
