package com.reality.neoforge.client.collision;

import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.SpatialBounds;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lightweight client-side collision proxy entity.
 * Plugs directly into Minecraft's native {@code getEntityCollisions} and {@code collideWithShapes}
 * pipeline to give Player A authentic physical solid wall blocking, sliding, and stepping.
 */
public class ClientRealityWallEntity extends Interaction {

    private static final AtomicInteger NEXT_CLIENT_ID = new AtomicInteger(-10000);

    private final RealityObjectId realityObjectId;
    private final SpatialBounds bounds;
    private final AABB cachedAABB;

    public ClientRealityWallEntity(Level level, RealityObjectId realityObjectId, SpatialBounds bounds) {
        super(EntityType.INTERACTION, level);
        this.realityObjectId = Objects.requireNonNull(realityObjectId, "realityObjectId must not be null");
        this.bounds = Objects.requireNonNull(bounds, "bounds must not be null");

        this.cachedAABB = new AABB(
                bounds.minX(), bounds.minY(), bounds.minZ(),
                bounds.maxX(), bounds.maxY(), bounds.maxZ()
        );

        // Use unique negative ID to prevent collisions with server entity IDs
        this.setId(NEXT_CLIENT_ID.decrementAndGet());

        this.setPos((bounds.minX() + bounds.maxX()) / 2.0, bounds.minY(), (bounds.minZ() + bounds.maxZ()) / 2.0);
        this.setBoundingBox(this.cachedAABB);
        this.noPhysics = false;
    }


    @Override
    protected AABB makeBoundingBox() {
        return cachedAABB != null ? cachedAABB : super.makeBoundingBox();
    }

    public RealityObjectId getRealityObjectId() {
        return realityObjectId;
    }

    public SpatialBounds getSpatialBounds() {
        return bounds;
    }

    @Override
    public boolean canBeCollidedWith() {
        return true;
    }

    @Override
    public boolean canCollideWith(Entity other) {
        return true;
    }

    @Override
    public boolean isPickable() {
        return false; // Target picking is handled by ClientRealityRaycastService
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    public void tick() {
        // Zero tick computation
    }
}
