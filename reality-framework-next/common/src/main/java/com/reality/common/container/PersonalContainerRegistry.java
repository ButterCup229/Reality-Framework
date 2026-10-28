package com.reality.common.container;

import com.reality.core.container.ContainerId;
import com.reality.core.container.ContainerLocation;
import com.reality.core.container.PersonalContainerDefinition;

import java.util.Collection;
import java.util.Optional;

/**
 * Registry interface for personal container definitions.
 */
public interface PersonalContainerRegistry {

    void register(PersonalContainerDefinition definition);

    boolean unregister(ContainerId id);

    Optional<PersonalContainerDefinition> get(ContainerId id);

    boolean has(ContainerId id);

    Collection<PersonalContainerDefinition> getAll();

    Optional<PersonalContainerDefinition> findByLocation(String dimension, int x, int y, int z);

    default Optional<PersonalContainerDefinition> findByLocation(ContainerLocation location) {
        if (location == null) return Optional.empty();
        return findByLocation(location.dimension(), location.x(), location.y(), location.z());
    }

    void clear();
}
