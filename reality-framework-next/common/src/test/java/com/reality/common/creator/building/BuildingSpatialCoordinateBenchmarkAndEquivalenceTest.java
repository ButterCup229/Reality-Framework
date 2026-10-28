package com.reality.common.creator.building;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Strict equivalence and microbenchmark suite for:
 * 1. BuildingScene.Pos.parse (zero-intermediate-allocation strict coordinate parser)
 * 2. BuildingCellMap.with (consecutive section key & group reference reuse)
 * 3. BuildingSceneDisk compact serialization & disk roundtrip
 *
 * Baseline implementation reference commit:
 * 7a7e61c834ff47ff6d3928c158edf4d576b536a0 (master, phase1-baseline)
 */
class BuildingSpatialCoordinateBenchmarkAndEquivalenceTest {

    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    private static long allocatedBytes() {
        return THREADS.isThreadAllocatedMemorySupported() && THREADS.isThreadAllocatedMemoryEnabled()
                ? THREADS.getThreadAllocatedBytes(Thread.currentThread().threadId())
                : -1L;
    }

    // =========================================================================
    // Exact baseline implementation from git show 7a7e61c834ff47ff6d3928c158edf4d576b536a0
    // =========================================================================

    /**
     * Source: 7a7e61c834ff47ff6d3928c158edf4d576b536a0:common/src/main/java/com/reality/common/creator/BuildingScene.java#L15
     */
    private static BuildingScene.Pos baselineParsePos(String key) {
        var v = key.split(",", -1);
        if (v.length != 3) throw new IllegalArgumentException("建筑坐标无效");
        var p = new BuildingScene.Pos(Integer.parseInt(v[0]), Integer.parseInt(v[1]), Integer.parseInt(v[2]));
        if (!p.key().equals(key)) throw new IllegalArgumentException("建筑坐标格式无效");
        return p;
    }

    /**
     * Source: 7a7e61c834ff47ff6d3928c158edf4d576b536a0:common/src/main/java/com/reality/common/creator/BuildingCellMap.java#L14
     */
    private static String baselineSection(String key) {
        var p = baselineParsePos(key);
        return (p.x() >> 4) + "," + (p.y() >> 4) + "," + (p.z() >> 4);
    }

    /**
     * Exact baseline grouping logic from BuildingCellMap.java#L25-L27
     */
    private static Map<String, Map<String, BuildingScene.Cell>> baselineGroupChanges(Map<String, BuildingScene.Cell> changes) {
        var grouped = new HashMap<String, Map<String, BuildingScene.Cell>>();
        for (var e : changes.entrySet()) {
            grouped.computeIfAbsent(baselineSection(e.getKey()), k -> new HashMap<>())
                    .put(e.getKey(), Objects.requireNonNull(e.getValue()));
        }
        return grouped;
    }

    /**
     * Fast grouping logic matching BuildingCellMap.java#L26-L42
     */
    private static Map<String, Map<String, BuildingScene.Cell>> fastGroupChanges(Map<String, BuildingScene.Cell> changes) {
        var grouped = new HashMap<String, Map<String, BuildingScene.Cell>>();
        String lastSec = null; Map<String, BuildingScene.Cell> lastGrp = null;
        int lastSx = Integer.MIN_VALUE, lastSy = Integer.MIN_VALUE, lastSz = Integer.MIN_VALUE;
        for (var e : changes.entrySet()) {
            var k = e.getKey();
            var p = BuildingScene.Pos.parse(k);
            var v = Objects.requireNonNull(e.getValue());
            int sx = p.x() >> 4, sy = p.y() >> 4, sz = p.z() >> 4;
            Map<String, BuildingScene.Cell> grp;
            if (lastSec != null && sx == lastSx && sy == lastSy && sz == lastSz) {
                grp = lastGrp;
            } else {
                String sec = BuildingCellMap.section(sx, sy, sz);
                grp = grouped.computeIfAbsent(sec, s -> new HashMap<>());
                lastSec = sec; lastGrp = grp; lastSx = sx; lastSy = sy; lastSz = sz;
            }
            grp.put(k, v);
        }
        return grouped;
    }

    // =========================================================================
    // 1. Strict Pos.parse Equivalence & getClass() Exception Testing
    // =========================================================================

