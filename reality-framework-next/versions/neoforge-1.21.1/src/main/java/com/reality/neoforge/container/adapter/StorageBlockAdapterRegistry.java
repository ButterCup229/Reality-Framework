package com.reality.neoforge.container.adapter;

import com.reality.neoforge.container.adapter.impl.BarrelStorageAdapter;
import com.reality.neoforge.container.adapter.impl.ChestStorageAdapter;
import com.reality.neoforge.container.adapter.impl.DispenserStorageAdapter;
import com.reality.neoforge.container.adapter.impl.GenericStorageAdapter;
import com.reality.neoforge.container.adapter.impl.HopperStorageAdapter;
import com.reality.neoforge.container.adapter.impl.ShulkerBoxStorageAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Central registry and dispatcher managing {@link StorageBlockAdapter} instances.
 * <p>
 * Provides extensible discovery so that any container block (vanilla or modded)
 * can seamlessly integrate with the Personal Container framework.
 */
public final class StorageBlockAdapterRegistry {

    private static final StorageBlockAdapterRegistry INSTANCE = new StorageBlockAdapterRegistry();

    private final List<StorageBlockAdapter> adapters = new CopyOnWriteArrayList<>();
    private final StorageBlockAdapter defaultGenericAdapter = new GenericStorageAdapter();

    private StorageBlockAdapterRegistry() {
        registerBuiltInAdapters();
    }

    public static StorageBlockAdapterRegistry getInstance() {
        return INSTANCE;
    }

    private void registerBuiltInAdapters() {
        register(new ChestStorageAdapter());
        register(new BarrelStorageAdapter());
        register(new ShulkerBoxStorageAdapter());
        register(new DispenserStorageAdapter());
        register(new HopperStorageAdapter());
        register(defaultGenericAdapter);
    }

    /**
     * Registers a storage block adapter, maintaining descending priority ordering.
     */
    public synchronized void register(StorageBlockAdapter adapter) {
        Objects.requireNonNull(adapter, "adapter must not be null");
        adapters.removeIf(a -> a.getClass().equals(adapter.getClass()));
        adapters.add(adapter);
        adapters.sort(Comparator.comparingInt(StorageBlockAdapter::getPriority).reversed());
    }

    /**
     * Unregisters an adapter by its class.
     */
    public synchronized boolean unregister(Class<? extends StorageBlockAdapter> clazz) {
        return adapters.removeIf(a -> a.getClass().equals(clazz));
    }

    /**
     * Finds the first adapter that matches the given block state.
     */
    public Optional<StorageBlockAdapter> findAdapter(Level level, BlockPos pos, BlockState state) {
        if (level == null || pos == null || state == null) {
            return Optional.empty();
        }
        for (StorageBlockAdapter adapter : adapters) {
            if (adapter.matches(level, pos, state)) {
                return Optional.of(adapter);
            }
        }
        return Optional.empty();
    }

    /**
     * Finds the matching adapter, or returns the fallback generic adapter if none match.
     */
    public StorageBlockAdapter getAdapterOrDefault(Level level, BlockPos pos, BlockState state) {
        return findAdapter(level, pos, state).orElse(defaultGenericAdapter);
    }

    /**
     * Returns an unmodifiable list of registered adapters.
     */
    public List<StorageBlockAdapter> getAllAdapters() {
        return List.copyOf(adapters);
    }
}
