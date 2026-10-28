package com.reality.common.creator.building.cache;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Benchmark and equivalence verification suite comparing the current BuildingCacheBlob implementation
 * against the exact baseline Oracle (LegacyBlob & LegacyManifest).
 * 
 * Verifies:
 * 1. Byte-for-byte serialization equality
 * 2. Cross-reading between legacy and new implementations
 * 3. Exact palette ordering and content preservation
 * 4. Defensive copying against caller mutation
 * 5. Robustness against corrupt inputs
 * 6. Server encode chain and Client decode/compose chain performance
 */
public class BuildingCacheBlobBenchmarkAndEquivalenceTest {

    // -------------------------------------------------------------------------
    // Baseline Reference Oracle (Exact duplicate of pre-optimization logic)
    // -------------------------------------------------------------------------
    public static final class LegacyBlob {
        public static final int CELLS = 4096, MAX_COMPRESSED = 262144, MAX_EXPANDED = 2_200_000;
        private static final int MAGIC = 0x52464331;
        private final List<String> palette;
        private final short[] indices;
        private final BitSet managed;
        private final BitSet present = new BitSet(CELLS);

        public LegacyBlob(String[] states, BitSet managed) {
            if (states.length != CELLS || managed.length() > CELLS)
                throw new IllegalArgumentException("Invalid building slice");
            var ids = new LinkedHashMap<String, Integer>();
            indices = new short[CELLS];
            for (int i = 0; i < CELLS; i++) {
                if (states[i] != null) {
                    String state = states[i];
                    var id = ids.get(state);
                    if (id == null) {
                        if (state.isBlank() || state.getBytes(StandardCharsets.UTF_8).length > 512)
                            throw new IllegalArgumentException("Invalid block state");
                        id = ids.size() + 1;
                        ids.put(state, id);
                    }
                    indices[i] = (short) (int) id;
                    present.set(i);
                }
            }
            palette = List.copyOf(ids.keySet());
            this.managed = (BitSet) managed.clone();
            for (int i = managed.nextSetBit(0); i >= 0; i = managed.nextSetBit(i + 1)) {
                if (indices[i] == 0)
                    throw new IllegalArgumentException("Missing managed cell");
            }
        }

        public String state(int local) {
            int index = Short.toUnsignedInt(indices[local]);
            return index == 0 ? null : palette.get(index - 1);
        }

        public boolean managed(int local) {
            return managed.get(local);
        }

        public int nextCell(int from) {
            return present.nextSetBit(from);
        }

        public int cellCount() {
            return present.cardinality();
        }

        public List<String> palette() {
            return palette;
        }

        public byte[] encode() throws IOException {
            var raw = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(raw)) {
                out.writeInt(MAGIC);
                out.writeInt(palette.size());
                for (var state : palette) {
                    byte[] text = state.getBytes(StandardCharsets.UTF_8);
                    out.writeShort(text.length);
                    out.write(text);
                }
                for (short index : indices)
                    out.writeShort(index);
                byte[] light = managed.toByteArray();
                out.writeInt(light.length);
                out.write(light);
            }
            var packed = new ByteArrayOutputStream();
            try (var deflate = new DeflaterOutputStream(packed)) {
                raw.writeTo(deflate);
            }
            if (packed.size() > MAX_COMPRESSED)
                throw new IOException("Building cache slice too large");
            return packed.toByteArray();
        }

