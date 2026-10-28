package com.reality.common.container;

import com.reality.core.container.ContainerId;
import com.reality.core.container.PersonalContainerDefinition;
import com.reality.core.container.PersonalInventoryState;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * High-level coordinator managing personal container registration, persistence,
 * in-memory caching, and multi-player concurrency isolation.
 */
public class PersonalContainerManager {

    private final PersonalContainerRegistry registry;
    private final PersonalContainerStorage storage;
    private final Map<String, PersonalInventoryState> inventoryCache = new ConcurrentHashMap<>();
    private final Map<String, Object> lockMap = new ConcurrentHashMap<>();

    public PersonalContainerManager(PersonalContainerRegistry registry, PersonalContainerStorage storage) {
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
        this.storage = Objects.requireNonNull(storage, "storage must not be null");
    }

    public PersonalContainerRegistry getRegistry() {
        return registry;
    }

    public PersonalContainerStorage getStorage() {
        return storage;
    }
    public boolean isCurrentState(PersonalInventoryState state) {
        return inventoryCache.get(cacheKey(state.getContainerId(), state.getPlayerId())) == state;
    }

    /**
     * Initializes registry from storage.
     */
    public void initialize() throws IOException {
        Collection<PersonalContainerDefinition> definitions = storage.loadDefinitions();
        for (PersonalContainerDefinition def : definitions) {
            registry.register(def);
        }
    }

    /**
     * Persists all definitions in the registry.
     */
    public void saveDefinitions() throws IOException {
        storage.saveDefinitions(registry.getAll());
    }

    /**
     * Retrieves or loads an isolated inventory state for the specified player and container.
     * If none exists on disk, creates a new empty state.
     */
    public PersonalInventoryState getOrCreateInventory(ContainerId containerId, UUID playerId, int slotCount) {
        return getOrCreateInventory(containerId,playerId,slotCount,null);
    }

    /** Seed only a genuinely new inventory, never an existing empty one. The first seed is
     * durable before it can be opened; a failed read/write cannot turn into fresh loot. */
    public PersonalInventoryState getOrCreateInventory(ContainerId containerId, UUID playerId, int slotCount,
            java.util.function.Supplier<Map<Integer,com.reality.core.container.ContainerItem>> initializer) {
        Objects.requireNonNull(containerId, "containerId must not be null");
        Objects.requireNonNull(playerId, "playerId must not be null");

        String cacheKey = cacheKey(containerId, playerId);
        Object lock = getLock(cacheKey);

        synchronized (lock) {
            PersonalInventoryState cached = inventoryCache.get(cacheKey);
            if (cached != null) {
                if (cached.getSlotCount() != slotCount) {
                    requireSafeResize(cached, slotCount);
                    PersonalInventoryState resized = new PersonalInventoryState(
                            containerId, playerId, slotCount, cached.getItems(), cached.getLastModified()
                    );
                    inventoryCache.put(cacheKey, resized);
                    return resized;
                }
                return cached;
            }

            try {
                Optional<PersonalInventoryState> loaded = storage.loadPlayerInventory(containerId, playerId, slotCount);
                if (loaded.isPresent()) {
                    PersonalInventoryState state = loaded.get();
                    if (state.getSlotCount() != slotCount) {
                        requireSafeResize(state, slotCount);
                        state = new PersonalInventoryState(containerId, playerId, slotCount, state.getItems(), state.getLastModified());
                    }
                    inventoryCache.put(cacheKey, state);
                    return state;
                }
            } catch (IOException e) {
                throw new UncheckedIOException("个人容器读取失败，已阻止打开以保护原数据: " + containerId, e);
            }

            PersonalInventoryState newState = new PersonalInventoryState(containerId, playerId, slotCount);
            if(initializer!=null){
                var items=Objects.requireNonNull(initializer.get(),"initial inventory must not be null");
                // setItem validates every slot; invalid seeds must not be silently truncated.
                items.forEach((slot,item)->newState.setItem(slot,Objects.requireNonNull(item,"initial item must not be null")));
                try{storage.savePlayerInventory(newState);}
                catch(IOException error){throw new UncheckedIOException("初始库存保存失败，已阻止打开以避免重复生成",error);}
            }
            inventoryCache.put(cacheKey, newState);
            return newState;
        }
    }

