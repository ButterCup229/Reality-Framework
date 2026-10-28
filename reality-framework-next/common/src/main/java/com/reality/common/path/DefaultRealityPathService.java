package com.reality.common.path;

import com.reality.core.path.ClientPaths;
import com.reality.core.path.RealityPathService;
import com.reality.core.path.WorldPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Standard cross-loader implementation of RealityPathService.
 * Enforces directory isolation and safety checks against path traversal or source directory contamination.
 */
public class DefaultRealityPathService implements RealityPathService {

    public static final String REALITY_DIR_NAME = "reality";
    public static final String DATA_DIR_NAME = "data";
    public static final String ASSETS_DIR_NAME = "assets";
    public static final String BACKUPS_DIR_NAME = "backups";
    public static final String CACHE_DIR_NAME = "cache";
    public static final String LOGS_DIR_NAME = "logs";

    @Override
    public WorldPaths resolveWorldPaths(Path worldDir) {
        Objects.requireNonNull(worldDir, "worldDir must not be null");
        Path root = worldDir.resolve(REALITY_DIR_NAME).normalize().toAbsolutePath();
        Path data = root.resolve(DATA_DIR_NAME).normalize();
        Path assets = root.resolve(ASSETS_DIR_NAME).normalize();
        Path backups = root.resolve(BACKUPS_DIR_NAME).normalize();
        return new WorldPaths(root, data, assets, backups);
    }

    @Override
    public ClientPaths resolveClientPaths(Path gameDir) {
        Objects.requireNonNull(gameDir, "gameDir must not be null");
        Path root = gameDir.resolve(REALITY_DIR_NAME).normalize().toAbsolutePath();
        Path assets = root.resolve(ASSETS_DIR_NAME).normalize();
        Path cache = root.resolve(CACHE_DIR_NAME).normalize();
        Path logs = root.resolve(LOGS_DIR_NAME).normalize();
        return new ClientPaths(root, assets, cache, logs);
    }

    @Override
    public void ensureWorldDirectoriesExist(WorldPaths paths) throws IOException {
        Objects.requireNonNull(paths, "paths must not be null");
        validateWorldPathContract(paths);
        Files.createDirectories(paths.rootDir());
        Files.createDirectories(paths.dataDir());
        Files.createDirectories(paths.assetsDir());
        Files.createDirectories(paths.backupsDir());
    }

    @Override
    public void ensureClientDirectoriesExist(ClientPaths paths) throws IOException {
        Objects.requireNonNull(paths, "paths must not be null");
        validateClientPathContract(paths);
        Files.createDirectories(paths.rootDir());
        Files.createDirectories(paths.assetsDir());
        Files.createDirectories(paths.cacheDir());
        Files.createDirectories(paths.logsDir());
    }

    @Override
    public void validatePathSafety(Path targetPath, Path allowedRoot, Path forbiddenPath) {
        Objects.requireNonNull(targetPath, "targetPath must not be null");
        Path normalizedTarget = targetPath.normalize().toAbsolutePath();

        if (forbiddenPath != null) {
            Path normalizedForbidden = forbiddenPath.normalize().toAbsolutePath();
            if (normalizedTarget.startsWith(normalizedForbidden)) {
                throw new SecurityException("Access denied: target path '" + normalizedTarget
                        + "' must not be inside forbidden directory '" + normalizedForbidden + "'");
            }
        }

        if (allowedRoot != null) {
            Path normalizedAllowed = allowedRoot.normalize().toAbsolutePath();
            if (!normalizedTarget.startsWith(normalizedAllowed)) {
                throw new SecurityException("Access denied: target path '" + normalizedTarget
                        + "' is outside allowed root '" + normalizedAllowed + "'");
            }
        }
    }

    private static void validateWorldPathContract(WorldPaths paths) {
        Path root = normalized(paths.rootDir());
        validateDirectChild(paths.dataDir(), root, DATA_DIR_NAME);
        validateDirectChild(paths.assetsDir(), root, ASSETS_DIR_NAME);
        validateDirectChild(paths.backupsDir(), root, BACKUPS_DIR_NAME);
    }

    private static void validateClientPathContract(ClientPaths paths) {
        Path root = normalized(paths.rootDir());
        validateDirectChild(paths.assetsDir(), root, ASSETS_DIR_NAME);
        validateDirectChild(paths.cacheDir(), root, CACHE_DIR_NAME);
        validateDirectChild(paths.logsDir(), root, LOGS_DIR_NAME);
    }

    private static void validateDirectChild(Path child, Path root, String expectedName) {
        Path expected = root.resolve(expectedName).normalize();
        if (!normalized(child).equals(expected)) {
            throw new SecurityException("Reality runtime path must be exactly '" + expected + "' but was '"
                    + normalized(child) + "'");
        }
    }

    private static Path normalized(Path path) {
        return path.normalize().toAbsolutePath();
    }
}