        public static LegacyBlob decode(byte[] packed) throws IOException {
            if (packed.length == 0 || packed.length > MAX_COMPRESSED)
                throw new IOException("Invalid cache blob size");
            byte[] raw;
            try (var input = new InflaterInputStream(new ByteArrayInputStream(packed))) {
                raw = input.readNBytes(MAX_EXPANDED + 1);
                if (raw.length > MAX_EXPANDED)
                    throw new IOException("Cache expansion limit");
            }
            try (var in = new DataInputStream(new ByteArrayInputStream(raw))) {
                if (in.readInt() != MAGIC)
                    throw new IOException("Unknown cache format");
                int count = in.readInt();
                if (count < 0 || count > CELLS)
                    throw new IOException("Invalid palette");
                var palette = new String[count];
                var unique = new HashSet<String>();
                for (int i = 0; i < count; i++) {
                    int n = in.readUnsignedShort();
                    if (n == 0 || n > 512)
                        throw new IOException("Invalid palette text");
                    byte[] text = in.readNBytes(n);
                    if (text.length != n)
                        throw new EOFException();
                    palette[i] = new String(text, StandardCharsets.UTF_8);
                    if (!Arrays.equals(text, palette[i].getBytes(StandardCharsets.UTF_8)) || !unique.add(palette[i]))
                        throw new IOException("Invalid palette encoding");
                }
                var states = new String[CELLS];
                for (int i = 0; i < CELLS; i++) {
                    int n = in.readUnsignedShort();
                    if (n > count)
                        throw new IOException("Invalid palette index");
                    states[i] = n == 0 ? null : palette[n - 1];
                }
                int n = in.readInt();
                if (n < 0 || n > 512)
                    throw new IOException("Invalid light mask");
                byte[] bits = in.readNBytes(n);
                if (bits.length != n || in.available() != 0)
                    throw new IOException("Invalid cache tail");
                try {
                    return new LegacyBlob(states, BitSet.valueOf(bits));
                } catch (IllegalArgumentException e) {
                    throw new IOException("Invalid cache contents", e);
                }
            }
        }

        public static LegacyBlob compose(List<LegacyBlob> layers) {
            if (layers.isEmpty() || layers.size() > 32)
                throw new IllegalArgumentException("Invalid layer count");
            var states = new String[4096];
            var managed = new BitSet(4096);
            for (var layer : layers) {
                for (int i = layer.nextCell(0); i >= 0; i = layer.nextCell(i + 1)) {
                    if (states[i] != null)
                        continue;
                    states[i] = layer.state(i);
                    managed.set(i, layer.managed(i));
                }
            }
            return new LegacyBlob(states, managed);
        }

