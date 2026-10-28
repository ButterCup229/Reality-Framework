package com.reality.neoforge.item.reality;

import com.reality.core.rule.model.TargetKey;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import java.util.function.BooleanSupplier;

/** Validates placement before adding; consumption happens only after a successful server add. */
public final class RealityEntitySpawner {
    public static boolean spawn(ServerPlayer player, ItemStack stack, TargetKey key, Vec3 at, InteractionHand hand) {
        if (key == null || !Double.isFinite(at.x) || !Double.isFinite(at.y) || !Double.isFinite(at.z)) return false;
        var level = player.serverLevel();
        var pos = BlockPos.containing(at);
        ResourceLocation id = ResourceLocation.tryParse(key.asString());
        if (id == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(id) || !level.hasChunkAt(pos)
                || !level.isInWorldBounds(pos) || !level.mayInteract(player, pos)
                || !level.getWorldBorder().isWithinBounds(pos)) return false;
        try {
            var entity = BuiltInRegistries.ENTITY_TYPE.get(id).create(level);
            if (entity == null) return false;
            entity.moveTo(at.x, at.y, at.z, player.getYRot(), 0);
            if (!level.noCollision(entity, entity.getBoundingBox())
                    || !level.getWorldBorder().isWithinBounds(entity.getBoundingBox())) return false;
            if (!commit(() -> level.addFreshEntity(entity), () -> { if (!player.isCreative()) stack.shrink(1); })) return false;
            player.swing(hand, true);
            level.playSound(null, pos, net.minecraft.sounds.SoundEvents.EVOKER_PREPARE_SUMMON,
                    net.minecraft.sounds.SoundSource.PLAYERS, 1, 1);
            return true;
        } catch (RuntimeException e) {
            RealityMod.LOGGER.warn("Could not spawn Reality entity {}", id, e);
            return false;
        }
    }
    static boolean commit(BooleanSupplier add, Runnable consume) {
        if (!add.getAsBoolean()) return false;
        consume.run();
        return true;
    }
}
