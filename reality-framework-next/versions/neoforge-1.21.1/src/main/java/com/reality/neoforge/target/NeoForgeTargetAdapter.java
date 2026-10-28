package com.reality.neoforge.target;

import com.reality.common.target.TargetDescriptorFactory;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.target.BlockTargetIdentity;
import com.reality.core.target.EntityTargetIdentity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * NeoForge 1.21.1 platform adapter converting game objects into platform-neutral
 * {@link TargetDescriptor}s without leaking Minecraft types into core or common.
 */
public class NeoForgeTargetAdapter {

    /**
     * Converts a real world block into a TargetDescriptor.
     * - TYPE: block registry id (e.g. {@code minecraft:stone})
     * - INSTANCE: dimension + block position (e.g. {@code minecraft:overworld/10/64/-20})
     * - GROUP/TAG: block tags (e.g. {@code minecraft:mineable/pickaxe})
     */
    public TargetDescriptor fromBlock(Level level, BlockPos pos) {
        return fromBlock(level, pos, level.getBlockState(pos));
    }

    /** Uses the pre-break state even after the world position has become air. */
    public TargetDescriptor fromBlock(Level level, BlockPos pos, BlockState state) {
        Objects.requireNonNull(level, "level must not be null");
        Objects.requireNonNull(pos, "pos must not be null");

        Objects.requireNonNull(state, "state must not be null");
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        TargetKey typeKey = TargetKey.of(blockId.getNamespace(), blockId.getPath());

        ResourceLocation dimId = level.dimension().location();
        BlockTargetIdentity identity = BlockTargetIdentity.of(
                dimId.getNamespace(),
                dimId.getPath(),
                pos.getX(),
                pos.getY(),
                pos.getZ()
        );

        Set<TargetKey> tags = new HashSet<>();
        state.getTags().forEach(tagKey -> {
            ResourceLocation tagLoc = tagKey.location();
            tags.add(TargetKey.of(tagLoc.getNamespace(), tagLoc.getPath()));
        });

        return TargetDescriptorFactory.createBlockDescriptor(identity, typeKey, tags);
    }

    /**
     * Converts an entity into a TargetDescriptor.
     * - TYPE: entity type registry id (e.g. {@code minecraft:zombie})
     * - INSTANCE: persistent UUID (e.g. {@code entity:c0a80101-0000-0000-0000-000000000001})
     * - GROUP/TAG: entity type tags
     */
    public TargetDescriptor fromEntity(Entity entity) {
        Objects.requireNonNull(entity, "entity must not be null");

        ResourceLocation entityTypeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        TargetKey typeKey = TargetKey.of(entityTypeId.getNamespace(), entityTypeId.getPath());

        EntityTargetIdentity identity = EntityTargetIdentity.of(entity.getUUID(), typeKey);

        Set<TargetKey> tags = new HashSet<>();
        entity.getType().getTags().forEach(tagKey -> {
            ResourceLocation tagLoc = tagKey.location();
            tags.add(TargetKey.of(tagLoc.getNamespace(), tagLoc.getPath()));
        });

        return TargetDescriptorFactory.createEntityDescriptor(identity, tags);
    }
}