        public static String hash(byte[] bytes) {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            } catch (NoSuchAlgorithmException e) {
                throw new AssertionError(e);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Test Dataset Generators
    // -------------------------------------------------------------------------
    public record SliceFixture(String name, String[] states, BitSet managed) {}

    private static SliceFixture createEmptyFixture() {
        return new SliceFixture("Empty", new String[4096], new BitSet());
    }

    private static SliceFixture createSingleBlockFixture() {
        String[] states = new String[4096];
        BitSet managed = new BitSet();
        states[0] = "minecraft:stone";
        managed.set(0);
        return new SliceFixture("SingleBlock", states, managed);
    }

    private static SliceFixture createSparseFixture() {
        String[] states = new String[4096];
        BitSet managed = new BitSet();
        for (int i = 0; i < 32; i++) {
            int pos = (i * 127) % 4096;
            states[pos] = (i % 2 == 0) ? "minecraft:stone" : "minecraft:oak_planks";
            managed.set(pos);
        }
        return new SliceFixture("Sparse(32)", states, managed);
    }

    private static SliceFixture createMediumFixture() {
        String[] states = new String[4096];
        BitSet managed = new BitSet();
        String[] palette = {
            "minecraft:stone", "minecraft:dirt", "minecraft:cobblestone",
            "minecraft:oak_planks", "minecraft:glass", "minecraft:iron_block",
            "minecraft:gold_block", "minecraft:diamond_block"
        };
        for (int i = 0; i < 512; i++) {
            int pos = (i * 7 + 13) % 4096;
            states[pos] = palette[i % palette.length];
            if (i % 3 != 0) managed.set(pos);
        }
        return new SliceFixture("Medium(512)", states, managed);
    }

    private static SliceFixture createDenseFixture() {
        String[] states = new String[4096];
        BitSet managed = new BitSet();
        String[] palette = {
            "minecraft:stone", "minecraft:granite", "minecraft:polished_granite",
            "minecraft:diorite", "minecraft:polished_diorite", "minecraft:andesite",
            "minecraft:polished_andesite", "minecraft:deepslate", "minecraft:cobbled_deepslate",
            "minecraft:polished_deepslate", "minecraft:calcite", "minecraft:tuff",
            "minecraft:dripstone_block", "minecraft:dirt", "minecraft:coarse_dirt",
            "minecraft:rooted_dirt"
        };
        for (int i = 0; i < 4096; i++) {
            states[i] = palette[(i ^ (i >> 4)) % palette.length];
            if ((i & 1) == 0) managed.set(i);
        }
        return new SliceFixture("Dense(4096)", states, managed);
    }

    private static SliceFixture createAirOverrideFixture() {
        String[] states = new String[4096];
        BitSet managed = new BitSet();
        // Explicit air blocking in 64 cells
        for (int i = 0; i < 64; i++) {
            int pos = i * 64;
            states[pos] = "minecraft:air";
            managed.set(pos);
        }
        return new SliceFixture("AirOverride(64)", states, managed);
    }

    private static List<SliceFixture> standardFixtures;

    @BeforeAll
    static void setup() {
        standardFixtures = List.of(
            createEmptyFixture(),
            createSingleBlockFixture(),
            createSparseFixture(),
            createMediumFixture(),
            createDenseFixture(),
            createAirOverrideFixture()
        );
    }

    // -------------------------------------------------------------------------
    // Equivalence Tests: Byte-for-byte, hash, cell-by-cell, palette order
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("Verify byte-for-byte, hash, and query equivalence between New and Legacy")
    void testEquivalenceAcrossAllFixtures() throws Exception {
        for (var fixture : standardFixtures) {
            BuildingCacheBlob newBlob = new BuildingCacheBlob(fixture.states(), fixture.managed());
            LegacyBlob legacyBlob = new LegacyBlob(fixture.states(), fixture.managed());

            // 1. Cell count and nextCell equivalence
            assertEquals(legacyBlob.cellCount(), newBlob.cellCount(), "Cell count mismatch for " + fixture.name());
            for (int i = 0; i < 4096; i++) {
                assertEquals(legacyBlob.state(i), newBlob.state(i), "State mismatch at " + i + " for " + fixture.name());
                assertEquals(legacyBlob.managed(i), newBlob.managed(i), "Managed mismatch at " + i + " for " + fixture.name());
                assertEquals(legacyBlob.nextCell(i), newBlob.nextCell(i), "nextCell mismatch at " + i + " for " + fixture.name());
            }

            // 2. Encoded bytes equality
            byte[] newBytes = newBlob.encode();
            byte[] legacyBytes = legacyBlob.encode();
            assertArrayEquals(legacyBytes, newBytes, "Encoded bytes mismatch for " + fixture.name());

            // 3. Hash equality
            String newHash = BuildingCacheBlob.hash(newBytes);
            String legacyHash = LegacyBlob.hash(legacyBytes);
            assertEquals(legacyHash, newHash, "Hash mismatch for " + fixture.name());

            // 4. Cross-decoding
            BuildingCacheBlob decodedFromLegacyBytes = BuildingCacheBlob.decode(legacyBytes);
            LegacyBlob legacyDecodedFromNewBytes = LegacyBlob.decode(newBytes);

            for (int i = 0; i < 4096; i++) {
                assertEquals(legacyBlob.state(i), decodedFromLegacyBytes.state(i));
                assertEquals(newBlob.state(i), legacyDecodedFromNewBytes.state(i));
                assertEquals(legacyBlob.managed(i), decodedFromLegacyBytes.managed(i));
                assertEquals(newBlob.managed(i), legacyDecodedFromNewBytes.managed(i));
            }
        }
    }

    @Test
    @DisplayName("Verify multi-layer composition equivalence with explicit air and layer priority")
    void testMultiLayerCompositionEquivalence() throws Exception {
        var base = createDenseFixture();
        var sparse = createSparseFixture();
        var air = createAirOverrideFixture();

        // New composition
        var newBase = new BuildingCacheBlob(base.states(), base.managed());
        var newSparse = new BuildingCacheBlob(sparse.states(), sparse.managed());
        var newAir = new BuildingCacheBlob(air.states(), air.managed());
        // Layer order: Air on top, then Sparse, then Base
        var newComposed = BuildingSectionManifest.compose(List.of(newAir, newSparse, newBase));

        // Legacy composition
        var legBase = new LegacyBlob(base.states(), base.managed());
        var legSparse = new LegacyBlob(sparse.states(), sparse.managed());
        var legAir = new LegacyBlob(air.states(), air.managed());
        var legComposed = LegacyBlob.compose(List.of(legAir, legSparse, legBase));

        // Byte-for-byte and query equality
        assertArrayEquals(legComposed.encode(), newComposed.encode(), "Composed byte encoding mismatch");
        assertEquals(LegacyBlob.hash(legComposed.encode()), BuildingCacheBlob.hash(newComposed.encode()));
        for (int i = 0; i < 4096; i++) {
            assertEquals(legComposed.state(i), newComposed.state(i), "Composed state mismatch at " + i);
            assertEquals(legComposed.managed(i), newComposed.managed(i), "Composed managed mismatch at " + i);
        }
    }

    // -------------------------------------------------------------------------
    // Defensive Copying Tests: Mutating caller buffers must not corrupt Blob
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("Verify caller mutation of String[] or BitSet cannot corrupt BuildingCacheBlob")
    void testDefensiveCopying() {
        String[] states = new String[4096];
        states[0] = "minecraft:stone";
        states[1] = "minecraft:dirt";
        BitSet managed = new BitSet();
        managed.set(0);

        BuildingCacheBlob blob = new BuildingCacheBlob(states, managed);

        // Mutate inputs after construction
        states[0] = "minecraft:diamond_block";
        states[1] = null;
        states[2] = "minecraft:gold_block";
        managed.set(1);
        managed.clear(0);

        // Blob must remain completely unaffected
        assertEquals("minecraft:stone", blob.state(0));
        assertEquals("minecraft:dirt", blob.state(1));
        assertNull(blob.state(2));
        assertTrue(blob.managed(0));
        assertFalse(blob.managed(1));
    }

    // -------------------------------------------------------------------------
    // Corrupted Input Tests: Error handling equivalence
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("Verify corrupted inputs are rejected identically by decode")
    void testCorruptInputRejectionEquivalence() throws Exception {
        var valid = new BuildingCacheBlob(createSparseFixture().states(), createSparseFixture().managed()).encode();

        // 1. Truncated
        byte[] truncated = Arrays.copyOf(valid, valid.length / 2);
        assertThrows(IOException.class, () -> BuildingCacheBlob.decode(truncated));
        assertThrows(IOException.class, () -> LegacyBlob.decode(truncated));

        // 2. Empty byte array
        assertThrows(IOException.class, () -> BuildingCacheBlob.decode(new byte[0]));
        assertThrows(IOException.class, () -> LegacyBlob.decode(new byte[0]));

        // 3. Oversized byte array
        byte[] oversized = new byte[BuildingCacheBlob.MAX_COMPRESSED + 1];
        assertThrows(IOException.class, () -> BuildingCacheBlob.decode(oversized));
        assertThrows(IOException.class, () -> LegacyBlob.decode(oversized));
    }

    // -------------------------------------------------------------------------
    // Synthetic Edge Cases: Unused and Out-of-Order Palette Entries
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("Verify decoding of non-canonical byte stream (unused/out-of-order palette) matches legacy normalization")
    void testUnusedPaletteAndOrderEquivalence() throws Exception {
        // Construct a synthetic stream with unused palette item:
        // Palette: ["minecraft:stone", "minecraft:diamond_block", "minecraft:dirt"]
        // Indices use: cell 0 -> index 3 ("dirt"), cell 1 -> index 1 ("stone"). Index 2 ("diamond_block") is UNUSED!
        var raw = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(raw)) {
            out.writeInt(0x52464331); // MAGIC
            out.writeInt(3); // count
            String[] pal = {"minecraft:stone", "minecraft:diamond_block", "minecraft:dirt"};
            for (String s : pal) {
                byte[] text = s.getBytes(StandardCharsets.UTF_8);
                out.writeShort(text.length);
                out.write(text);
            }
            out.writeShort(3); // cell 0 = dirt (palette index 3)
            out.writeShort(1); // cell 1 = stone (palette index 1)
            for (int i = 2; i < 4096; i++) out.writeShort(0);
            BitSet managed = new BitSet();
            managed.set(0);
            byte[] light = managed.toByteArray();
            out.writeInt(light.length);
            out.write(light);
        }
        var packed = new ByteArrayOutputStream();
        try (var deflate = new DeflaterOutputStream(packed)) {
            raw.writeTo(deflate);
        }
        byte[] syntheticBytes = packed.toByteArray();

        // Decode with Legacy
        LegacyBlob legBlob = LegacyBlob.decode(syntheticBytes);
        // Decode with Optimized
        BuildingCacheBlob optBlob = BuildingCacheBlob.decode(syntheticBytes);

        // Verify cell-by-cell equivalence
        for (int i = 0; i < 4096; i++) {
            assertEquals(legBlob.state(i), optBlob.state(i), "State mismatch at " + i);
            assertEquals(legBlob.managed(i), optBlob.managed(i), "Managed mismatch at " + i);
        }

        // Verify that re-encoded byte stream and hash are 100% identical
        assertArrayEquals(legBlob.encode(), optBlob.encode(), "Re-encoded byte mismatch after normalizing unused palette");
        assertEquals(LegacyBlob.hash(legBlob.encode()), BuildingCacheBlob.hash(optBlob.encode()), "Hash mismatch");
    }