    @Test
    void testPosParseValidCoordinatesEquivalence() {
        var rng = new Random(42);
        // Test edge values
        int[] xValues = {0, 1, -1, 15, -16, 255, -256, 30_000_000, -30_000_000};
        int[] yValues = {0, 1, -1, 64, -64, 2047, -2048};
        int[] zValues = {0, 1, -1, 15, -16, 255, -256, 30_000_000, -30_000_000};

        for (int x : xValues) {
            for (int y : yValues) {
                for (int z : zValues) {
                    String key = x + "," + y + "," + z;
                    BuildingScene.Pos baseline = baselineParsePos(key);
                    BuildingScene.Pos fast = BuildingScene.Pos.parse(key);
                    assertEquals(baseline, fast, "Mismatch on: " + key);
                    assertEquals(x, fast.x());
                    assertEquals(y, fast.y());
                    assertEquals(z, fast.z());
                }
            }
        }

        // 10,000 random coordinates
        for (int i = 0; i < 10000; i++) {
            int x = rng.nextInt(60_000_001) - 30_000_000;
            int y = rng.nextInt(4096) - 2048;
            int z = rng.nextInt(60_000_001) - 30_000_000;
            String key = x + "," + y + "," + z;
            BuildingScene.Pos baseline = baselineParsePos(key);
            BuildingScene.Pos fast = BuildingScene.Pos.parse(key);
            assertEquals(baseline, fast);
        }
    }

    @Test
    void testPosParseMalformedInputsExactClassAndOrder() {
        String[] malformed = {
                // Wrong comma counts -> IllegalArgumentException("建筑坐标无效")
                "", "1", "1,2", "1,2,3,4", "1,2,3,4,5",
                // Empty segments -> NumberFormatException
                ",,", ",1,2", "1,,2", "1,2,", ",,",
                // Letters & non-numeric -> NumberFormatException
                "abc,0,0", "0,abc,0", "0,0,abc", "a,b,c", "1,b,3", "1,2,c",
                // Numeric overflow -> NumberFormatException
                "99999999999999999999,0,0", "-99999999999999999999,0,0",
                "0,99999999999999999999,0", "0,-99999999999999999999,0",
                "0,0,99999999999999999999", "0,0,-99999999999999999999",
                // Unicode full-width digits -> NumberFormatException
                "１,0,0", "0,２,0", "0,0,３",
                // Floats & punctuation -> NumberFormatException
                "1.0,2,3", "1,2.0,3", "1,2,3.0", " 1,2,3", "1, 2,3", "1,2, 3", "1,2,3 ",
                // Non-canonical integer representation -> IllegalArgumentException("建筑坐标格式无效")
                "+1,2,3", "1,+2,3", "1,2,+3",
                "01,2,3", "1,02,3", "1,2,03",
                "-0,2,3", "1,-0,3", "1,2,-0",
                "-01,2,3", "1,-02,3", "1,2,-03",
                // Double signs & misplaced signs
                "--1,2,3", "1--2,3", "1,2,3-", "+-1,2,3",
                // Leading zero followed by letters -> NumberFormatException
                "0a,1,2", "1,0a,2", "1,2,0a",
                // Coordinate out of valid range -> IllegalArgumentException("建筑坐标超出有效范围")
                "30000001,0,0", "-30000001,0,0", "0,2048,0", "0,-2049,0", "0,0,30000001", "0,0,-30000001",
                // Combinations: first coordinate invalid AND second invalid (check first throws)
                "abc,def,ghi", "+1,abc,0", "0,abc,def", "01,02,03",
                // Null
                null
        };

        for (String input : malformed) {
            Throwable baselineEx = null;
            try {
                if (input == null) baselineParsePos(null);
                else baselineParsePos(input);
            } catch (Throwable t) {
                baselineEx = t;
            }

            Throwable fastEx = null;
            try {
                if (input == null) BuildingScene.Pos.parse(null);
                else BuildingScene.Pos.parse(input);
            } catch (Throwable t) {
                fastEx = t;
            }

            assertNotNull(baselineEx, "Baseline did not fail on: " + input);
            assertNotNull(fastEx, "Fast did not fail on: " + input);

            // Exact getClass() comparison
            assertEquals(baselineEx.getClass(), fastEx.getClass(),
                    "Exception class mismatch for input: '" + input + "'");

            // For non-NumberFormatException IllegalArgumentException, compare exact message
            if (baselineEx instanceof IllegalArgumentException && !(baselineEx instanceof NumberFormatException)) {
                assertEquals(baselineEx.getMessage(), fastEx.getMessage(),
                        "Exception message mismatch for input: '" + input + "'");
            }
        }
    }

