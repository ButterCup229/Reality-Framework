package com.reality.common.spatial;

import java.util.Objects;

/**
 * Immutable 2D chunk coordinate key representing a 16x16 horizontal cell.
 */
public record ChunkPos2D(int chunkX, int chunkZ) implements Comparable<ChunkPos2D> {

    public static ChunkPos2D fromBlockCoords(int blockX, int blockZ) {
        return new ChunkPos2D(blockX >> 4, blockZ >> 4);
    }

    public static ChunkPos2D fromWorldCoords(double x, double z) {
        return new ChunkPos2D((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
    }

    public int minBlockX() {
        return chunkX << 4;
    }

    public int maxBlockX() {
        return (chunkX << 4) + 15;
    }

    public int minBlockZ() {
        return chunkZ << 4;
    }

    public int maxBlockZ() {
        return (chunkZ << 4) + 15;
    }

    public long asLong() {
        return (((long) chunkX) << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    public static ChunkPos2D fromLong(long packed) {
        return new ChunkPos2D((int) (packed >> 32), (int) packed);
    }

    public int chebyshevDistance(ChunkPos2D other) {
        Objects.requireNonNull(other, "other must not be null");
        return Math.max(Math.abs(chunkX - other.chunkX), Math.abs(chunkZ - other.chunkZ));
    }

    public double euclideanDistanceSq(ChunkPos2D other) {
        Objects.requireNonNull(other, "other must not be null");
        double dx = this.chunkX - other.chunkX;
        double dz = this.chunkZ - other.chunkZ;
        return dx * dx + dz * dz;
    }

    @Override
    public int compareTo(ChunkPos2D o) {
        int cmp = Integer.compare(this.chunkX, o.chunkX);
        return cmp != 0 ? cmp : Integer.compare(this.chunkZ, o.chunkZ);
    }

    @Override
    public String toString() {
        return "[" + chunkX + ", " + chunkZ + "]";
    }
}
