package com.reality.neoforge.compat.sodium;

import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Immutable 16-cube and Sodium's TWO-block halo. No world, player, or mutable BE reference.
 * Prototype supports ordinary terrain only: independent BE/model-data/tint integration is pending.
 */
public final class SodiumPeekSection {
    public static final int EDGE = 20;
    public static final int CELLS = EDGE * EDGE * EDGE;
    private final BlockPos origin;
    private final BlockState[] states;
    private final byte[] sky, block;
    private final long revision;
    private final Object emptyModelData;

    public SodiumPeekSection(BlockPos origin, long revision, BlockState[] states,
                             byte[] sky, byte[] block, Object emptyModelData) {
        this.origin = Objects.requireNonNull(origin).immutable();
        if ((origin.getX() & 15) != 0 || (origin.getY() & 15) != 0 || (origin.getZ() & 15) != 0)
            throw new IllegalArgumentException("Expected section-aligned origin");
        if (states.length != CELLS || sky.length != CELLS || block.length != CELLS)
            throw new IllegalArgumentException("Expected 20 cubed snapshot cells");
        this.states = states.clone(); this.sky = sky.clone(); this.block = block.clone();
        for (int i = 0; i < CELLS; i++) {
            Objects.requireNonNull(this.states[i], "Missing snapshot state");
            if (this.sky[i] < 0 || this.sky[i] > 15 || this.block[i] < 0 || this.block[i] > 15)
                throw new IllegalArgumentException("Invalid light sample");
            if (this.states[i].hasBlockEntity()&&!SodiumPeekModels.separateAnimated(this.states[i]))
                throw new IllegalArgumentException("Block entities require a separate peek adapter");
        }
        this.emptyModelData = Objects.requireNonNull(emptyModelData);
        this.revision = revision;
    }

    public BlockPos origin() { return origin; }
    public long revision() { return revision; }
    public Object emptyModelData() { return emptyModelData; }
    private int index(int x, int y, int z) {
        long dx = (long)x - origin.getX() + 2, dy = (long)y - origin.getY() + 2, dz = (long)z - origin.getZ() + 2;
        return dx < 0 || dx >= EDGE || dy < 0 || dy >= EDGE || dz < 0 || dz >= EDGE
                ? -1 : (int)((dy * EDGE + dz) * EDGE + dx);
    }
    public BlockState state(int x, int y, int z) {
        int i = index(x,y,z); return i < 0 ? Blocks.AIR.defaultBlockState() : states[i];
    }
    public int brightness(LightLayer layer, BlockPos pos) {
        int i = index(pos.getX(),pos.getY(),pos.getZ());
        return i < 0 ? 0 : (layer == LightLayer.SKY ? sky[i] : block[i]);
    }
    public int rawBrightness(BlockPos pos, int darkness) {
        int i = index(pos.getX(),pos.getY(),pos.getZ());
        return i < 0 ? 0 : Math.max(block[i], sky[i] - darkness);
    }
}
