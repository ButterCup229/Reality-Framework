package com.reality.common.container;

import com.reality.core.container.ContainerId;
import com.reality.core.container.PersonalContainerDefinition;
import com.reality.core.container.PersonalInventoryState;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence abstraction for personal container definitions and per-player inventory states.
 */
public interface PersonalContainerStorage {

    void saveDefinitions(Collection<PersonalContainerDefinition> definitions) throws IOException;

    List<PersonalContainerDefinition> loadDefinitions() throws IOException;

    void savePlayerInventory(PersonalInventoryState state) throws IOException;

    Optional<PersonalInventoryState> loadPlayerInventory(ContainerId containerId, UUID playerId, int slotCount) throws IOException;

    boolean deletePlayerInventory(ContainerId containerId, UUID playerId) throws IOException;

    List<PersonalInventoryState> loadAllInventories(ContainerId containerId) throws IOException;

    void deleteContainer(ContainerId containerId) throws IOException;
}
