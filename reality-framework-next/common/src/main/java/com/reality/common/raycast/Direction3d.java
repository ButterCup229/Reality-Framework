package com.reality.common.raycast;

import com.reality.core.realityobject.Vector3d;

/**
 * Pure Java 6-direction enum representing 3D unit normal axes.
 */
public enum Direction3d {
    DOWN(0, -1, 0),
    UP(0, 1, 0),
    NORTH(0, 0, -1),
    SOUTH(0, 0, 1),
    WEST(-1, 0, 0),
    EAST(1, 0, 0);

    private final int normalX;
    private final int normalY;
    private final int normalZ;
    private final Vector3d normal;

    Direction3d(int normalX, int normalY, int normalZ) {
        this.normalX = normalX;
        this.normalY = normalY;
        this.normalZ = normalZ;
        this.normal = new Vector3d(normalX, normalY, normalZ);
    }

    public int normalX() {
        return normalX;
    }

    public int normalY() {
        return normalY;
    }

    public int normalZ() {
        return normalZ;
    }

    public Vector3d normal() {
        return normal;
    }

    public Direction3d opposite() {
        return switch (this) {
            case DOWN -> UP;
            case UP -> DOWN;
            case NORTH -> SOUTH;
            case SOUTH -> NORTH;
            case WEST -> EAST;
            case EAST -> WEST;
        };
    }
}
