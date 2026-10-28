package com.reality.neoforge;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.metadata.RealityVersions;
import com.reality.core.path.ClientPaths;
import com.reality.neoforge.path.NeoForgePathProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ModMetadataTest {

    @Test
    void testModIdMatchesSpecification() {
        assertEquals("reality", RealityMod.MOD_ID);
    }

    @Test
    void testVersionsAreConsistent() {
        assertNotNull(RealityVersions.CURRENT);
        assertEquals("0.1.0", RealityVersions.PROGRAM_VERSION);
        assertEquals(1, RealityVersions.DATA_VERSION);
    }

    @Test
    void testProcessedModMetadataUsesCentralProgramVersion() throws IOException {
        try (InputStream input = ModMetadataTest.class.getResourceAsStream("/META-INF/neoforge.mods.toml")) {
            assertNotNull(input);
            String metadata = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(metadata.contains("version=\"" + RealityVersions.PROGRAM_VERSION + "\""));
            assertTrue(metadata.contains("modId=\"reality\""));
        }
    }

    @Test
    void testPlatformBridgeProvisionsClientBoundary(@TempDir Path tempDir) throws IOException {
        NeoForgePathProvider provider = new NeoForgePathProvider(new DefaultRealityPathService());

        ClientPaths paths = provider.provisionClientDirectories(tempDir);

        assertTrue(java.nio.file.Files.isDirectory(paths.assetsDir()));
        assertTrue(java.nio.file.Files.isDirectory(paths.cacheDir()));
        assertTrue(java.nio.file.Files.isDirectory(paths.logsDir()));
    }
}
