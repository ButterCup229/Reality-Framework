package com.reality.neoforge.client.raycast;

import com.reality.common.raycast.Ray3d;
import com.reality.common.raycast.RaycastEngine;
import com.reality.common.raycast.RaycastHit;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.Vector3d;
import com.reality.neoforge.client.realityobject.ClientRealityObjectCache;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;

/**
 * Client service that performs Reality Object raycasting and merges the result
 * with vanilla Minecraft target picking.
 */
public final class ClientRealityRaycastService {

    private static final ClientRealityRaycastService INSTANCE = new ClientRealityRaycastService();

    private RaycastHit<RealityObjectDefinition> currentHoveredObject = null;

    private ClientRealityRaycastService() {}

    public static ClientRealityRaycastService getInstance() {
        return INSTANCE;
    }

    public Optional<RaycastHit<RealityObjectDefinition>> getCurrentHoveredObject() {
        return Optional.ofNullable(currentHoveredObject);
    }

    /**
     * Updates target picking by testing active Reality Objects and comparing
     * distances with vanilla HitResult.
     */
    public Optional<RaycastHit<RealityObjectDefinition>> updateTargetPicking(float partialTick) {
        currentHoveredObject = null;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            currentHoveredObject = null;
            return Optional.empty();
        }

        Vec3 eyePos = player.getEyePosition(partialTick);
        Vec3 viewVec = player.getViewVector(partialTick);
        double reach = Math.max(player.blockInteractionRange(), player.entityInteractionRange());

        var pickingRay = pickingRay(
                new Vector3d(eyePos.x, eyePos.y, eyePos.z),
                new Vector3d(viewVec.x, viewVec.y, viewVec.z),
                reach
        );
        if (pickingRay.isEmpty()) return Optional.empty();
        Ray3d ray = pickingRay.get();

        List<RealityObjectDefinition> activeObjects = ClientRealityObjectCache.getInstance().getActiveObjects();
        Optional<RaycastHit<RealityObjectDefinition>> realityHitOpt = RaycastEngine.raycastObjects(
                activeObjects,
                ray,
                null
        );

        if (realityHitOpt.isEmpty()) {
            currentHoveredObject = null;
            return Optional.empty();
        }

        RaycastHit<RealityObjectDefinition> realityHit = realityHitOpt.get();
        double realityDist = realityHit.distance();

        // Compare with vanilla hitResult
        HitResult vanillaHit = mc.hitResult;
        boolean realityIsCloser;

        if (vanillaHit == null || vanillaHit.getType() == HitResult.Type.MISS) {
            realityIsCloser = true;
        } else {
            double vanillaDist = vanillaHit.getLocation().distanceTo(eyePos);
            realityIsCloser = realityDist < vanillaDist;
        }

        if (realityIsCloser) {
            currentHoveredObject = realityHit;
            return Optional.of(realityHit);
        } else {
            currentHoveredObject = null;
            return Optional.empty();
        }
    }

    /** Zero reach is a valid player restriction, not a zero-length geometric ray.
     * Invalid external attributes also produce no target; never grant fallback reach. */
    static Optional<Ray3d> pickingRay(Vector3d origin, Vector3d direction, double reach) {
        return reach > 0 && Double.isFinite(reach)
                ? Optional.of(Ray3d.of(origin, direction, reach)) : Optional.empty();
    }

    /**
     * Checks whether an active Reality Object is positioned in front of a real block,
     * preventing interaction with the real block behind it.
     */
    public boolean isRealityObjectBlockingBlock(BlockPos blockPos) {
        if (blockPos == null) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return false;
        }

        // Freshly evaluate picking against current crosshair line of sight
        updateTargetPicking(1.0f);

        // If no Reality Object is hovered, there is no occlusion
        if (currentHoveredObject == null) {
            return false;
        }

        HitResult vanillaHit = mc.hitResult;
        if (vanillaHit == null || vanillaHit.getType() != HitResult.Type.BLOCK) {
            return true;
        }

        BlockHitResult blockHit = (BlockHitResult) vanillaHit;
        if (!blockHit.getBlockPos().equals(blockPos)) {
            return false;
        }

        Vec3 eyePos = mc.player.getEyePosition(1.0f);
        double blockDist = blockHit.getLocation().distanceTo(eyePos);
        double realityDist = currentHoveredObject.distance();

        return realityDist < blockDist - 1e-4;
    }

    public void clear() {
        currentHoveredObject = null;
    }
}
