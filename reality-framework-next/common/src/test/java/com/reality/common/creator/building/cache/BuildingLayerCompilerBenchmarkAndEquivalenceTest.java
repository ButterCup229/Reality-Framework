package com.reality.common.creator.building.cache;

import com.reality.common.creator.building.BuildingScene;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Benchmark and equivalence verification test for BuildingLayerCompiler.
 * Compares the exact pre-optimization baseline Oracle (LegacyLayerCompiler)
 * against BuildingLayerCompiler.
 */
public class BuildingLayerCompilerBenchmarkAndEquivalenceTest {

    public static volatile int resultSink = 0;

    // -------------------------------------------------------------------------
    // Exact duplicate of pre-optimization BuildingLayerCompiler logic (Oracle)
    // -------------------------------------------------------------------------
    public static final class LegacyLayerCompiler {
        public static BuildingLayerCompiler.Compiled compile(List<BuildingScene.ProjectionSlice> sources) throws IOException {
            if (sources.isEmpty() || sources.size() > BuildingSectionManifest.MAX_LAYERS) throw new IOException("Invalid layer count");
            var occupied = new BitSet(4096); var blobs = new ArrayList<BuildingCacheBlob>();
            var contents = new ArrayList<BuildingLayerCompiler.Content>(); var palette = new HashSet<String>();
            for (var source : sources) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("Cancelled manifest");
                var names = new String[4096]; var managed = new BitSet(4096);
                source.visit((pos, cell) -> {
                    int index = ((pos.x() & 15) << 8) | ((pos.z() & 15) << 4) | (pos.y() & 15);
                    if (!occupied.get(index)) { names[index] = cell.block(); managed.set(index); occupied.set(index); palette.add(cell.block()); }
                });
                if (managed.isEmpty()) continue;
                if (palette.size() > 256) throw new IOException("Complex palette uses native synchronization");
                var blob = new BuildingCacheBlob(names, managed); var packed = blob.encode();
                blobs.add(blob); contents.add(new BuildingLayerCompiler.Content(BuildingCacheBlob.hash(packed), packed));
            }
            if (blobs.isEmpty()) throw new IOException("Empty projection");
            var result = BuildingSectionManifest.compose(blobs).encode();
            return new BuildingLayerCompiler.Compiled(new BuildingSectionManifest(BuildingCacheBlob.hash(result), contents.stream().map(BuildingLayerCompiler.Content::hash).toList()), contents, occupied, palette);
        }
    }

    // -------------------------------------------------------------------------
    // Slice Fixture Generators
    // -------------------------------------------------------------------------
    private static BuildingScene.ProjectionSlice createSlice(Map<String, BuildingScene.Cell> cells) {
        var box = new BuildingScene.Box(new BuildingScene.Pos(0, 0, 0), new BuildingScene.Pos(15, 15, 15));
        return new BuildingScene.ProjectionSlice(Map.copyOf(cells), Map.copyOf(cells), Map.of(), box, box, true, false, false);
    }

    public record Fixture(String name, List<BuildingScene.ProjectionSlice> sources) {}

    private static List<Fixture> allFixtures;

    @BeforeAll
    static void initFixtures() {
        allFixtures = new ArrayList<>();

        // 1. Single Sparse (10 cells)
        Map<String, BuildingScene.Cell> sparseCells = new LinkedHashMap<>();
        for (int i = 0; i < 10; i++) {
            sparseCells.put(new BuildingScene.Pos(i, i, i).key(), new BuildingScene.Cell("minecraft:stone"));
        }
        allFixtures.add(new Fixture("SingleSparse(10)", List.of(createSlice(sparseCells))));

        // 2. Single Medium (500 cells)
        Map<String, BuildingScene.Cell> mediumCells = new LinkedHashMap<>();
        String[] palettePool = {"minecraft:stone", "minecraft:dirt", "minecraft:oak_planks", "minecraft:glass"};
        for (int x = 0; x < 10; x++) {
            for (int y = 0; y < 10; y++) {
                for (int z = 0; z < 5; z++) {
                    mediumCells.put(new BuildingScene.Pos(x, y, z).key(), new BuildingScene.Cell(palettePool[(x + y + z) % palettePool.length]));
                }
            }
        }
        allFixtures.add(new Fixture("SingleMedium(500)", List.of(createSlice(mediumCells))));

        // 3. Single Dense (4096 cells)
        Map<String, BuildingScene.Cell> denseCells = new LinkedHashMap<>();
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    denseCells.put(new BuildingScene.Pos(x, y, z).key(), new BuildingScene.Cell(palettePool[(x ^ y ^ z) % palettePool.length]));
                }
            }
        }
        allFixtures.add(new Fixture("SingleDense(4096)", List.of(createSlice(denseCells))));

        // 4. Two Layers Overlapping with explicit air
        Map<String, BuildingScene.Cell> topCells = new LinkedHashMap<>();
        topCells.put(new BuildingScene.Pos(0, 0, 0).key(), new BuildingScene.Cell("minecraft:air")); // Occlude bottom
        topCells.put(new BuildingScene.Pos(1, 0, 0).key(), new BuildingScene.Cell("minecraft:glass"));
        Map<String, BuildingScene.Cell> bottomCells = new LinkedHashMap<>();
        bottomCells.put(new BuildingScene.Pos(0, 0, 0).key(), new BuildingScene.Cell("minecraft:diamond_block")); // Should be hidden
        bottomCells.put(new BuildingScene.Pos(2, 0, 0).key(), new BuildingScene.Cell("minecraft:stone")); // Pass through
        allFixtures.add(new Fixture("TwoLayersOverlapping", List.of(createSlice(topCells), createSlice(bottomCells))));

        // 5. Four Layers Stack (mixed overlapping and disjoint)
        List<BuildingScene.ProjectionSlice> fourLayers = new ArrayList<>();
        for (int layer = 0; layer < 4; layer++) {
            Map<String, BuildingScene.Cell> layerCells = new LinkedHashMap<>();
            for (int x = layer * 3; x < layer * 3 + 6 && x < 16; x++) {
                for (int z = 0; z < 8; z++) {
                    layerCells.put(new BuildingScene.Pos(x, layer * 2, z).key(), new BuildingScene.Cell(palettePool[layer % palettePool.length]));
                }
            }
            fourLayers.add(createSlice(layerCells));
        }
        allFixtures.add(new Fixture("FourLayersStack", fourLayers));

        // 6. Eight Layers Stack
        List<BuildingScene.ProjectionSlice> eightLayers = new ArrayList<>();
        for (int layer = 0; layer < 8; layer++) {
            Map<String, BuildingScene.Cell> layerCells = new LinkedHashMap<>();
            for (int x = 0; x < 16; x += 2) {
                for (int z = 0; z < 4; z++) {
                    layerCells.put(new BuildingScene.Pos(x, layer, z).key(), new BuildingScene.Cell(palettePool[(layer + x) % palettePool.length]));
                }
            }
            eightLayers.add(createSlice(layerCells));
        }
        allFixtures.add(new Fixture("EightLayersStack", eightLayers));

        // 7. Multiple sources where lower layers are completely occluded by the top layer
        Map<String, BuildingScene.Cell> topCovering = new LinkedHashMap<>();
        topCovering.put(new BuildingScene.Pos(0, 0, 0).key(), new BuildingScene.Cell("minecraft:stone"));
        topCovering.put(new BuildingScene.Pos(1, 0, 0).key(), new BuildingScene.Cell("minecraft:glass"));
        topCovering.put(new BuildingScene.Pos(2, 0, 0).key(), new BuildingScene.Cell("minecraft:air")); // occludes bottom

        Map<String, BuildingScene.Cell> occludedBottom1 = new LinkedHashMap<>();
        occludedBottom1.put(new BuildingScene.Pos(0, 0, 0).key(), new BuildingScene.Cell("minecraft:dirt"));
        occludedBottom1.put(new BuildingScene.Pos(1, 0, 0).key(), new BuildingScene.Cell("minecraft:diamond_block"));

        Map<String, BuildingScene.Cell> occludedBottom2 = new LinkedHashMap<>();
        occludedBottom2.put(new BuildingScene.Pos(2, 0, 0).key(), new BuildingScene.Cell("minecraft:gold_block"));

        allFixtures.add(new Fixture("MultipleSourcesSingleEffectiveLayer", List.of(
                createSlice(topCovering), createSlice(occludedBottom1), createSlice(occludedBottom2)
        )));
    }

    // -------------------------------------------------------------------------
    // Equivalence Tests
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("Verify exact equivalence between LegacyLayerCompiler and BuildingLayerCompiler across all fixtures")
    void testEquivalenceAcrossAllFixtures() throws Exception {
        for (var fixture : allFixtures) {
            var legacy = LegacyLayerCompiler.compile(fixture.sources());
            var actual = BuildingLayerCompiler.compile(fixture.sources());

            // 1. Manifest equivalence
            assertEquals(legacy.manifest().result(), actual.manifest().result(), "Manifest result hash mismatch for " + fixture.name());
            assertEquals(legacy.manifest().layers(), actual.manifest().layers(), "Manifest layers mismatch for " + fixture.name());

            // 2. Coverage equivalence
            assertEquals(legacy.coverage(), actual.coverage(), "Coverage mismatch for " + fixture.name());

            // 3. Palette equivalence
            assertEquals(legacy.palette(), actual.palette(), "Palette mismatch for " + fixture.name());

            // 4. Content count, hashes, and bytes
            assertEquals(legacy.contents().size(), actual.contents().size(), "Content count mismatch for " + fixture.name());
            for (int i = 0; i < legacy.contents().size(); i++) {
                var legContent = legacy.contents().get(i);
                var actContent = actual.contents().get(i);
                assertEquals(legContent.hash(), actContent.hash(), "Layer " + i + " hash mismatch for " + fixture.name());
                assertArrayEquals(legContent.bytes(), actContent.bytes(), "Layer " + i + " bytes mismatch for " + fixture.name());
            }

            // 5. Verification against BuildingCacheBlob.verify
            var parts = new ArrayList<BuildingCacheBlob>();
            for (var content : actual.contents()) {
                BuildingCacheBlob.verify(content.hash(), content.bytes());
                parts.add(BuildingCacheBlob.decode(content.bytes()));
            }
            var composed = BuildingSectionManifest.compose(parts);
            BuildingCacheBlob.verify(actual.manifest().result(), composed.encode());
        }
    }

    @Test
    @DisplayName("Verify equivalence when multiple sources produce only a single effective layer due to lower layer occlusion")
    void testMultipleSourcesSingleEffectiveLayerEquivalence() throws Exception {
        var fixture = allFixtures.stream()
                .filter(f -> f.name().equals("MultipleSourcesSingleEffectiveLayer"))
                .findFirst()
                .orElseThrow();
        assertEquals(3, fixture.sources().size(), "Fixture must have 3 sources");

        var legacy = LegacyLayerCompiler.compile(fixture.sources());
        var actual = BuildingLayerCompiler.compile(fixture.sources());

        // Verify only 1 effective content/layer was produced
        assertEquals(1, actual.contents().size(), "Must produce exactly 1 content");
        assertEquals(1, actual.manifest().layers().size(), "Must produce exactly 1 manifest layer");
        assertEquals(actual.manifest().result(), actual.contents().getFirst().hash(),
                "Optimization must directly reuse the single layer hash");

        // Exact equivalence against legacy oracle
        assertEquals(legacy.manifest().result(), actual.manifest().result(), "Result hash mismatch");
        assertEquals(legacy.manifest().layers(), actual.manifest().layers(), "Layer hash list mismatch");
        assertEquals(legacy.coverage(), actual.coverage(), "Coverage BitSet mismatch");
        assertEquals(legacy.palette(), actual.palette(), "Palette set mismatch");
        assertArrayEquals(legacy.contents().getFirst().bytes(), actual.contents().getFirst().bytes(), "Content bytes mismatch");
        assertEquals(legacy.contents().getFirst().hash(), actual.contents().getFirst().hash(), "Content hash mismatch");
    }

    @Test
    @DisplayName("Verify true thread interrupt equivalence on both legacy and new implementations")
    void testThreadInterruptEquivalence() {
        var fixture = allFixtures.getFirst();

        // 1. Verify LegacyLayerCompiler with interrupted thread
        boolean preLegacyInterrupted = Thread.interrupted(); // clear any pre-existing interrupt flag
        try {
            Thread.currentThread().interrupt();
            var exLegacy = assertThrows(IOException.class, () -> LegacyLayerCompiler.compile(fixture.sources()));
            assertEquals("Cancelled manifest", exLegacy.getMessage());
            // compile() checks Thread.currentThread().isInterrupted(), so the interrupt flag is preserved
            assertTrue(Thread.currentThread().isInterrupted(), "Interrupt flag must be preserved");
        } finally {
            Thread.interrupted(); // safely clear
        }

        // 2. Verify BuildingLayerCompiler with interrupted thread under exact same conditions
        boolean preActualInterrupted = Thread.interrupted();
        try {
            Thread.currentThread().interrupt();
            var exActual = assertThrows(IOException.class, () -> BuildingLayerCompiler.compile(fixture.sources()));
            assertEquals("Cancelled manifest", exActual.getMessage());
            assertTrue(Thread.currentThread().isInterrupted(), "Interrupt flag must be preserved");
        } finally {
            Thread.interrupted(); // safely clear
            if (preLegacyInterrupted || preActualInterrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Test
    @DisplayName("Verify exception behavior equivalence on invalid layer counts and cancelled tasks")
    void testExceptionBehaviorEquivalence() {
        // Empty sources
        assertThrows(IOException.class, () -> LegacyLayerCompiler.compile(List.of()));
        assertThrows(IOException.class, () -> BuildingLayerCompiler.compile(List.of()));

        // Over 32 layers
        List<BuildingScene.ProjectionSlice> over32 = new ArrayList<>();
        for (int i = 0; i < 33; i++) {
            over32.add(createSlice(Map.of()));
        }
        assertThrows(IOException.class, () -> LegacyLayerCompiler.compile(over32));
        assertThrows(IOException.class, () -> BuildingLayerCompiler.compile(over32));

        // Empty projection (sources present but all empty)
        List<BuildingScene.ProjectionSlice> allEmpty = List.of(createSlice(Map.of()), createSlice(Map.of()));
        assertThrows(IOException.class, () -> LegacyLayerCompiler.compile(allEmpty));
        assertThrows(IOException.class, () -> BuildingLayerCompiler.compile(allEmpty));
    }

    // -------------------------------------------------------------------------
    // Microbenchmarks with Warmup, Alternating Order, and Result Consumption
    // -------------------------------------------------------------------------
    private static long getThreadAllocatedBytes() {
        try {
            var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
            return bean.getThreadAllocatedBytes(Thread.currentThread().threadId());
        } catch (Throwable t) {
            return -1;
        }
    }

    @Test
    @DisplayName("Run comparative microbenchmark measuring execution time and allocation")
    void runComparativeBenchmark() throws Exception {
        var singleSparse = allFixtures.stream().filter(f -> f.name().startsWith("SingleSparse")).findFirst().orElseThrow();
        var singleMedium = allFixtures.stream().filter(f -> f.name().startsWith("SingleMedium")).findFirst().orElseThrow();
        var singleDense = allFixtures.stream().filter(f -> f.name().startsWith("SingleDense")).findFirst().orElseThrow();
        var twoLayers = allFixtures.stream().filter(f -> f.name().startsWith("TwoLayers")).findFirst().orElseThrow();

        System.out.println("========== BUILDING LAYER COMPILER BENCHMARK ==========");
        System.out.println("JVM: " + System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")");
        System.out.println("OS: " + System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        System.out.println("Measurement Condition: 5 rounds x 1000 ops, alternating order, consumed results");

        int iterations = 1000;
        int rounds = 5;

        // 1. Single Sparse (10 cells)
        System.out.println("\n--- Benchmark 1: Single Sparse (" + singleSparse.name() + ") ---");
        runBenchmarkSuite("SingleSparse(10)", singleSparse.sources(), iterations, rounds);

        // 2. Single Medium (500 cells)
        System.out.println("\n--- Benchmark 2: Single Medium (" + singleMedium.name() + ") ---");
        runBenchmarkSuite("SingleMedium(500)", singleMedium.sources(), iterations, rounds);

        // 3. Single Dense (4096 cells)
        System.out.println("\n--- Benchmark 3: Single Dense (" + singleDense.name() + ") ---");
        runBenchmarkSuite("SingleDense(4096)", singleDense.sources(), iterations, rounds);

        // 4. Two Layers Overlapping (Control)
        System.out.println("\n--- Benchmark 4: Two Layers Overlapping (Control, " + twoLayers.name() + ") ---");
        runBenchmarkSuite("TwoLayersOverlapping", twoLayers.sources(), iterations, rounds);

        System.out.println("\nFinal Result Sink: " + resultSink);
        System.out.println("========================================================\n");
    }

    private static void runBenchmarkSuite(String label, List<BuildingScene.ProjectionSlice> sources, int iterations, int rounds) throws Exception {
        // Dedicated warmup for this specific fixture
        for (int w = 0; w < 500; w++) {
            var rLeg = LegacyLayerCompiler.compile(sources);
            var rAct = BuildingLayerCompiler.compile(sources);
            resultSink += rLeg.manifest().result().hashCode() ^ rAct.manifest().result().hashCode();
        }

        double[] legTimes = new double[rounds];
        double[] newTimes = new double[rounds];
        long[] legAllocs = new long[rounds];
        long[] newAllocs = new long[rounds];

        for (int r = 0; r < rounds; r++) {
            boolean legacyFirst = (r % 2 == 0); // Alternating order across rounds

            if (legacyFirst) {
                // Measure Legacy
                System.gc();
                Thread.sleep(20);
                long startAllocLeg = getThreadAllocatedBytes();
                long startNanosLeg = System.nanoTime();
                for (int i = 0; i < iterations; i++) {
                    var res = LegacyLayerCompiler.compile(sources);
                    resultSink += res.manifest().result().hashCode() ^ res.palette().size() ^ res.contents().size() ^ res.coverage().cardinality();
                }
                long endNanosLeg = System.nanoTime();
                long endAllocLeg = getThreadAllocatedBytes();
                legTimes[r] = (endNanosLeg - startNanosLeg) / (1000.0 * iterations);
                legAllocs[r] = (startAllocLeg >= 0 && endAllocLeg >= 0) ? (endAllocLeg - startAllocLeg) / iterations : -1;

                // Measure New
                System.gc();
                Thread.sleep(20);
                long startAllocNew = getThreadAllocatedBytes();
                long startNanosNew = System.nanoTime();
                for (int i = 0; i < iterations; i++) {
                    var res = BuildingLayerCompiler.compile(sources);
                    resultSink += res.manifest().result().hashCode() ^ res.palette().size() ^ res.contents().size() ^ res.coverage().cardinality();
                }
                long endNanosNew = System.nanoTime();
                long endAllocNew = getThreadAllocatedBytes();
                newTimes[r] = (endNanosNew - startNanosNew) / (1000.0 * iterations);
                newAllocs[r] = (startAllocNew >= 0 && endAllocNew >= 0) ? (endAllocNew - startAllocNew) / iterations : -1;
            } else {
                // Measure New first
                System.gc();
                Thread.sleep(20);
                long startAllocNew = getThreadAllocatedBytes();
                long startNanosNew = System.nanoTime();
                for (int i = 0; i < iterations; i++) {
                    var res = BuildingLayerCompiler.compile(sources);
                    resultSink += res.manifest().result().hashCode() ^ res.palette().size() ^ res.contents().size() ^ res.coverage().cardinality();
                }
                long endNanosNew = System.nanoTime();
                long endAllocNew = getThreadAllocatedBytes();
                newTimes[r] = (endNanosNew - startNanosNew) / (1000.0 * iterations);
                newAllocs[r] = (startAllocNew >= 0 && endAllocNew >= 0) ? (endAllocNew - startAllocNew) / iterations : -1;

                // Measure Legacy second
                System.gc();
                Thread.sleep(20);
                long startAllocLeg = getThreadAllocatedBytes();
                long startNanosLeg = System.nanoTime();
                for (int i = 0; i < iterations; i++) {
                    var res = LegacyLayerCompiler.compile(sources);
                    resultSink += res.manifest().result().hashCode() ^ res.palette().size() ^ res.contents().size() ^ res.coverage().cardinality();
                }
                long endNanosLeg = System.nanoTime();
                long endAllocLeg = getThreadAllocatedBytes();
                legTimes[r] = (endNanosLeg - startNanosLeg) / (1000.0 * iterations);
                legAllocs[r] = (startAllocLeg >= 0 && endAllocLeg >= 0) ? (endAllocLeg - startAllocLeg) / iterations : -1;
            }

            String legAllocStr = legAllocs[r] >= 0 ? legAllocs[r] + " B" : "无法测量";
            String newAllocStr = newAllocs[r] >= 0 ? newAllocs[r] + " B" : "无法测量";
            System.out.printf("  Round %d (%s first): Legacy=%.2f us/op (alloc=%s), New=%.2f us/op (alloc=%s)%n",
                    r + 1, legacyFirst ? "Legacy" : "New", legTimes[r], legAllocStr, newTimes[r], newAllocStr);
        }

        double[] sortedLeg = legTimes.clone();
        double[] sortedNew = newTimes.clone();
        Arrays.sort(sortedLeg);
        Arrays.sort(sortedNew);
        double legMedian = sortedLeg[rounds / 2];
        double newMedian = sortedNew[rounds / 2];
        double legMean = Arrays.stream(legTimes).average().orElse(0);
        double newMean = Arrays.stream(newTimes).average().orElse(0);
        double legRange = sortedLeg[rounds - 1] - sortedLeg[0];
        double newRange = sortedNew[rounds - 1] - sortedNew[0];

        boolean canMeasureAlloc = Arrays.stream(legAllocs).allMatch(a -> a >= 0) && Arrays.stream(newAllocs).allMatch(a -> a >= 0);
        String legAllocSummary = canMeasureAlloc ? String.valueOf((long) Arrays.stream(legAllocs).average().orElse(-1)) + " B" : "无法测量";
        String newAllocSummary = canMeasureAlloc ? String.valueOf((long) Arrays.stream(newAllocs).average().orElse(-1)) + " B" : "无法测量";

        System.out.printf("  [Summary %s] Legacy: Min=%.2f, Median=%.2f, Mean=%.2f, Max=%.2f, Range=%.2f us | AllocAvg=%s%n",
                label, sortedLeg[0], legMedian, legMean, sortedLeg[rounds - 1], legRange, legAllocSummary);
        System.out.printf("  [Summary %s] New:    Min=%.2f, Median=%.2f, Mean=%.2f, Max=%.2f, Range=%.2f us | AllocAvg=%s%n",
                label, sortedNew[0], newMedian, newMean, sortedNew[rounds - 1], newRange, newAllocSummary);
    }
}