    // =========================================================================
    // 2. BuildingCellMap.with Equivalence & Exception Order
    // =========================================================================

    @Test
    void testCellMapWithInvalidKeyAndNullValueExceptionOrder() {
        var base = BuildingCellMap.copyOf(Map.of());

        // 1. Invalid key + null value:
        // Baseline executes section(e.getKey()) first, which fails with NumberFormatException / IllegalArgumentException.
        // It must NOT execute Objects.requireNonNull(e.getValue()) first.
        var changesWithBadKey = new LinkedHashMap<String, BuildingScene.Cell>();
        changesWithBadKey.put("invalid_coord", null);

        Throwable baselineEx = null;
        try {
            baselineGroupChanges(changesWithBadKey);
        } catch (Throwable t) {
            baselineEx = t;
        }

        Throwable fastEx = null;
        try {
            base.with(changesWithBadKey, false);
        } catch (Throwable t) {
            fastEx = t;
        }

        assertNotNull(baselineEx);
        assertNotNull(fastEx);
        assertEquals(baselineEx.getClass(), fastEx.getClass(),
                "Exception class mismatch on invalid key + null value");

        // 2. Valid key + null value:
        // Must throw NullPointerException
        var changesWithValidKey = new LinkedHashMap<String, BuildingScene.Cell>();
        changesWithValidKey.put("0,64,0", null);

        assertThrows(NullPointerException.class, () -> base.with(changesWithValidKey, false));
    }

    @Test
    void testCellMapEquivalenceAcrossSections() {
        var map = new HashMap<String, BuildingScene.Cell>();
        // Spanning 4 sections: (0,4,0), (0,4,1), (1,4,0), (1,4,1)
        for (int x = 0; x < 25; x++) {
            for (int z = 0; z < 25; z++) {
                map.put(x + ",64," + z, new BuildingScene.Cell((x + z) % 2 == 0 ? "minecraft:stone" : "minecraft:glass"));
            }
        }

        var cellMap = BuildingCellMap.copyOf(map);
        assertEquals(625, cellMap.size());
        for (var e : map.entrySet()) {
            assertEquals(e.getValue(), cellMap.get(e.getKey()));
            assertTrue(cellMap.containsKey(e.getKey()));
        }

        // Test with edits
        var edits = new HashMap<String, BuildingScene.Cell>();
        for (int x = 10; x < 20; x++) {
            for (int z = 10; z < 20; z++) {
                edits.put(x + ",64," + z, new BuildingScene.Cell("minecraft:gold_block"));
            }
        }
        var nextMap = cellMap.with(edits, false);
        assertEquals(625, nextMap.size());
        assertEquals("minecraft:gold_block", nextMap.get("10,64,10").block());
        assertEquals("minecraft:stone", cellMap.get("10,64,10").block());

        // Test with onlyMissing = true on cellMap (where 10,64,10 is stone)
        var missingEdits = new HashMap<String, BuildingScene.Cell>();
        missingEdits.put("10,64,10", new BuildingScene.Cell("minecraft:diamond_block"));
        missingEdits.put("100,64,100", new BuildingScene.Cell("minecraft:diamond_block"));
        var onlyMissingMap = cellMap.with(missingEdits, true);
        assertEquals(626, onlyMissingMap.size());
        assertEquals("minecraft:stone", onlyMissingMap.get("10,64,10").block());
        assertEquals("minecraft:diamond_block", onlyMissingMap.get("100,64,100").block());

        // Test with onlyMissing = true on nextMap (where 10,64,10 is gold_block)
        var onlyMissingOnNext = nextMap.with(missingEdits, true);
        assertEquals(626, onlyMissingOnNext.size());
        assertEquals("minecraft:gold_block", onlyMissingOnNext.get("10,64,10").block());
        assertEquals("minecraft:diamond_block", onlyMissingOnNext.get("100,64,100").block());
    }

    // =========================================================================
    // 3. Compact Serialization Format & Disk Save/Read Roundtrip
    // =========================================================================

