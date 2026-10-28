package com.reality.neoforge.realityobject;

import com.reality.common.realityobject.DefaultRealityObjectRegistry;
import com.reality.common.realityobject.JsonRealityObjectStorage;
import com.reality.common.realityobject.PlayerObjectTracker;
import com.reality.common.realityobject.PlayerObjectTracker.TrackerDelta;
import com.reality.common.realityobject.RealityObjectRegistry;
import com.reality.common.realityobject.RealityObjectStorage;
import com.reality.common.spatial.ChunkSpatialIndex;
import com.reality.common.spatial.SpatialIndex;
import com.reality.core.path.WorldPaths;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.Vector3d;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.realityobject.ClientboundRemoveRealityObjectsPayload;
import com.reality.neoforge.network.realityobject.ClientboundSyncRealityObjectsPayload;
import com.reality.neoforge.network.realityobject.ClientboundSyncRealityObjectsPayload.SyncedRealityObjectEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-authoritative service managing Reality Object registration,
 * spatial indexing, per-player delta tracking, and world persistence.
 */
public final class NeoForgeRealityObjectService {

    private static final NeoForgeRealityObjectService INSTANCE = new NeoForgeRealityObjectService();
    private static final int TRACK_INTERVAL_TICKS = 5;

    private final SpatialIndex spatialIndex = new ChunkSpatialIndex();
    private final RealityObjectRegistry registry = new DefaultRealityObjectRegistry();
    private final Map<UUID, PlayerObjectTracker> trackers = new ConcurrentHashMap<>();
    private RealityObjectStorage storage;
    private boolean initialized = false;

    private NeoForgeRealityObjectService() {}

    public static NeoForgeRealityObjectService getInstance() {
        return INSTANCE;
    }

    public SpatialIndex getSpatialIndex() {
        return spatialIndex;
    }

    public RealityObjectRegistry getRegistry() {
        return registry;
    }

    public synchronized void initialize(MinecraftServer server) {
        initialized = false;
        Objects.requireNonNull(server, "server must not be null");
        WorldPaths worldPaths = RealityMod.getInstance().getPathProvider().resolveWorldPaths(server);
        Path objectsDir = worldPaths.dataDir().resolve("objects");
        this.storage = new JsonRealityObjectStorage(objectsDir);

        registry.clear();
        spatialIndex.clear();
        trackers.clear();

        try {
            List<RealityObjectDefinition> objects = storage.loadObjects();
            for (RealityObjectDefinition obj : objects) {
                registry.register(obj);
                spatialIndex.insert(obj);
            }
            initialized = true;
            RealityMod.LOGGER.info("[RealityFramework] Initialized RealityObjectService. Loaded {} objects from disk.", objects.size());
        } catch (IOException e) {
            RealityMod.LOGGER.error("[RealityFramework] Failed to load reality objects from disk: {}", e.getMessage(), e);
        }
    }

    public synchronized void flushAll() {
        if (!initialized || storage == null) return;
        try {
            storage.saveObjects(registry.all());
        } catch (IOException e) {
            RealityMod.LOGGER.error("[RealityFramework] Failed to save reality objects on flush: {}", e.getMessage(), e);
        }
    }

    public synchronized void shutdown() {
        if (initialized) {
            flushAll();
            clear();
            initialized = false;
        }
    }

    public boolean isInitialized() {
        return initialized;
    }

    /**
     * Registers a new Reality Object into the registry and spatial index, and flushes to disk.
     */
    public synchronized boolean registerObject(RealityObjectDefinition object) {
        Objects.requireNonNull(object, "object must not be null");
        var prospective = new ArrayList<>(registry.all());
        prospective.removeIf(existing -> existing.id().equals(object.id()));
        prospective.add(object);
        if (!persist(prospective)) return false;
        registry.register(object);
        spatialIndex.insert(object);
        syncAllTrackers();
        return true;
    }

