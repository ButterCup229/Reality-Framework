package com.reality.neoforge.client.render.realityobject;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.world.AuxiliaryLightManager;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;

/**
 * Wraps the client {@link BlockAndTintGetter} (typically {@code Minecraft.getInstance().level})
 * and overlays active Reality Object virtual BlockStates.
 *
 * <p>This allows vanilla {@link net.minecraft.client.renderer.block.ModelBlockRenderer} to perform:
 * <ul>
 *   <li>Bidirectional Face Culling via {@code Block.shouldRenderFace}, preventing interior quads
 *       and eliminating dark seam lines between Reality Objects and adjacent vanilla blocks.</li>
 *   <li>Authentic Ambient Occlusion (Smooth Lighting), accurately sampling neighbor blocks
 *       and calculating smooth corner gradients.</li>
 *   <li>Standard directional diffuse shading matching vanilla blocks.</li>
 * </ul>
 */
public class RealityBlockAndTintGetter implements BlockAndTintGetter {

    private final BlockAndTintGetter level;
    private final Map<BlockPos, BlockState> virtualStates;

    public RealityBlockAndTintGetter(BlockAndTintGetter level, Map<BlockPos, BlockState> virtualStates) {
        this.level = Objects.requireNonNull(level, "level must not be null");
        this.virtualStates = Objects.requireNonNull(virtualStates, "virtualStates must not be null");
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        BlockState virtual = virtualStates.get(pos);
        if (virtual != null) {
            return virtual;
        }
        return level.getBlockState(pos);
    }

    @Nullable
    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        if (virtualStates.containsKey(pos)) {
            return null;
        }
        return level.getBlockEntity(pos);
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        if (virtualStates.containsKey(pos)) {
            return Fluids.EMPTY.defaultFluidState();
        }
        return level.getFluidState(pos);
    }

    @Override
    public float getShade(Direction direction, boolean shade) {
        return level.getShade(direction, shade);
    }

    @Override
    public float getShade(float normalX, float normalY, float normalZ, boolean shade) {
        return level.getShade(normalX, normalY, normalZ, shade);
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return level.getLightEngine();
    }

    @Override
    public int getBlockTint(BlockPos pos, ColorResolver colorResolver) {
        return level.getBlockTint(pos, colorResolver);
    }

    @Override
    public int getBrightness(LightLayer lightLayer, BlockPos pos) {
        return level.getBrightness(lightLayer, pos);
    }

    @Override
    public int getRawBrightness(BlockPos pos, int amount) {
        return level.getRawBrightness(pos, amount);
    }

    @Override
    public boolean canSeeSky(BlockPos pos) {
        return level.canSeeSky(pos);
    }

    @Override
    public int getHeight() {
        return level.getHeight();
    }

    @Override
    public int getMinBuildHeight() {
        return level.getMinBuildHeight();
    }

    @Override
    public ModelData getModelData(BlockPos pos) {
        if (virtualStates.containsKey(pos)) {
            return ModelData.EMPTY;
        }
        return level.getModelData(pos);
    }

    @Nullable
    @Override
    public AuxiliaryLightManager getAuxLightManager(ChunkPos pos) {
        return level.getAuxLightManager(pos);
    }

    @Nullable
    @Override
    public AuxiliaryLightManager getAuxLightManager(BlockPos pos) {
        return level.getAuxLightManager(pos);
    }
}
