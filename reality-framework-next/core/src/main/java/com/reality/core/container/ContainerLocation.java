package com.reality.core.container;

import java.util.Objects;

/**
 * World coordinate and dimension representation for a physical container location.
 */
public record ContainerLocation(String dimension, int x, int y, int z) {

    public ContainerLocation {
        Objects.requireNonNull(dimension, "dimension must not be null");
    }

    public static ContainerLocation of(String dimension, int x, int y, int z) {
        return new ContainerLocation(dimension, x, y, z);
    }

    public String asKey() {
        return dimension + ":" + x + "," + y + "," + z;
    }
}
