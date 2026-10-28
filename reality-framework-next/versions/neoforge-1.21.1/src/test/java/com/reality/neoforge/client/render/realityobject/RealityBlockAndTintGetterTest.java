package com.reality.neoforge.client.render.realityobject;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DisplayName("RealityBlockAndTintGetter Unit Tests")
class RealityBlockAndTintGetterTest {

    private static final Unsafe UNSAFE;
    private static final BlockState VIRTUAL_STATE;
    private static final BlockState LEVEL_STATE;

    static {
        try {
            Class<?> bootstrap = Class.forName("net.minecraft.server.Bootstrap");
            Field isBootstrapped = bootstrap.getDeclaredField("isBootstrapped");
            isBootstrapped.setAccessible(true);
            isBootstrapped.setBoolean(null, true);

            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            UNSAFE = (Unsafe) field.get(null);
            VIRTUAL_STATE = (BlockState) UNSAFE.allocateInstance(BlockState.class);
            LEVEL_STATE = (BlockState) UNSAFE.allocateInstance(BlockState.class);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    @DisplayName("Constructor enforces non-null parameters")
    void testConstructorNullSafety() {
        assertThrows(NullPointerException.class, () -> new RealityBlockAndTintGetter(null, Map.of()));
        assertThrows(NullPointerException.class, () -> new RealityBlockAndTintGetter(new TestBlockGetter(), null));
    }

    @Test
    @DisplayName("getBlockState returns virtual state if present, otherwise delegates to level")
    void testGetBlockState() {
        TestBlockGetter level = new TestBlockGetter();
        BlockPos virtualPos = new BlockPos(10, 64, 10);
        BlockPos vanillaPos = new BlockPos(10, 63, 10);

        Map<BlockPos, BlockState> virtualMap = Map.of(virtualPos, VIRTUAL_STATE);
        RealityBlockAndTintGetter getter = new RealityBlockAndTintGetter(level, virtualMap);

        assertSame(VIRTUAL_STATE, getter.getBlockState(virtualPos));
        assertSame(LEVEL_STATE, getter.getBlockState(vanillaPos));
    }

    @Test
    @DisplayName("getBlockEntity and getFluidState return empty for virtual blocks")
    void testBlockEntityAndFluidState() {
        TestBlockGetter level = new TestBlockGetter();
        BlockPos virtualPos = new BlockPos(5, 70, 5);
        BlockPos vanillaPos = new BlockPos(6, 70, 5);

        Map<BlockPos, BlockState> virtualMap = Map.of(virtualPos, VIRTUAL_STATE);
        RealityBlockAndTintGetter getter = new RealityBlockAndTintGetter(level, virtualMap);

        assertNull(getter.getBlockEntity(virtualPos));
        assertEquals(net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState(), getter.getFluidState(virtualPos));
        assertEquals(ModelData.EMPTY, getter.getModelData(virtualPos));

        // For vanillaPos, delegates to level
        assertNull(getter.getFluidState(vanillaPos));
    }

    @Test
    @DisplayName("getShade and dimensions delegate to level")
    void testDelegations() {
        TestBlockGetter level = new TestBlockGetter();
        RealityBlockAndTintGetter getter = new RealityBlockAndTintGetter(level, new HashMap<>());

        assertEquals(0.8f, getter.getShade(Direction.SOUTH, true));
        assertEquals(0.6f, getter.getShade(Direction.WEST, true));
        assertEquals(384, getter.getHeight());
        assertEquals(-64, getter.getMinBuildHeight());
    }

    private static class TestBlockGetter implements BlockAndTintGetter {
        @Override
        public BlockState getBlockState(BlockPos pos) {
            return LEVEL_STATE;
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return null;
        }

        @Override
        public float getShade(Direction direction, boolean shade) {
            if (!shade) return 1.0f;
            return switch (direction) {
                case DOWN -> 0.5f;
                case UP -> 1.0f;
                case NORTH, SOUTH -> 0.8f;
                case WEST, EAST -> 0.6f;
            };
        }

        @Override
        public LevelLightEngine getLightEngine() {
            return null;
        }

        @Override
        public int getBlockTint(BlockPos pos, ColorResolver colorResolver) {
            return 0xFFFFFF;
        }

        @Override
        public int getHeight() {
            return 384;
        }

        @Override
        public int getMinBuildHeight() {
            return -64;
        }
    }
}
