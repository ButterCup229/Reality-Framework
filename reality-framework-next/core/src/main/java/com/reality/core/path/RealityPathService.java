package com.reality.core.path;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Core interface for resolving and safely provisioning runtime directories.
 */
public interface RealityPathService {
    /**
     * Resolves the world Reality paths relative to the given world directory.
     */
    WorldPaths resolveWorldPaths(Path worldDir);

    /**
     * Resolves the client Reality paths relative to the given game directory.
     */
    ClientPaths resolveClientPaths(Path gameDir);

    /**
     * Ensures all necessary world Reality directories exist.
     */
    void ensureWorldDirectoriesExist(WorldPaths paths) throws IOException;

    /**
     * Ensures all necessary client Reality directories exist.
     */
    void ensureClientDirectoriesExist(ClientPaths paths) throws IOException;

    /**
     * Validates that targetPath is safely inside allowedRoot and strictly outside forbiddenPath.
     */
    void validatePathSafety(Path targetPath, Path allowedRoot, Path forbiddenPath);
}
