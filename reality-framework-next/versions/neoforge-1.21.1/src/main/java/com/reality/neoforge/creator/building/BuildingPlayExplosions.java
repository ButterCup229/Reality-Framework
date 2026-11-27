package com.reality.neoforge.creator.building;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import java.util.*;

/** Explosions use their actual player's view. Unowned explosions cannot choose
 * one player's private building, and never write through it into the base world. */
public final class BuildingPlayExplosions {
    private BuildingPlayExplosions() {}
    public static ServerPlayer player(Level level, Explosion explosion) {
        return explosion.getIndirectSourceEntity() instanceof ServerPlayer player
                && player.level() == level ? player : null;
    }
    public static void read(Level level, Explosion explosion, Runnable action) {
        var player = player(level, explosion);
        if (player == null) { action.run(); return; }
        BuildingSceneService.refresh(player);
        BuildingSceneService.reading(player, () -> { action.run(); return null; });
    }
    /** Invoked after the native detonation/protection event has filtered toBlow.
     * Remove managed coordinates before vanilla's writes and fire placement. */
    public static void apply(Level world, Explosion explosion) {
        if (!(world instanceof ServerLevel level) || !explosion.interactsWithBlocks()) return;
        var player = player(level, explosion);
        var groups = new LinkedHashMap<String,List<BlockPos>>();
        var iterator = explosion.getToBlow().iterator();
        while (iterator.hasNext()) {
            var pos = iterator.next();
            if (!BuildingSceneService.explosionManaged(level, pos)) continue;
            iterator.remove();
            if (player == null || !BuildingSceneService.playEditable(player, pos)) continue;
            var owner = BuildingSceneService.playTarget(player, pos);
            var shown = BuildingSceneService.visual(player, pos, level.getBlockState(pos));
            // Native machines/containers are shared coordinate-owned data. Their
            // inventory is not speculative explosion loot and stays protected.
            if (BuildingSceneBlocks.shared(shown) || BuildingSceneBlocks.shared(level.getBlockState(pos))) continue;
            String key = owner.entry().draft().config().id() + ":" + owner.card();
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(pos.immutable());
        }
        for (var positions : groups.values()) try {
            BuildingPlacement.explode(player, positions, explosion);
        } catch (Exception failure) {
            BuildingSceneService.externalCorrect(player, Set.copyOf(positions));
            com.reality.neoforge.RealityMod.LOGGER.warn("Building explosion rejected; original world retained", failure);
        }
    }
}