    @Test
    void testCompactFormatAndRealDiskSaveReadRoundtrip(@TempDir Path tempDir) throws IOException {
        var box = new BuildingScene.Box(new BuildingScene.Pos(0, 64, 0), new BuildingScene.Pos(15, 79, 15));
        var config = new BuildingScene.Config(UUID.randomUUID().toString(), "保存轮转", "minecraft:overworld", box, 0, List.of());

        // 4096-cell slice with alternating layers of stone and glass (generates RLE runs)
        var cells = new HashMap<String, BuildingScene.Cell>();
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    cells.put(x + "," + (64 + y) + "," + z, new BuildingScene.Cell(y % 2 == 0 ? "minecraft:stone" : "minecraft:glass"));
                }
            }
        }

        var recording = BuildingScene.Recording.empty(config).capture("base", cells, cells).markInitialized("base");

        // Save through real BuildingSceneStore
        try (var store = new BuildingSceneStore(tempDir)) {
            var row = store.publish(recording, 0);

            // Read the generated slice JSON directly from disk and verify compact format
            var manifestFile = tempDir.resolve("building-scenes").resolve(config.id() + ".json");
            assertTrue(Files.exists(manifestFile));

            var manifestJson = JsonParser.parseString(Files.readString(manifestFile)).getAsJsonObject();
            var baseRefs = manifestJson.getAsJsonObject("draft").getAsJsonObject("base");
            assertEquals(1, baseRefs.size());

            String ref = baseRefs.get("0,4,0").getAsString();
            var sliceFile = tempDir.resolve("building-scenes").resolve(config.id() + ".slices").resolve(ref + ".json");
            assertTrue(Files.exists(sliceFile));

            var sliceJson = JsonParser.parseString(Files.readString(sliceFile)).getAsJsonObject();
            assertEquals(1, sliceJson.get("sliceFormat").getAsInt());
            assertTrue(sliceJson.has("palette"));
            assertEquals(2, sliceJson.getAsJsonArray("palette").size());
            // Since it's full 4096 cells, positions must be null (omitted in JSON)
            assertFalse(sliceJson.has("positions"));
            // Since alternating layers produce runs, runs must be present
            assertTrue(sliceJson.has("runs"));
            assertFalse(sliceJson.has("values"));

            // Roundtrip verification: load back via another store instance
            try (var reader = new BuildingSceneStore(tempDir)) {
                var loaded = reader.get(config.id());
                assertEquals(row, loaded);
                assertEquals(4096, loaded.draft().base().size());
                cells.forEach((k, v) -> assertEquals(v.block(), loaded.draft().base().get(k).block()));
            }
        }
    }

    // =========================================================================
    // 4. Microbenchmarks with Traceable Baseline Comparison
    // =========================================================================

    @Test
    void testPosParseMicroBenchmark() {
        THREADS.setThreadAllocatedMemoryEnabled(true);
        String[] keys = new String[4096];
        int idx = 0;
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    keys[idx++] = x + "," + (64 + y) + "," + z;
                }
            }
        }

        // Warmup
        for (int w = 0; w < 50; w++) {
            for (String k : keys) {
                BuildingScene.Pos.parse(k);
                baselineParsePos(k);
            }
        }

        int rounds = 5;
        long[] fastTimes = new long[rounds];
        long[] baseTimes = new long[rounds];
        long[] fastAllocs = new long[rounds];
        long[] baseAllocs = new long[rounds];

        for (int r = 0; r < rounds; r++) {
            if ((r & 1) == 0) {
                long a0 = allocatedBytes();
                long t0 = System.nanoTime();
                int sink = 0;
                for (String k : keys) {
                    var p = BuildingScene.Pos.parse(k);
                    sink += p.x() + p.y() + p.z();
                }
                fastTimes[r] = System.nanoTime() - t0;
                fastAllocs[r] = allocatedBytes() - a0;

                long ab0 = allocatedBytes();
                long tb0 = System.nanoTime();
                int sinkB = 0;
                for (String k : keys) {
                    var p = baselineParsePos(k);
                    sinkB += p.x() + p.y() + p.z();
                }
                baseTimes[r] = System.nanoTime() - tb0;
                baseAllocs[r] = allocatedBytes() - ab0;
                assertEquals(sink, sinkB);
            } else {
                long ab0 = allocatedBytes();
                long tb0 = System.nanoTime();
                int sinkB = 0;
                for (String k : keys) {
                    var p = baselineParsePos(k);
                    sinkB += p.x() + p.y() + p.z();
                }
                baseTimes[r] = System.nanoTime() - tb0;
                baseAllocs[r] = allocatedBytes() - ab0;

                long a0 = allocatedBytes();
                long t0 = System.nanoTime();
                int sink = 0;
                for (String k : keys) {
                    var p = BuildingScene.Pos.parse(k);
                    sink += p.x() + p.y() + p.z();
                }
                fastTimes[r] = System.nanoTime() - t0;
                fastAllocs[r] = allocatedBytes() - a0;
                assertEquals(sink, sinkB);
            }
        }

        Arrays.sort(fastTimes);
        Arrays.sort(baseTimes);
        Arrays.sort(fastAllocs);
        Arrays.sort(baseAllocs);

        System.out.printf(Locale.ROOT,
                "POS_PARSE_BENCH (4096 keys) Baseline: p50=%.2f us, alloc=%d B | Fast: p50=%.2f us, alloc=%d B | Speedup=%.1f%%%n",
                baseTimes[rounds / 2] / 1000.0, baseAllocs[rounds / 2],
                fastTimes[rounds / 2] / 1000.0, fastAllocs[rounds / 2],
                (1.0 - (double) fastTimes[rounds / 2] / baseTimes[rounds / 2]) * 100.0);
    }

    @Test
    void testCellMapWithMicroBenchmark() {
        THREADS.setThreadAllocatedMemoryEnabled(true);
        var cells = new HashMap<String, BuildingScene.Cell>();
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    cells.put(x + "," + (64 + y) + "," + z, new BuildingScene.Cell("minecraft:stone"));
                }
            }
        }

        // Verify grouping equivalence
        var baseGrouped = baselineGroupChanges(cells);
        var fastGrouped = fastGroupChanges(cells);
        assertEquals(baseGrouped, fastGrouped);

        // Warmup
        for (int w = 0; w < 30; w++) {
            fastGroupChanges(cells);
            baselineGroupChanges(cells);
        }

        int rounds = 5;
        long[] fastTimes = new long[rounds];
        long[] baseTimes = new long[rounds];
        long[] fastAllocs = new long[rounds];
        long[] baseAllocs = new long[rounds];

        for (int r = 0; r < rounds; r++) {
            if ((r & 1) == 0) {
                long a0 = allocatedBytes();
                long t0 = System.nanoTime();
                Object res = null;
                for (int i = 0; i < 20; i++) {
                    res = fastGroupChanges(cells);
                }
                fastTimes[r] = System.nanoTime() - t0;
                fastAllocs[r] = allocatedBytes() - a0;
                assertNotNull(res);

                long ab0 = allocatedBytes();
                long tb0 = System.nanoTime();
                Object resB = null;
                for (int i = 0; i < 20; i++) {
                    resB = baselineGroupChanges(cells);
                }
                baseTimes[r] = System.nanoTime() - tb0;
                baseAllocs[r] = allocatedBytes() - ab0;
                assertNotNull(resB);
            } else {
                long ab0 = allocatedBytes();
                long tb0 = System.nanoTime();
                Object resB = null;
                for (int i = 0; i < 20; i++) {
                    resB = baselineGroupChanges(cells);
                }
                baseTimes[r] = System.nanoTime() - tb0;
                baseAllocs[r] = allocatedBytes() - ab0;
                assertNotNull(resB);

                long a0 = allocatedBytes();
                long t0 = System.nanoTime();
                Object res = null;
                for (int i = 0; i < 20; i++) {
                    res = fastGroupChanges(cells);
                }
                fastTimes[r] = System.nanoTime() - t0;
                fastAllocs[r] = allocatedBytes() - a0;
                assertNotNull(res);
            }
        }

        Arrays.sort(fastTimes);
        Arrays.sort(baseTimes);
        Arrays.sort(fastAllocs);
        Arrays.sort(baseAllocs);

        System.out.printf(Locale.ROOT,
                "CELL_MAP_GROUP_BENCH (20 ops x 4096 cells) Baseline: p50=%.2f us, alloc_per_op=%d B | Fast: p50=%.2f us, alloc_per_op=%d B%n",
                baseTimes[rounds / 2] / 1000.0, baseAllocs[rounds / 2] / 20,
                fastTimes[rounds / 2] / 1000.0, fastAllocs[rounds / 2] / 20);
    }
}
