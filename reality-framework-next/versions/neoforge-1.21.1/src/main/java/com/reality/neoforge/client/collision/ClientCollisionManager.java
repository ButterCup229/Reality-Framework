package com.reality.neoforge.client.collision;

import com.reality.core.realityobject.CollisionType;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.neoforge.client.realityobject.ClientRealityObjectCache;
import com.reality.neoforge.network.realityobject.ClientboundSyncRealityObjectsPayload.SyncedRealityObjectEntry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages client-side physical collision proxy entities based on the local player's
 * active Reality Objects.
 */
public final class ClientCollisionManager {

    private static final ClientCollisionManager INSTANCE = new ClientCollisionManager();

    private final Map<RealityObjectId, ClientRealityWallEntity> activeEntities = new ConcurrentHashMap<>();

    private ClientCollisionManager() {
        ClientRealityObjectCache.getInstance().addListener(this::updateCollisions);
    }

    public static ClientCollisionManager getInstance() {
        return INSTANCE;
    }

    public void updateCollisions() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            clear();
            return;
        }

        Set<RealityObjectId> shouldHaveCollision = new HashSet<>();

        for (SyncedRealityObjectEntry entry : ClientRealityObjectCache.getInstance().getAll()) {
            RealityObjectDefinition def = entry.definition();
            if (entry.active() && def.collisionDescriptor().type() != CollisionType.NONE) {
                shouldHaveCollision.add(def.id());
                if (!activeEntities.containsKey(def.id())) {
                    ClientRealityWallEntity entity = new ClientRealityWallEntity(level, def.id(), def.getWorldBounds());
                    level.addEntity(entity);
                    activeEntities.put(def.id(), entity);
                }
            }
        }

        // Remove entities that are no longer active or have been removed
        Set<RealityObjectId> toRemove = new HashSet<>();
        for (Map.Entry<RealityObjectId, ClientRealityWallEntity> e : activeEntities.entrySet()) {
            if (!shouldHaveCollision.contains(e.getKey())) {
                toRemove.add(e.getKey());
                level.removeEntity(e.getValue().getId(), Entity.RemovalReason.DISCARDED);
            }
        }
        for (RealityObjectId id : toRemove) {
            activeEntities.remove(id);
        }
    }

    public void clear() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != null) {
            for (ClientRealityWallEntity entity : activeEntities.values()) {
                level.removeEntity(entity.getId(), Entity.RemovalReason.DISCARDED);
            }
        }
        activeEntities.clear();
    }
}
