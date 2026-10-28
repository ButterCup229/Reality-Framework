package com.reality.neoforge.collision;

import com.reality.core.realityobject.CollisionType;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.Vector3d;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.realityobject.NeoForgeRealityObjectService;
import com.reality.neoforge.storage.NeoForgePlayerStateManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * Server-authoritative collision barrier validator.
 * <p>
 * Ensures that players for whom a Reality Wall is ACTIVE cannot cheat or phase through
 * the wall, while allowing players for whom the wall is INACTIVE to pass through cleanly
 * with zero rubberbanding.
 */
public final class ServerCollisionValidator {

    private ServerCollisionValidator() {}

    public static void validatePlayer(ServerPlayer player) {
        if (player == null || player.isSpectator() || player.isCreative()) {
            return;
        }

        AABB aabb = player.getBoundingBox();
        SpatialBounds playerBounds = SpatialBounds.of(
                aabb.minX, aabb.minY, aabb.minZ,
                aabb.maxX, aabb.maxY, aabb.maxZ
        );

        String dimension = player.serverLevel().dimension().location().toString();
        var spatialIndex = NeoForgeRealityObjectService.getInstance().getSpatialIndex();

        // Query candidates in a slightly expanded vertical volume to catch step-up & landing support
        SpatialBounds queryBounds = playerBounds.inflate(0.1);
        List<RealityObjectDefinition> candidates = spatialIndex.queryBounds(dimension, queryBounds);
        if (candidates.isEmpty()) {
            return;
        }

        ConditionEvaluationContext context = buildPlayerContext(player);
        double maxStep = Math.max(0.6, player.maxUpStep());

        for (RealityObjectDefinition candidate : candidates) {
            if (candidate.collisionDescriptor().type() == CollisionType.NONE) {
                continue;
            }

            // Only collides if the wall is active for this observer
            if (!candidate.isActive(context)) {
                continue;
            }

            SpatialBounds wallBounds = candidate.getWorldBounds();

            // 1. Horizontal intersection test
            double overlapMinX = Math.max(playerBounds.minX(), wallBounds.minX());
            double overlapMaxX = Math.min(playerBounds.maxX(), wallBounds.maxX());
            double overlapMinZ = Math.max(playerBounds.minZ(), wallBounds.minZ());
            double overlapMaxZ = Math.min(playerBounds.maxZ(), wallBounds.maxZ());

            boolean horizontalOverlap = (overlapMaxX - overlapMinX > 1e-4) && (overlapMaxZ - overlapMinZ > 1e-4);
            if (!horizontalOverlap) {
                continue;
            }

            // 2. Standing on top or stepping up onto the wall
            // Player's feet are within step-up range below the top, or slightly above the top
            if (playerBounds.minY() >= wallBounds.maxY() - maxStep && playerBounds.minY() <= wallBounds.maxY() + 0.15) {
                // Ensure player has vertical clearance above the wall top (not completely inside/beneath)
                if (playerBounds.maxY() > wallBounds.maxY()) {
                    // Floor support: if gravity or physics pulled the player slightly into the block top,
                    // snap feet to top surface without teleporting laterally
                    if (player.getY() < wallBounds.maxY()) {
                        player.setPos(player.getX(), wallBounds.maxY(), player.getZ());
                    }
                    if (player.getDeltaMovement().y < 0.0) {
                        player.setDeltaMovement(player.getDeltaMovement().x, 0.0, player.getDeltaMovement().z);
                    }
                    player.setOnGround(true);
                    player.resetFallDistance();
                    continue; // Seamless floor support: DO NOT push horizontally!
                }
            }

            // 3. Strictly above the wall (jumping/falling from high up)
            if (playerBounds.minY() >= wallBounds.maxY() - 1e-4) {
                continue;
            }

            // 4. Head collision from underneath (jumping into Reality ceiling)
            if (playerBounds.maxY() > wallBounds.minY() && playerBounds.maxY() <= wallBounds.minY() + 0.3
                    && playerBounds.minY() < wallBounds.minY()) {
                if (player.getDeltaMovement().y > 0.0) {
                    player.setDeltaMovement(player.getDeltaMovement().x, 0.0, player.getDeltaMovement().z);
                }
                player.setPos(player.getX(), wallBounds.minY() - player.getBbHeight(), player.getZ());
                continue;
            }

            // 5. Strictly below the wall
            if (playerBounds.maxY() <= wallBounds.minY() + 1e-4) {
                continue;
            }

            // 6. True horizontal wall penetration: player is attempting to walk through the wall side
            double overlapXPos = wallBounds.maxX() - playerBounds.minX();
            double overlapXNeg = playerBounds.maxX() - wallBounds.minX();
            double margin = 1e-3;
            double minOverlapX = overlapXPos < overlapXNeg ? (overlapXPos + margin) : -(overlapXNeg + margin);

            double overlapZPos = wallBounds.maxZ() - playerBounds.minZ();
            double overlapZNeg = playerBounds.maxZ() - wallBounds.minZ();
            double minOverlapZ = overlapZPos < overlapZNeg ? (overlapZPos + margin) : -(overlapZNeg + margin);

            Vector3d push = Math.abs(minOverlapX) <= Math.abs(minOverlapZ)
                    ? new Vector3d(minOverlapX, 0.0, 0.0)
                    : new Vector3d(0.0, 0.0, minOverlapZ);

            if (push != Vector3d.ZERO) {
                player.teleportTo(player.getX() + push.x(), player.getY(), player.getZ() + push.z());
                player.setDeltaMovement(0.0, player.getDeltaMovement().y, 0.0);
                RealityMod.LOGGER.debug("[RealityFramework] Blocked player {} from phasing into active reality wall {}",
                        player.getName().getString(), candidate.id());
                break;
            }
        }
    }

    private static ConditionEvaluationContext buildPlayerContext(ServerPlayer player) {
        NeoForgePlayerStateManager stateManager = RealityMod.getInstance().getPlayerStateManager();
        SimpleEvaluationContext.Builder builder = SimpleEvaluationContext.builder(player.getUUID());

        if (stateManager != null && stateManager.getVariableRegistry() != null) {
            for (var variableDef : stateManager.getVariableRegistry().all()) {
                if (!stateManager.hasVariableValue(player, variableDef)) continue;
                double val = stateManager.getVariableValue(player, variableDef);
                builder.withVariable(VariableReference.observer(variableDef.id()), val);
                builder.withVariable(VariableReference.player(variableDef.id()), val);
                builder.withVariable(VariableReference.executor(variableDef.id()), val);
            }
        }
        builder.withGameTime(player.serverLevel().getGameTime());
        builder.withLightLevel(player.serverLevel().getMaxLocalRawBrightness(player.blockPosition()));
        return builder.build();
    }
}
