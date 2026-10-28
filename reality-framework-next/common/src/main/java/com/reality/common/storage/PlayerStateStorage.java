package com.reality.common.storage;

import com.reality.common.playerstate.PlayerVariableState;
import com.reality.common.variable.VariableRegistry;

import java.nio.file.Path;
import java.util.UUID;

/**
 * Contract for persisting and retrieving {@link PlayerVariableState} instances.
 */
public interface PlayerStateStorage {

    /**
     * Loads the variable state for the given player UUID.
     *
     * @param playerId the UUID of the player
     * @param registry the registry of known variable definitions
     * @return the loaded state, or a fresh state if no save exists yet
     * @throws PlayerStateStorageException if reading fails due to corruption or version mismatches
     */
    PlayerVariableState load(UUID playerId, VariableRegistry registry) throws PlayerStateStorageException;

    /**
     * Persists the given player state.
     *
     * @param state the state to save
     * @throws PlayerStateStorageException if the write fails
     */
    void save(PlayerVariableState state) throws PlayerStateStorageException;

    /**
     * Checks whether saved data exists for the given player.
     *
     * @param playerId the player UUID
     * @return true if save file exists
     */
    boolean exists(UUID playerId);

    /**
     * Resolves the underlying path for the player's save file.
     *
     * @param playerId the player UUID
     * @return path to the save file
     */
    Path resolvePlayerPath(UUID playerId);
}