    @Test
    @DisplayName("Verify tolerance of UNUSED blank palette entries vs rejection of REFERENCED blank entries")
    void testBlankPaletteEntriesToleranceAndRejection() throws Exception {
        // 1. UNUSED blank palette entry:
        // Palette: ["minecraft:stone", "   ", "minecraft:dirt"]
        // Indices: cell 0 -> index 1 ("stone"), cell 1 -> index 3 ("dirt"). Index 2 ("   ") is UNUSED.
        var rawUnused = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(rawUnused)) {
            out.writeInt(0x52464331);
            out.writeInt(3);
            String[] pal = {"minecraft:stone", "   ", "minecraft:dirt"};
            for (String s : pal) {
                byte[] text = s.getBytes(StandardCharsets.UTF_8);
                out.writeShort(text.length);
                out.write(text);
            }
            out.writeShort(1); // stone
            out.writeShort(3); // dirt
            for (int i = 2; i < 4096; i++) out.writeShort(0);
            BitSet managed = new BitSet();
            managed.set(0);
            byte[] light = managed.toByteArray();
            out.writeInt(light.length);
            out.write(light);
        }
        var packedUnused = new ByteArrayOutputStream();
        try (var deflate = new DeflaterOutputStream(packedUnused)) {
            rawUnused.writeTo(deflate);
        }
        byte[] unusedBlankBytes = packedUnused.toByteArray();

