package com.reality.core.path;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Resolved paths for a world/save runtime data boundary.
 *
 * <pre>
 * world_root/reality/
 *   ├── data/    (variable states, rules, reality objects)
 *   ├── assets/  (world-scoped textures, models, audio)
 *   └── backups/ (snapshots created before migration)
 * </pre>
 */
public record WorldPaths(
        Path rootDir,
        Path dataDir,
        Path assetsDir,
        Path backupsDir
) {
    public WorldPaths {
        Objects.requireNonNull(rootDir, "rootDir must not be null");
        Objects.requireNonNull(dataDir, "dataDir must not be null");
        Objects.requireNonNull(assetsDir, "assetsDir must not be null");
        Objects.requireNonNull(backupsDir, "backupsDir must not be null");
    }
}
