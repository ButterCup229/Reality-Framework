package com.reality.common.path;

import com.reality.core.path.ClientPaths;
import com.reality.core.path.WorldPaths;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DefaultRealityPathServiceTest {

    private DefaultRealityPathService pathService;

    @BeforeEach
    void setUp() {
        pathService = new DefaultRealityPathService();
    }

    @Test
    void testResolveAndEnsureWorldDirectories(@TempDir Path tempDir) throws IOException {
        Path worldDir = tempDir.resolve("world");
        Files.createDirectories(worldDir);

        WorldPaths paths = pathService.resolveWorldPaths(worldDir);
        assertNotNull(paths);
        assertEquals(worldDir.resolve("reality").toAbsolutePath(), paths.rootDir());
        assertEquals(worldDir.resolve("reality").resolve("data").toAbsolutePath(), paths.dataDir());
        assertEquals(worldDir.resolve("reality").resolve("assets").toAbsolutePath(), paths.assetsDir());
        assertEquals(worldDir.resolve("reality").resolve("backups").toAbsolutePath(), paths.backupsDir());

        pathService.ensureWorldDirectoriesExist(paths);

        assertTrue(Files.exists(paths.rootDir()));
        assertTrue(Files.exists(paths.dataDir()));
        assertTrue(Files.exists(paths.assetsDir()));
        assertTrue(Files.exists(paths.backupsDir()));
    }

    @Test
    void testResolveAndEnsureClientDirectories(@TempDir Path tempDir) throws IOException {
        Path gameDir = tempDir.resolve("gamedir");
        Files.createDirectories(gameDir);

        ClientPaths paths = pathService.resolveClientPaths(gameDir);
        assertNotNull(paths);
        assertEquals(gameDir.resolve("reality").toAbsolutePath(), paths.rootDir());
        assertEquals(gameDir.resolve("reality").resolve("assets").toAbsolutePath(), paths.assetsDir());
        assertEquals(gameDir.resolve("reality").resolve("cache").toAbsolutePath(), paths.cacheDir());
        assertEquals(gameDir.resolve("reality").resolve("logs").toAbsolutePath(), paths.logsDir());

        pathService.ensureClientDirectoriesExist(paths);

        assertTrue(Files.exists(paths.rootDir()));
        assertTrue(Files.exists(paths.assetsDir()));
        assertTrue(Files.exists(paths.cacheDir()));
        assertTrue(Files.exists(paths.logsDir()));
    }

    @Test
    void testPathSafetyForbiddenDirectory(@TempDir Path tempDir) {
        Path forbiddenSourceDir = tempDir.resolve("source_code");
        Path unsafeTargetPath = forbiddenSourceDir.resolve("reality_data");

        assertThrows(SecurityException.class, () ->
                pathService.validatePathSafety(unsafeTargetPath, null, forbiddenSourceDir));
    }

    @Test
    void testPathSafetyAllowedRootValidation(@TempDir Path tempDir) {
        Path allowedWorld = tempDir.resolve("world_dir");
        Path validPath = allowedWorld.resolve("reality").resolve("data");
        Path invalidOutsidePath = tempDir.resolve("other_folder").resolve("data");

        assertDoesNotThrow(() ->
                pathService.validatePathSafety(validPath, allowedWorld, null));

        assertThrows(SecurityException.class, () ->
                pathService.validatePathSafety(invalidOutsidePath, allowedWorld, null));
    }

    @Test
    void testEnsureWorldDirectoriesRejectsEscapingChildPath(@TempDir Path tempDir) {
        Path worldRoot = tempDir.resolve("world").resolve("reality");
        WorldPaths malformedPaths = new WorldPaths(
                worldRoot,
                tempDir.resolve("outside-data"),
                worldRoot.resolve("assets"),
                worldRoot.resolve("backups")
        );

        assertThrows(SecurityException.class, () -> pathService.ensureWorldDirectoriesExist(malformedPaths));
    }
}
