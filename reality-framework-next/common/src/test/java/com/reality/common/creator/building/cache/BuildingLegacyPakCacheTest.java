package com.reality.common.creator.building.cache;

import com.reality.common.creator.building.storage.BuildingPreparedPak;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Removing light preprocessing must not invalidate already stored structural blobs. */
class BuildingLegacyPakCacheTest {
    @TempDir Path root;

    @Test void oldPakMetadataIsIgnoredWhileContentHeightAndCleanupRemainValid() throws Exception {
        var cells = new String[4096]; Arrays.fill(cells, "minecraft:air");
        cells[32] = "minecraft:stone";
        var blob = new BuildingCacheBlob(cells, new BitSet());
        byte[] body = blob.encode(); String hash = BuildingCacheBlob.hash(body);
        var heights = BuildingSliceHeights.create(blob, new byte[]{0, 0, 15});
        var cache = new BuildingDiskCache(root, "a".repeat(64), "b".repeat(64));
        cache.put(hash, body);
        var file = root.resolve("a".repeat(64)).resolve("b".repeat(64)).resolve(hash + ".rfc");
        byte[] height = heights.encode(hash);
        // Opaque former auxiliary frame, deliberately not a valid lighting snapshot.
        byte[] oldSky = {0x52, 0x46, 0x4c, 0x31, 7, 8, 9};
        Files.write(file, BuildingPreparedPak.encodeSmall(Map.of(hash, body,
                BuildingPreparedPak.hash(height), height, BuildingPreparedPak.hash(oldSky), oldSky)));
        try (var pak = new BuildingPreparedPak(file)) {
            assertEquals(3, pak.hashes().size()); assertArrayEquals(body, pak.read(List.of(hash)).get(hash));
        }
        cache = new BuildingDiskCache(root, "a".repeat(64), "b".repeat(64));
        var read = cache.readEntry(hash);
        assertArrayEquals(body, read.content()); assertArrayEquals(height, read.heightIndex());
        cache.put(hash, body, heights);
        assertFalse(BuildingPreparedPak.isPak(Files.readAllBytes(file)), "new writes omit former light frame");
        assertArrayEquals(body, cache.read(hash));
        assertFalse(cache.removeApproved(hash, Set.of(hash))); assertTrue(cache.removeApproved(hash, Set.of()));
        assertNull(cache.read(hash));
    }

    @Test void localPakRejectsDamagedDirectoryFramesAndUnboundedInput() throws Exception {
        byte[] a={1,2,3}, b={4,5,6};
        byte[] encoded=BuildingPreparedPak.encodeSmall(Map.of(BuildingPreparedPak.hash(a),a,BuildingPreparedPak.hash(b),b));
        assertEquals(2,BuildingPreparedPak.decodeSmall(encoded).size());
        var damaged=encoded.clone();damaged[damaged.length-1]^=1;
        assertThrows(IOException.class,()->BuildingPreparedPak.decodeSmall(damaged));
        var offset=encoded.clone();offset[12+32+7]++;
        assertThrows(IOException.class,()->BuildingPreparedPak.decodeSmall(offset));
        assertThrows(IOException.class,()->BuildingPreparedPak.decodeSmall(Arrays.copyOf(encoded,encoded.length+1)));
        assertThrows(IOException.class,()->BuildingPreparedPak.decodeSmall(new byte[900000]));
        assertThrows(IOException.class,()->BuildingPreparedPak.encodeSmall(Map.of("a".repeat(64),a)));
    }
}
