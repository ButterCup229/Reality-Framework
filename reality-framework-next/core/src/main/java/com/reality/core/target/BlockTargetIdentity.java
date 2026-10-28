package com.reality.core.target;

import com.reality.core.rule.model.TargetKey;

import java.util.Locale;
import java.util.Objects;

/**
 * Pure Java identity for a specific world block position.
 * Encodes dimension and block coordinates into a stable {@link TargetKey}.
 */
public record BlockTargetIdentity(
        String dimensionNamespace,
        String dimensionPath,
        int x,
        int y,
        int z
) {

    public BlockTargetIdentity {
        Objects.requireNonNull(dimensionNamespace, "dimensionNamespace must not be null");
        Objects.requireNonNull(dimensionPath, "dimensionPath must not be null");
        dimensionNamespace = dimensionNamespace.toLowerCase(Locale.ROOT);
        dimensionPath = dimensionPath.toLowerCase(Locale.ROOT);
    }

    public static BlockTargetIdentity of(String dimensionNamespace, String dimensionPath, int x, int y, int z) {
        return new BlockTargetIdentity(dimensionNamespace, dimensionPath, x, y, z);
    }

    public static BlockTargetIdentity of(TargetKey dimensionKey, int x, int y, int z) {
        Objects.requireNonNull(dimensionKey, "dimensionKey must not be null");
        return new BlockTargetIdentity(dimensionKey.namespace(), dimensionKey.path(), x, y, z);
    }

    public TargetKey dimensionKey() {
        return TargetKey.of(dimensionNamespace, dimensionPath);
    }

    /**
     * Converts this block identity into a stable, platform-neutral INSTANCE TargetKey.
     * Example: {@code minecraft:overworld/10/64/-20}
     */
    public TargetKey toInstanceKey() {
        return TargetKey.of(dimensionNamespace, dimensionPath + "/" + x + "/" + y + "/" + z);
    }

    /**
     * Reconstructs a BlockTargetIdentity from an INSTANCE TargetKey.
     */
    public static BlockTargetIdentity fromInstanceKey(TargetKey instanceKey) {
        Objects.requireNonNull(instanceKey, "instanceKey must not be null");
        String path = instanceKey.path();
        String[] parts = path.split("/");
        if (parts.length < 4) {
            throw new IllegalArgumentException("Invalid block instance key format: " + instanceKey.asString());
        }

        try {
            int z = Integer.parseInt(parts[parts.length - 1]);
            int y = Integer.parseInt(parts[parts.length - 2]);
            int x = Integer.parseInt(parts[parts.length - 3]);

            StringBuilder dimPathBuilder = new StringBuilder();
            for (int i = 0; i < parts.length - 3; i++) {
                if (i > 0) {
                    dimPathBuilder.append('/');
                }
                dimPathBuilder.append(parts[i]);
            }
            return new BlockTargetIdentity(instanceKey.namespace(), dimPathBuilder.toString(), x, y, z);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid coordinate numbers in block instance key: " + instanceKey.asString(), e);
        }
    }

    public String asCoordinateString() {
        return dimensionNamespace + ":" + dimensionPath + "[" + x + "," + y + "," + z + "]";
    }
}