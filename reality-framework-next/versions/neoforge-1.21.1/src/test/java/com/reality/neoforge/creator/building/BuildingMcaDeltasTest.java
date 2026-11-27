package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.*;
import com.reality.common.creator.building.storage.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Native RegionFile regressions; no game, native DirectStorage DLL or live save. */
class BuildingMcaDeltasTest {
    @TempDir Path directory;
    private static final BuildingDeltaFiles.Column COLUMN = new BuildingDeltaFiles.Column(0, 0);

    @Test void incompressibleLargeColumnSpillsAndRoundTripsWithoutReadMutation() throws Exception {
        Path generation = directory.resolve("large");byte[] payload = new byte[2 * 1024 * 1024];
        new Random(0x52464431).nextBytes(payload);String hash = BuildingPreparedPak.hash(payload);
        try (var writer = new BuildingMcaDeltas(generation, true)) { writer.write(COLUMN, Map.of(hash, payload)); }
        Path spill = generation.resolve("c.0.0.mcc"),region = generation.resolve("r.0.0.mca");
        assertTrue(Files.isRegularFile(spill, LinkOption.NOFOLLOW_LINKS));assertTrue(Files.size(spill) > 1024 * 1024);
        byte[] spillBefore = Files.readAllBytes(spill),regionBefore = Files.readAllBytes(region);
        try (var reader = new BuildingMcaDeltas(generation, false)) { assertArrayEquals(payload, reader.read(COLUMN).get(hash)); }
        assertArrayEquals(spillBefore, Files.readAllBytes(spill));assertArrayEquals(regionBefore, Files.readAllBytes(region));
    }
    @Test void malformedLengthsAreRejectedWithoutPaddingOrChangingOriginal() throws Exception {
        for (int length : new int[]{0, 1, 4096, 8191, 8193, 12287}) {
            Path generation = Files.createDirectory(directory.resolve("length-" + length));
            Path region = Files.write(generation.resolve("r.0.0.mca"), new byte[length]);
            assertRejectedWithoutMutation(generation, region);
        }
    }
    @Test void truncatedNativeRegionReadDoesNotPadItBack() throws Exception {
        Path generation = directory.resolve("truncated");byte[] payload = new byte[]{1, 2, 3, 4};
        try (var writer = new BuildingMcaDeltas(generation, true)) {
            writer.write(COLUMN, Map.of(BuildingPreparedPak.hash(payload), payload));
        }
        Path region = generation.resolve("r.0.0.mca");byte[] valid = Files.readAllBytes(region);
        assertTrue(valid.length >= 12288);assertEquals(0, valid.length % 4096);
        Files.write(region, Arrays.copyOf(valid, valid.length - 1));assertRejectedWithoutMutation(generation, region);
    }
    @Test void alignedInvalidOffsetsAreNotRepairedOnDisk() throws Exception {
        Path generation = Files.createDirectory(directory.resolve("bad-offset"));byte[] header = new byte[8192];
        ByteBuffer.wrap(header).putInt(0x101); // overlaps the header; native constructor clears only its in-memory offset
        Path region = Files.write(generation.resolve("r.0.0.mca"), header);
        assertRejectedWithoutMutation(generation, region);
    }
    @Test void missingRegionReadDoesNotCreateAFile() throws Exception {
        Path generation = Files.createDirectory(directory.resolve("missing"));
        try (var reader = new BuildingMcaDeltas(generation, false)) { assertThrows(IOException.class, () -> reader.read(COLUMN)); }
        try (var paths = Files.list(generation)) { assertEquals(0, paths.count()); }
    }
    private void assertRejectedWithoutMutation(Path generation, Path region) throws Exception {
        Files.setLastModifiedTime(region, FileTime.fromMillis(1_600_000_000_000L));
        FileTime modified = Files.getLastModifiedTime(region);byte[] before = Files.readAllBytes(region);
        try (var reader = new BuildingMcaDeltas(generation, false)) { assertThrows(IOException.class, () -> reader.read(COLUMN)); }
        assertArrayEquals(before, Files.readAllBytes(region));assertEquals(modified, Files.getLastModifiedTime(region));
    }
    @Test void removedSpillPreventsWriterCloseFromSucceeding() throws Exception {
        Path generation = directory.resolve("removed-spill");var writer = new BuildingMcaDeltas(generation, true);
        byte[] payload = new byte[2 * 1024 * 1024];new Random(17).nextBytes(payload);
        writer.write(COLUMN, Map.of(BuildingPreparedPak.hash(payload), payload));
        Path spill = generation.resolve("c.0.0.mcc");assertTrue(Files.isRegularFile(spill));Files.delete(spill);
        assertThrows(IOException.class, writer::close);
    }
    @Test void unsafeSpillCloseFailurePreservesCommittedManifest() throws Exception {
        var box = new BuildingScene.Box(new BuildingScene.Pos(0, 0, 0), new BuildingScene.Pos(15, 15, 15));
        var config = new BuildingScene.Config(UUID.randomUUID().toString(), "spill safety", "minecraft:overworld", box, 0, List.of());
        var before = BuildingScene.Recording.empty(config).edit("base", new BuildingScene.Pos(1, 2, 3), "minecraft:air", "minecraft:stone");
        var initial = new BuildingSceneStore.Entry(1, before, before, true);
        new BuildingHybridStorage(directory, BuildingMcaDeltas::new).write(initial);
        Path manifest = directory.resolve(config.id() + ".json");byte[] committed = Files.readAllBytes(manifest);
        BuildingDeltaFiles.Factory sabotaged = (path, writing) -> {
            var files = new BuildingMcaDeltas(path, writing);
            return new BuildingDeltaFiles() {
                public Map<String,byte[]> read(Column column) throws IOException { return files.read(column); }
                public void write(Column column, Map<String,byte[]> contents) throws IOException { files.write(column, contents); }
                public void close() throws IOException {
                    if (writing) Files.createDirectory(path.resolve("c.0.0.mcc"));
                    files.close();
                }
            };
        };
        var storage = new BuildingHybridStorage(directory, sabotaged);storage.read(manifest);
        var after = before.edit("base", new BuildingScene.Pos(1, 2, 3), "minecraft:air", "minecraft:glass");
        assertThrows(IOException.class, () -> storage.write(new BuildingSceneStore.Entry(2, after, after, true)));
        assertArrayEquals(committed, Files.readAllBytes(manifest));
        assertEquals(initial, new BuildingHybridStorage(directory, BuildingMcaDeltas::new).read(manifest));
    }
}
