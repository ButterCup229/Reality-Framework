package com.reality.core.path;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Resolved paths for client-side runtime resources and caches.
 *
 * <pre>
 * client_root/reality/
 *   ├── assets/ (client-local user assets)
 *   ├── cache/  (downloaded or generated cache, safe to delete)
 *   └── logs/   (reality debug and migration logs)
 * </pre>
 */
public record ClientPaths(
        Path rootDir,
        Path assetsDir,
        Path cacheDir,
        Path logsDir
) {
    public ClientPaths {
        Objects.requireNonNull(rootDir, "rootDir must not be null");
        Objects.requireNonNull(assetsDir, "assetsDir must not be null");
        Objects.requireNonNull(cacheDir, "cacheDir must not be null");
        Objects.requireNonNull(logsDir, "logsDir must not be null");
    }
}
