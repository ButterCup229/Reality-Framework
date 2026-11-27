package com.reality.common.creator.building.cache;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class BuildingSectionInputsTest {
    private static final String AIR = "minecraft:air";
    private static final String STONE = "minecraft:stone";
    private static final String ENDPOINT = "a".repeat(64), WORLD = "b".repeat(64);

    @Test void groupedInputsPreserveEveryNativeAndManagedPosition() throws IOException {
        var stone = new BitSet(4096);
        for (int i = 0; i < 2048; i += 2) stone.set(i);
        var ownedAir = new BitSet(4096);
        ownedAir.set(3000, 3500);
        var source = BuildingSectionInputs.groups(List.of(new BuildingSectionInputs.Group(STONE, stone, true),
                new BuildingSectionInputs.Group(AIR, ownedAir, true)), AIR);
        var decoded = BuildingCacheBlob.decode(source);
        var cooked = BuildingCacheBlob.decodeCached(source, decoded.encodeMaterialized());
        for (int i = 0; i < 4096; i++) {
            assertEquals(stone.get(i) ? STONE : AIR, cooked.state(i));
            assertEquals(stone.get(i) || ownedAir.get(i), cooked.managed(i));
        }
        assertArrayEquals(source, cooked.encode());
    }

    @Test void rejectsIncompleteOverlappingOrInvalidGeometry() throws IOException {
        var mask = new BitSet(4096);
        mask.set(0, 2);
        var group = new BuildingSectionInputs.Group(STONE, mask, true);
        var incomplete = BuildingSectionInputs.groups(List.of(group), null);
        var overlap = BuildingSectionInputs.groups(List.of(group, group), AIR);
        assertThrows(IOException.class, () -> BuildingCacheBlob.decode(incomplete));
        assertThrows(IOException.class, () -> BuildingCacheBlob.decode(overlap));
        var reversed = BuildingSectionInputs.rectangle(STONE, (0x200 << 12) | 0x100, AIR);
        assertThrows(IOException.class, () -> BuildingCacheBlob.decode(reversed));
        var full = BuildingSectionInputs.rectangle(STONE, 4095, null);
        assertThrows(IOException.class, () -> BuildingCacheBlob.decode(Arrays.copyOf(full, full.length + 1)));
    }

    @Test void failedDerivedChecksumOnlyRebuildsFromVerifiedSource(@TempDir Path root) throws IOException {
        var cache = new BuildingDiskCache(root, ENDPOINT, WORLD);
        var source = BuildingSectionInputs.rectangle(STONE, 0x211, AIR);
        var hash = BuildingCacheBlob.hash(source);
        cache.put(hash, source);
        var reopened = new BuildingDiskCache(root, ENDPOINT, WORLD);
        var entry = reopened.readEntry(hash);
        assertNotNull(entry.compiled());
        var path = root.resolve(ENDPOINT).resolve(WORLD).resolve(hash + ".rfc");
        var bytes = Files.readAllBytes(path);
        bytes[48 + source.length] ^= 1;
        Files.write(path, bytes);
        var repair = reopened.readEntry(hash);
        assertNull(repair.compiled());
        var decoded = BuildingCacheBlob.decodeCached(repair.content(), repair.compiled());
        assertTrue(decoded.managed(0x211));
        assertFalse(decoded.managed(0x212));
        assertEquals(STONE, decoded.state(0x211));
        assertEquals(AIR, decoded.state(0x212));
        reopened.put(hash, repair.content());
        assertNotNull(reopened.readEntry(hash).compiled());
        bytes = Files.readAllBytes(path);
        bytes[16] ^= 1;
        Files.write(path, bytes);
        assertThrows(IOException.class, () -> reopened.readEntry(hash));
    }

    @Test void simultaneousReadersSeeCompleteFilesDuringReplacement(@TempDir Path root) throws Exception {
        var cache = new BuildingDiskCache(root, ENDPOINT, WORLD);
        var input = BuildingSectionInputs.rectangle(AIR, -1, null);
        var hash = BuildingCacheBlob.hash(input);
        cache.put(hash, input);
        try (var pool = Executors.newFixedThreadPool(4)) {
            Callable<Void> read = () -> {
                for (int i = 0; i < 24; i++) {
                    var entry = cache.readEntry(hash);
                    assertArrayEquals(input, entry.content());
                    assertNotNull(entry.compiled());
                    assertFalse(BuildingCacheBlob.decodeCached(input, entry.compiled()).managed(0));
                }
                return null;
            };
            Callable<Void> replace = () -> {
                for (int i = 0; i < 12; i++) cache.put(hash, input);
                return null;
            };
            for (var result : pool.invokeAll(List.of(read, read, read, replace))) result.get();
        }
    }
}
