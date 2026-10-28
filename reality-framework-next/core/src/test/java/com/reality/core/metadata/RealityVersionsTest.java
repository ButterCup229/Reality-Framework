package com.reality.core.metadata;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RealityVersionsTest {

    @Test
    void testVersionConstantsNotNull() {
        assertNotNull(RealityVersions.PROGRAM_VERSION);
        assertNotNull(RealityVersions.MC_ADAPTER_VERSION);
        assertTrue(RealityVersions.DATA_VERSION >= 1);
        assertTrue(RealityVersions.PROTOCOL_VERSION >= 1);
        assertTrue(RealityVersions.RESOURCE_FORMAT_VERSION >= 1);
    }

    @Test
    void testCurrentMetadataMatchesConstants() {
        VersionMetadata meta = RealityVersions.CURRENT;
        assertEquals(RealityVersions.PROGRAM_VERSION, meta.programVersion());
        assertEquals(RealityVersions.DATA_VERSION, meta.dataVersion());
        assertEquals(RealityVersions.PROTOCOL_VERSION, meta.protocolVersion());
        assertEquals(RealityVersions.RESOURCE_FORMAT_VERSION, meta.resourceFormatVersion());
        assertEquals(RealityVersions.MC_ADAPTER_VERSION, meta.mcAdapterVersion());
    }

    @Test
    void testInvalidMetadataThrowsException() {
        assertThrows(NullPointerException.class, () ->
                new VersionMetadata(null, 1, 1, 1, "test"));
        assertThrows(NullPointerException.class, () ->
                new VersionMetadata("0.1.0", 1, 1, 1, null));
        assertThrows(IllegalArgumentException.class, () ->
                new VersionMetadata("", 1, 1, 1, "test"));
        assertThrows(IllegalArgumentException.class, () ->
                new VersionMetadata("0.1.0", 1, 1, 1, " "));
        assertThrows(IllegalArgumentException.class, () ->
                new VersionMetadata("0.1.0", 0, 1, 1, "test"));
        assertThrows(IllegalArgumentException.class, () ->
                new VersionMetadata("0.1.0", 1, -1, 1, "test"));
        assertThrows(IllegalArgumentException.class, () ->
                new VersionMetadata("0.1.0", 1, 1, 0, "test"));
    }
}