    /**
     * Removes an object from the registry and spatial index, and flushes to disk.
     */
    public synchronized boolean removeObject(RealityObjectId id) {
        Objects.requireNonNull(id, "id must not be null");
        var prospective = new ArrayList<>(registry.all());
        if (!prospective.removeIf(existing -> existing.id().equals(id)) || !persist(prospective)) return false;
        boolean regRemoved = registry.unregister(id);
        boolean spRemoved = spatialIndex.remove(id);
        syncAllTrackers();
        return regRemoved || spRemoved;
    }

    private boolean persist(List<RealityObjectDefinition> objects) {
        if (!initialized || storage == null) return false;
        try { storage.saveObjects(objects); return true; }
        catch (IOException | RuntimeException error) {
            RealityMod.LOGGER.error("Reality object change rejected: persistence failed", error);
            return false;
        }
    }

    public Optional<RealityObjectDefinition> getObject(RealityObjectId id) {
        return registry.find(id);
    }

    /**
     * Ticks a player's spatial tracker to evaluate enters, updates, and leaves.
     */
    public void onPlayerTick(ServerPlayer player) {
        if (player == null || player.isSpectator()) return;

        if (player.tickCount % TRACK_INTERVAL_TICKS != 0) {
            return;
        }

        updatePlayerTracker(player);
    }

    public void updatePlayerTracker(ServerPlayer player) {
        PlayerObjectTracker tracker = trackers.computeIfAbsent(
                player.getUUID(),
                id -> new PlayerObjectTracker(id, spatialIndex)
        );

        String dimension = player.serverLevel().dimension().location().toString();
        Vector3d playerPos = new Vector3d(player.getX(), player.getY(), player.getZ());
        ConditionEvaluationContext context = buildEvaluationContext(player);

        TrackerDelta delta = tracker.update(dimension, playerPos, context);
        if (delta.hasChanges()) {
            if (!delta.entered().isEmpty() || !delta.updated().isEmpty()) {
                List<SyncedRealityObjectEntry> entries = new ArrayList<>();
                for (var d : delta.entered()) {
                    entries.add(new SyncedRealityObjectEntry(d.definition(), d.active()));
                }
                for (var d : delta.updated()) {
                    entries.add(new SyncedRealityObjectEntry(d.definition(), d.active()));
                }
                PacketDistributor.sendToPlayer(player, new ClientboundSyncRealityObjectsPayload(entries));
            }

            if (!delta.left().isEmpty()) {
                PacketDistributor.sendToPlayer(player, new ClientboundRemoveRealityObjectsPayload(delta.left()));
            }
        }
    }

    public void onPlayerLogout(ServerPlayer player) {
        if (player != null) {
            trackers.remove(player.getUUID());
        }
    }

    public void onPlayerChangeDimension(ServerPlayer player) {
        if (player != null) {
            PlayerObjectTracker tracker = trackers.get(player.getUUID());
            if (tracker != null) {
                TrackerDelta cleared = tracker.clear();
                if (!cleared.left().isEmpty()) {
                    PacketDistributor.sendToPlayer(player, new ClientboundRemoveRealityObjectsPayload(cleared.left()));
                }
            }
            updatePlayerTracker(player);
        }
    }

    public void clear() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                PlayerObjectTracker tracker = trackers.get(player.getUUID());
                if (tracker != null) {
                    TrackerDelta cleared = tracker.clear();
                    if (!cleared.left().isEmpty()) {
                        PacketDistributor.sendToPlayer(player, new ClientboundRemoveRealityObjectsPayload(cleared.left()));
                    }
                }
            }
        }
        trackers.clear();
        registry.clear();
        spatialIndex.clear();
    }

    public void syncAllTrackers() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                updatePlayerTracker(player);
            }
        }
    }

    private ConditionEvaluationContext buildEvaluationContext(ServerPlayer player) {
        return com.reality.neoforge.context.EvaluationContextHelper.buildPlayerContext(player);
    }
}
