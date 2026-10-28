package com.reality.neoforge.client.realityobject;

import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.neoforge.network.realityobject.ClientboundSyncRealityObjectsPayload.SyncedRealityObjectEntry;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Client-side cache for synced Reality Objects in the local player's vicinity.
 */
public final class ClientRealityObjectCache {

    private static final ClientRealityObjectCache INSTANCE = new ClientRealityObjectCache();

    private final Map<RealityObjectId, SyncedRealityObjectEntry> cache = new ConcurrentHashMap<>();
    private final List<CacheListener> listeners = new CopyOnWriteArrayList<>();

    @FunctionalInterface
    public interface CacheListener {
        void onCacheChanged();
    }

    private ClientRealityObjectCache() {}

    public static ClientRealityObjectCache getInstance() {
        return INSTANCE;
    }

    public void addListener(CacheListener listener) {
        listeners.add(Objects.requireNonNull(listener, "listener must not be null"));
    }

    public void removeListener(CacheListener listener) {
        listeners.remove(listener);
    }

    public void applySync(List<SyncedRealityObjectEntry> entries) {
        if (entries == null || entries.isEmpty()) return;
        for (SyncedRealityObjectEntry entry : entries) {
            cache.put(entry.definition().id(), entry);
        }
        notifyListeners();
    }

    public void applyRemove(List<RealityObjectId> ids) {
        if (ids == null || ids.isEmpty()) return;
        for (RealityObjectId id : ids) {
            cache.remove(id);
        }
        notifyListeners();
    }

    public void clear() {
        if (!cache.isEmpty()) {
            cache.clear();
            notifyListeners();
        }
    }

    public Optional<SyncedRealityObjectEntry> get(RealityObjectId id) {
        return Optional.ofNullable(cache.get(id));
    }

    public Collection<SyncedRealityObjectEntry> getAll() {
        return Collections.unmodifiableCollection(cache.values());
    }

    public List<RealityObjectDefinition> getActiveObjects() {
        return cache.values().stream()
                .filter(SyncedRealityObjectEntry::active)
                .map(SyncedRealityObjectEntry::definition)
                .toList();
    }

    public int size() {
        return cache.size();
    }

    private void notifyListeners() {
        for (CacheListener listener : listeners) {
            try {
                listener.onCacheChanged();
            } catch (Exception e) {
                // Ignore listener exception to avoid crashing rendering loop
            }
        }
    }
}