    /**
     * Saves the player's personal inventory state to cache and flushes to disk.
     */
    public void saveInventory(PersonalInventoryState state) throws IOException {
        Objects.requireNonNull(state, "state must not be null");

        String cacheKey = cacheKey(state.getContainerId(), state.getPlayerId());
        Object lock = getLock(cacheKey);

        synchronized (lock) {
            storage.savePlayerInventory(state);
            inventoryCache.put(cacheKey, state);
        }
    }

    /**
     * Flushes all cached active inventories to persistent storage.
     */
    public void flushAll() {
        for (PersonalInventoryState state : inventoryCache.values()) {
            try {
                saveInventory(state);
            } catch (IOException e) {
                System.err.println("[Reality] Failed to flush inventory for " + state.getContainerId() + ": " + e.getMessage());
            }
        }
    }

    /**
     * Clears in-memory inventory cache for clean shutdown or reload.
     */
    public void clearCache() {
        inventoryCache.clear();
        lockMap.clear();
    }

    /**
     * Deletes a player's inventory both from cache and from storage.
     */
    public boolean clearPlayerInventory(ContainerId containerId, UUID playerId) throws IOException {
        String cacheKey = cacheKey(containerId, playerId);
        Object lock = getLock(cacheKey);
        synchronized (lock) {
            boolean deleted = storage.deletePlayerInventory(containerId, playerId);
            inventoryCache.remove(cacheKey);
            return deleted;
        }
    }

    /**
     * Retrieves all inventory states for a given container ID across all players,
     * merging disk storage with in-memory active cache.
     */
    public List<PersonalInventoryState> getAllInventories(ContainerId containerId) {
        Objects.requireNonNull(containerId, "containerId must not be null");
        Map<UUID, PersonalInventoryState> map = new HashMap<>();

        try {
            for (PersonalInventoryState state : storage.loadAllInventories(containerId)) {
                map.put(state.getPlayerId(), state);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("无法完整读取容器库存，已中止操作: " + containerId, e);
        }

        // Overlay with in-memory cached inventories
        String prefix = containerId.asString() + "@";
        for (Map.Entry<String, PersonalInventoryState> entry : inventoryCache.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                map.put(entry.getValue().getPlayerId(), entry.getValue());
            }
        }

        return new ArrayList<>(map.values());
    }

    /**
     * Deletes all inventories of a given container ID from both cache and disk.
     */
    public void deleteContainer(ContainerId containerId) throws IOException {
        Objects.requireNonNull(containerId, "containerId must not be null");
        storage.deleteContainer(containerId);
        String prefix = containerId.asString() + "@";
        inventoryCache.keySet().removeIf(k -> k.startsWith(prefix));
        lockMap.keySet().removeIf(k -> k.startsWith(prefix));
    }

    private static void requireSafeResize(PersonalInventoryState state, int size) {
        if (size <= 0 || state.getItems().keySet().stream().anyMatch(slot -> slot >= size)) {
            throw new IllegalStateException("容器缩容会丢失物品，已阻止打开；请先恢复原容器大小并取出物品");
        }
    }

    /** Persist the prospective registry before changing the live bindings. */
    public synchronized void registerDefinition(PersonalContainerDefinition definition) throws IOException {
        List<PersonalContainerDefinition> next = new ArrayList<>(registry.getAll());
        next.removeIf(d -> d.id().equals(definition.id()));
        if (definition.location().isPresent() && next.stream().anyMatch(d -> d.location().equals(definition.location()))) {
            throw new IllegalArgumentException("该位置已绑定另一个容器，请先解绑");
        }
        next.add(definition);
        storage.saveDefinitions(next);
        registry.register(definition);
    }

    public synchronized boolean unregisterDefinition(ContainerId id) throws IOException {
        List<PersonalContainerDefinition> next = new ArrayList<>(registry.getAll());
        if (!next.removeIf(d -> d.id().equals(id))) return false;
        storage.saveDefinitions(next);
        registry.unregister(id);
        return true;
    }

    private String cacheKey(ContainerId containerId, UUID playerId) {
        return containerId.asString() + "@" + playerId;
    }

    private Object getLock(String key) {
        return lockMap.computeIfAbsent(key, k -> new Object());
    }
}