        // BOTH Legacy and Optimized MUST accept the unused blank entry and normalize it away
        LegacyBlob legacyAccepted = assertDoesNotThrow(() -> LegacyBlob.decode(unusedBlankBytes),
                "Legacy must accept stream with unused blank palette entry");
        BuildingCacheBlob optAccepted = assertDoesNotThrow(() -> BuildingCacheBlob.decode(unusedBlankBytes),
                "Optimized must accept stream with unused blank palette entry and drop it");

        assertEquals(legacyAccepted.cellCount(), optAccepted.cellCount());
        for (int i = 0; i < 4096; i++) {
            assertEquals(legacyAccepted.state(i), optAccepted.state(i));
        }
        assertArrayEquals(legacyAccepted.encode(), optAccepted.encode());

        // 2. REFERENCED blank palette entry:
        // Palette: ["minecraft:stone", "   "]
        // Indices: cell 0 -> index 2 ("   ") -> REFERENCED!
        var rawReferenced = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(rawReferenced)) {
            out.writeInt(0x52464331);
            out.writeInt(2);
            String[] pal = {"minecraft:stone", "   "};
            for (String s : pal) {
                byte[] text = s.getBytes(StandardCharsets.UTF_8);
                out.writeShort(text.length);
                out.write(text);
            }
            out.writeShort(2); // REFERENCES THE BLANK ENTRY
            for (int i = 1; i < 4096; i++) out.writeShort(0);
            BitSet managed = new BitSet();
            managed.set(0);
            byte[] light = managed.toByteArray();
            out.writeInt(light.length);
            out.write(light);
        }
        var packedReferenced = new ByteArrayOutputStream();
        try (var deflate = new DeflaterOutputStream(packedReferenced)) {
            rawReferenced.writeTo(deflate);
        }
        byte[] referencedBlankBytes = packedReferenced.toByteArray();

        // BOTH Legacy and Optimized MUST reject a stream where a cell references a blank entry
        assertThrows(IOException.class, () -> LegacyBlob.decode(referencedBlankBytes),
                "Legacy must reject stream where cell references a blank entry");
        assertThrows(IOException.class, () -> BuildingCacheBlob.decode(referencedBlankBytes),
                "Optimized must reject stream where cell references a blank entry");
    }

    // -------------------------------------------------------------------------
    // Microbenchmark Harness: Side-by-Side Comparison of Baseline vs Optimized
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("Run side-by-side comparison benchmark between Legacy and Optimized implementations")
    void runBenchmark() throws Exception {
        System.out.println("==================================================================");
        System.out.println("BuildingCacheBlob: Side-by-Side Performance Comparison (Interleaved)");
        System.out.println("==================================================================");

        var sparse = createSparseFixture();
        var medium = createMediumFixture();
        var dense = createDenseFixture();
        var air = createAirOverrideFixture();

        // Warmup (300 iterations across all paths)
        for (int i = 0; i < 300; i++) {
            measureLegacyServerEncode(dense.states(), dense.managed());
            measureOptimizedServerEncode(dense.states(), dense.managed());
            measureLegacyClientChain(dense, medium, sparse, air);
            measureOptimizedClientChain(dense, medium, sparse, air);
        }

        int rounds = 5;
        int iters = 100;

        // 1. Server Encode Chain
        System.out.println("\n--- [1. SERVER ENCODE CHAIN] (new Blob -> encode() -> hash()) ---");
        compareInterleaved("Sparse(32)",
                () -> measureLegacyServerEncode(sparse.states(), sparse.managed()),
                () -> measureOptimizedServerEncode(sparse.states(), sparse.managed()),
                rounds, iters);
        compareInterleaved("Medium(512)",
                () -> measureLegacyServerEncode(medium.states(), medium.managed()),
                () -> measureOptimizedServerEncode(medium.states(), medium.managed()),
                rounds, iters);
        compareInterleaved("Dense(4096)",
                () -> measureLegacyServerEncode(dense.states(), dense.managed()),
                () -> measureOptimizedServerEncode(dense.states(), dense.managed()),
                rounds, iters);

        // 2. Pure Decode
        System.out.println("\n--- [2. CLIENT PURE DECODE] (BuildingCacheBlob.decode(byte[])) ---");
        byte[] sparseBytes = new BuildingCacheBlob(sparse.states(), sparse.managed()).encode();
        byte[] mediumBytes = new BuildingCacheBlob(medium.states(), medium.managed()).encode();
        byte[] denseBytes = new BuildingCacheBlob(dense.states(), dense.managed()).encode();

        compareInterleaved("Sparse(32)",
                () -> { LegacyBlob b = LegacyBlob.decode(sparseBytes); if (b == null) throw new AssertionError(); },
                () -> { BuildingCacheBlob b = BuildingCacheBlob.decode(sparseBytes); if (b == null) throw new AssertionError(); },
                rounds, iters);
        compareInterleaved("Medium(512)",
                () -> { LegacyBlob b = LegacyBlob.decode(mediumBytes); if (b == null) throw new AssertionError(); },
                () -> { BuildingCacheBlob b = BuildingCacheBlob.decode(mediumBytes); if (b == null) throw new AssertionError(); },
                rounds, iters);
        compareInterleaved("Dense(4096)",
                () -> { LegacyBlob b = LegacyBlob.decode(denseBytes); if (b == null) throw new AssertionError(); },
                () -> { BuildingCacheBlob b = BuildingCacheBlob.decode(denseBytes); if (b == null) throw new AssertionError(); },
                rounds, iters);

        // 3. Client End-to-End Chain (Equalized Workload: Decode 4 layers -> compose -> verify expected hash)
        System.out.println("\n--- [3. CLIENT END-TO-END CHAIN] (Equalized: Decode 4 layers -> compose -> verify) ---");
        byte[] b1 = new BuildingCacheBlob(dense.states(), dense.managed()).encode();
        byte[] b2 = new BuildingCacheBlob(medium.states(), medium.managed()).encode();
        byte[] b3 = new BuildingCacheBlob(sparse.states(), sparse.managed()).encode();
        byte[] b4 = new BuildingCacheBlob(air.states(), air.managed()).encode();

        String expectedHash = LegacyBlob.hash(LegacyBlob.compose(List.of(
                LegacyBlob.decode(b4), LegacyBlob.decode(b3), LegacyBlob.decode(b2), LegacyBlob.decode(b1)
        )).encode());

        compareInterleaved("4-Layer E2E",
                () -> measureLegacyClientChainEqualized(b1, b2, b3, b4, expectedHash),
                () -> measureOptimizedClientChainEqualized(b1, b2, b3, b4, expectedHash),
                rounds, iters);

        System.out.println("==================================================================");
    }

    @FunctionalInterface
    interface ThrowableRunnable { void run() throws Exception; }

    private static void compareInterleaved(String label, ThrowableRunnable legacyAction, ThrowableRunnable optAction,
                                           int rounds, int iters) {
        System.out.printf("  Benchmark Target: %s (%d rounds x %d ops)%n", label, rounds, iters);
        double[] legRoundAvgs = new double[rounds];
        double[] optRoundAvgs = new double[rounds];
        long totalLegNanos = 0;
        long totalOptNanos = 0;

        for (int r = 0; r < rounds; r++) {
            // Measure Legacy for this round
            long startLeg = System.nanoTime();
            for (int i = 0; i < iters; i++) {
                try { legacyAction.run(); } catch (Exception e) { throw new RuntimeException(e); }
            }
            long legElapsed = System.nanoTime() - startLeg;
            totalLegNanos += legElapsed;
            double legMicros = (double) legElapsed / iters / 1_000.0;
            legRoundAvgs[r] = legMicros;

            // Measure Optimized for this round
            long startOpt = System.nanoTime();
            for (int i = 0; i < iters; i++) {
                try { optAction.run(); } catch (Exception e) { throw new RuntimeException(e); }
            }
            long optElapsed = System.nanoTime() - startOpt;
            totalOptNanos += optElapsed;
            double optMicros = (double) optElapsed / iters / 1_000.0;
            optRoundAvgs[r] = optMicros;

            double roundDiff = ((legMicros - optMicros) / legMicros) * 100.0;
            System.out.printf("    [Round %d] Legacy: %7.2f us | Optimized: %7.2f us | Diff: %+.1f%%%n",
                    (r + 1), legMicros, optMicros, roundDiff);
        }

        // Summary calculations
        double legMin = Arrays.stream(legRoundAvgs).min().orElse(0);
        double legMax = Arrays.stream(legRoundAvgs).max().orElse(0);
        double legAvg = (double) totalLegNanos / (rounds * iters) / 1_000.0;
        double[] sortedLeg = legRoundAvgs.clone(); Arrays.sort(sortedLeg);
        double legMedian = sortedLeg[rounds / 2];

        double optMin = Arrays.stream(optRoundAvgs).min().orElse(0);
        double optMax = Arrays.stream(optRoundAvgs).max().orElse(0);
        double optAvg = (double) totalOptNanos / (rounds * iters) / 1_000.0;
        double[] sortedOpt = optRoundAvgs.clone(); Arrays.sort(sortedOpt);
        double optMedian = sortedOpt[rounds / 2];

        double medianDiff = ((legMedian - optMedian) / legMedian) * 100.0;
        double avgDiff = ((legAvg - optAvg) / legAvg) * 100.0;

        System.out.printf("    [Summary %s] Legacy  (Min: %7.2f, Median: %7.2f, Avg: %7.2f, Max: %7.2f us)%n",
                label, legMin, legMedian, legAvg, legMax);
        System.out.printf("    [Summary %s] Opt     (Min: %7.2f, Median: %7.2f, Avg: %7.2f, Max: %7.2f us)%n",
                label, optMin, optMedian, optAvg, optMax);
        System.out.printf("    [Summary %s] Median Diff: %+.1f%% | Avg Diff: %+.1f%%%n%n",
                label, medianDiff, avgDiff);
    }

    private static void measureLegacyServerEncode(String[] states, BitSet managed) throws IOException {
        LegacyBlob blob = new LegacyBlob(states, managed);
        byte[] bytes = blob.encode();
        String hash = LegacyBlob.hash(bytes);
        if (hash == null) throw new AssertionError();
    }

    private static void measureOptimizedServerEncode(String[] states, BitSet managed) throws IOException {
        BuildingCacheBlob blob = new BuildingCacheBlob(states, managed);
        byte[] bytes = blob.encode();
        String hash = BuildingCacheBlob.hash(bytes);
        if (hash == null) throw new AssertionError();
    }

    private static void measureLegacyClientChain(SliceFixture f1, SliceFixture f2, SliceFixture f3, SliceFixture f4) throws IOException {
        byte[] b1 = new LegacyBlob(f1.states(), f1.managed()).encode();
        byte[] b2 = new LegacyBlob(f2.states(), f2.managed()).encode();
        byte[] b3 = new LegacyBlob(f3.states(), f3.managed()).encode();
        byte[] b4 = new LegacyBlob(f4.states(), f4.managed()).encode();
        var l1 = LegacyBlob.decode(b4);
        var l2 = LegacyBlob.decode(b3);
        var l3 = LegacyBlob.decode(b2);
        var l4 = LegacyBlob.decode(b1);
        var comp = LegacyBlob.compose(List.of(l1, l2, l3, l4));
        byte[] compBytes = comp.encode();
        String hash = LegacyBlob.hash(compBytes);
        if (hash == null) throw new AssertionError();
    }

    private static void measureOptimizedClientChain(SliceFixture f1, SliceFixture f2, SliceFixture f3, SliceFixture f4) throws IOException {
        byte[] b1 = new BuildingCacheBlob(f1.states(), f1.managed()).encode();
        byte[] b2 = new BuildingCacheBlob(f2.states(), f2.managed()).encode();
        byte[] b3 = new BuildingCacheBlob(f3.states(), f3.managed()).encode();
        byte[] b4 = new BuildingCacheBlob(f4.states(), f4.managed()).encode();
        var l1 = BuildingCacheBlob.decode(b4);
        var l2 = BuildingCacheBlob.decode(b3);
        var l3 = BuildingCacheBlob.decode(b2);
        var l4 = BuildingCacheBlob.decode(b1);
        var comp = BuildingSectionManifest.compose(List.of(l1, l2, l3, l4));
        byte[] compBytes = comp.encode();
        BuildingCacheBlob.verify(BuildingCacheBlob.hash(compBytes), compBytes);
    }

    private static void measureLegacyClientChainEqualized(byte[] b1, byte[] b2, byte[] b3, byte[] b4, String expectedHash) throws IOException {
        var l1 = LegacyBlob.decode(b4);
        var l2 = LegacyBlob.decode(b3);
        var l3 = LegacyBlob.decode(b2);
        var l4 = LegacyBlob.decode(b1);
        var comp = LegacyBlob.compose(List.of(l1, l2, l3, l4));
        byte[] compBytes = comp.encode();
        if (!LegacyBlob.hash(compBytes).equals(expectedHash)) throw new AssertionError("Hash mismatch");
    }

    private static void measureOptimizedClientChainEqualized(byte[] b1, byte[] b2, byte[] b3, byte[] b4, String expectedHash) throws IOException {
        var l1 = BuildingCacheBlob.decode(b4);
        var l2 = BuildingCacheBlob.decode(b3);
        var l3 = BuildingCacheBlob.decode(b2);
        var l4 = BuildingCacheBlob.decode(b1);
        var comp = BuildingSectionManifest.compose(List.of(l1, l2, l3, l4));
        byte[] compBytes = comp.encode();
        BuildingCacheBlob.verify(expectedHash, compBytes);
    }
}
