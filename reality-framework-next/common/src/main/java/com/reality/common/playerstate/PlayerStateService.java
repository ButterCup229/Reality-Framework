package com.reality.common.playerstate;

import com.reality.common.storage.PlayerStateStorage;
import com.reality.common.storage.PlayerStateStorageException;
import com.reality.common.variable.DefaultVariableRegistry;
import com.reality.common.variable.VariableRegistry;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Service managing in-memory player variable states and coordinating persistence.
 * <p>
 * <b>Concurrency & Thread Execution Context:</b>
 * <ul>
 *   <li>In NeoForge / Minecraft, state mutations ({@code set}, {@code add}) and lifecycle hooks
 *       (player join, player leave, world save) are executed authoritatively on the <b>Server Thread</b>.</li>
 *   <li>The internal cache uses {@link ConcurrentHashMap} to ensure thread-safe non-blocking reads
 *       during background diagnostics, queries, or status reporting.</li>
 *   <li>No heavy global locks are introduced that would disguise or disrupt main server loop semantics.</li>
 * </ul>
 */
public class PlayerStateService {

    private final PlayerStateStorage storage;
    private final VariableRegistry registry;
    private final Map<UUID, PlayerVariableState> activeStates = new ConcurrentHashMap<>();

    public PlayerStateService(PlayerStateStorage storage) {
        this(storage, new DefaultVariableRegistry());
    }

    public PlayerStateService(PlayerStateStorage storage, VariableRegistry registry) {
        this.storage = Objects.requireNonNull(storage, "storage must not be null");
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
    }

    /**
     * Gets the active variable state for a player, loading it from persistent storage
     * or creating a new instance if no previous record exists.
     *
     * @param playerId the player UUID
     * @return the active PlayerVariableState
     * @throws PlayerStateStorageException if loading fails due to corrupted data
     */
    public PlayerVariableState getOrCreate(UUID playerId) throws PlayerStateStorageException {
        Objects.requireNonNull(playerId, "playerId must not be null");
        PlayerVariableState existing = activeStates.get(playerId);
        if (existing != null) {
            return existing;
        }

        PlayerVariableState loaded = storage.load(playerId, registry);
        PlayerVariableState active = activeStates.putIfAbsent(playerId, loaded);
        return active != null ? active : loaded;
    }

    /**
     * Retrieves the cached variable state for an active player, if currently loaded.
     *
     * @param playerId the player UUID
     * @return Optional containing the state if active
     */
    public Optional<PlayerVariableState> get(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId must not be null");
        return Optional.ofNullable(activeStates.get(playerId));
    }

    /**
     * Persists the variable state of a specific player if it is active and dirty.
     *
     * @param playerId the player UUID
     * @throws PlayerStateStorageException if saving fails
     */
    public void save(UUID playerId) throws PlayerStateStorageException {
        Objects.requireNonNull(playerId, "playerId must not be null");
        PlayerVariableState state = activeStates.get(playerId);
        if (state != null && state.isDirty()) {
            storage.save(state);
        }
    }

    /**
     * Persists all currently active and dirty player states to disk.
     * Typically invoked during world save events.
     *
     * @throws PlayerStateStorageException if any save fails
     */
    public void saveAll() throws PlayerStateStorageException {
        for (PlayerVariableState state : activeStates.values()) {
            if (state.isDirty()) {
                storage.save(state);
            }
        }
    }

    /**
     * Saves the player's state if dirty, and then removes it from active memory.
     * Invoked when a player logs out.
     *
     * @param playerId the player UUID
     * @throws PlayerStateStorageException if saving fails
     */
    public void unload(UUID playerId) throws PlayerStateStorageException {
        Objects.requireNonNull(playerId, "playerId must not be null");
        save(playerId);
        activeStates.remove(playerId);
    }

    /**
     * Saves all active dirty states and flushes the entire in-memory cache.
     * Invoked during server shutdown.
     *
     * @throws PlayerStateStorageException if saving fails
     */
    public void unloadAll() throws PlayerStateStorageException {
        saveAll();
        activeStates.clear();
    }

    /**
     * Returns an unmodifiable set of all player UUIDs currently held in memory.
     */
    public Set<UUID> getActivePlayerIds() {
        return Collections.unmodifiableSet(activeStates.keySet());
    }

    /**
     * Returns an unmodifiable collection of all active states.
     */
    public Collection<PlayerVariableState> getActiveStates() {
        return Collections.unmodifiableCollection(activeStates.values());
    }

    public boolean removeVariable(UUID playerId, com.reality.core.id.VariableId id) throws PlayerStateStorageException {
        PlayerVariableState state = getOrCreate(playerId);
        boolean removed = state.remove(id);
        if (removed) {
            save(playerId);
        }
        return removed;
    }

    public boolean hasVariable(UUID playerId, com.reality.core.id.VariableId id) throws PlayerStateStorageException {
        PlayerVariableState state = getOrCreate(playerId);
        return state.has(id);
    }

    public PlayerStateStorage getStorage() {
        return storage;
    }

    public VariableRegistry getRegistry() {
        return registry;
    }
}
