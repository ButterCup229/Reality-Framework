package com.reality.common.creator.building.cache;

import org.junit.jupiter.api.Test;
import java.io.*;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;

/** The oracle is the exact previous production source, not a simplified algorithm. */
class BuildingCacheFollowupTest {
    private record Fixture(String[] states, BitSet managed) {}
    private static volatile Object consumed;

    private static Fixture fixture(int palette, int stride) {
        String[] states = new String[4096];
        BitSet managed = new BitSet(4096);
        for (int i = 0; i < 4096; i += stride) {
            states[i] = "fixture:block_" + (i % palette) + "[facing=north]";
            if ((i & 1) == 0) managed.set(i);
        }
        return new Fixture(states, managed);
    }

    @Test void sameBytesHashesAndCellsAcrossSparseDenseAndMaximumPalette() throws Exception {
        for (int palette : new int[]{1, 64, 256, 4096}) for (int stride : new int[]{1, 7, 4096}) {
            var f = fixture(palette, stride);
            var before = new BuildingCacheBlobBefore(f.states, f.managed);
            var after = new BuildingCacheBlob(f.states, f.managed);
            assertArrayEquals(before.encode(), after.encode());
            assertEquals(BuildingCacheBlobBefore.hash(before.encode()), BuildingCacheBlob.hash(after.encode()));
            compare(before.encode());
        }
        compare(new BuildingCacheBlob(new String[4096], new BitSet()).encode());
    }

    @Test void decoderKeepsExactErrorClassMessageAndCauseOnMalformedData() throws Exception {
        var f = fixture(4, 3);
        byte[] valid = new BuildingCacheBlobBefore(f.states, f.managed).encode();
        byte[] raw = unpack(valid);
        // Compressed and expanded truncations exercise both inflater and parser failures.
        for (int end = 0; end < valid.length; end++) compare(Arrays.copyOf(valid, end));
        for (int end : new int[]{0, 3, 7, 8, 9, 12, 100, 500, raw.length - 5, raw.length - 1})
            compare(pack(Arrays.copyOf(raw, end)));
        var random = new Random(0x2310);
        for (int n = 0; n < 250; n++) {
            byte[] mutated = raw.clone();
            int position = random.nextInt(mutated.length);
            mutated[position] ^= (byte)(1 + random.nextInt(255));
            compare(pack(mutated));
        }
    }

    @Test void earlyInvalidIndexStillWinsOverLaterTruncation() throws Exception {
        var raw = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(raw)) {
            out.writeInt(0x52464331); out.writeInt(1);
            byte[] name = "minecraft:stone".getBytes(StandardCharsets.UTF_8);
            out.writeShort(name.length); out.write(name);
            out.writeShort(2); // Invalid before the absent remaining 4095 indices.
        }
        compare(pack(raw.toByteArray()));
        assertEquals("Invalid palette index", assertThrows(IOException.class,
                () -> BuildingCacheBlob.decode(pack(raw.toByteArray()))).getMessage());
    }

    @Test void onlyUsedBlankPaletteEntriesFailAndTailErrorsStillWin() throws Exception {
        for (boolean used : new boolean[]{false,true}) for (boolean tail : new boolean[]{false,true}) {
            var raw = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(raw)) {
                out.writeInt(0x52464331); out.writeInt(2);
                for (String s : List.of("minecraft:stone", "\u2003")) {
                    byte[] bytes = s.getBytes(StandardCharsets.UTF_8); out.writeShort(bytes.length); out.write(bytes);
                }
                for (int i=0;i<4096;i++) out.writeShort(used && i==4095 ? 2 : 1);
                out.writeInt(0); if (tail) out.writeByte(1);
            }
            compare(pack(raw.toByteArray()));
        }
    }

    @Test void decodedContentDoesNotAliasCallerBuffersOrOtherDecodes() throws Exception {
        var f = fixture(64, 1);
        byte[] bytes = new BuildingCacheBlob(f.states, f.managed).encode();
        byte[] expected = bytes.clone();
        var decoded = BuildingCacheBlob.decode(bytes);
        Arrays.fill(bytes, (byte)0); Arrays.fill(f.states, null); f.managed.clear();
        assertArrayEquals(expected, decoded.encode());
        byte[] reencoded = decoded.encode(); Arrays.fill(reencoded, (byte)0);
        assertArrayEquals(expected, decoded.encode());
        assertEquals(4096, decoded.cellCount());
    }

    @Test void hashValidationMatchesAsciiRegexIncludingUnicodeAndTrailingNewline() {
        var candidates = new ArrayList<String>(Arrays.asList(null,"","0".repeat(63),"a".repeat(64),
                "f".repeat(64),"0".repeat(65),"a".repeat(64)+"\n"));
        for (char c : new char[]{'0','9','a','f','g','A','F',' ', '\0', '\n', '\uff10','\ud800'})
            for (int position : new int[]{0,31,63}) {
                char[] text = "a".repeat(64).toCharArray(); text[position] = c; candidates.add(new String(text));
            }
        for (String candidate : candidates)
            assertEquals(BuildingCacheBlobBefore.validHash(candidate), BuildingCacheBlob.validHash(candidate));
    }

    private static void compare(byte[] bytes) throws Exception {
        BuildingCacheBlobBefore before = null; BuildingCacheBlob after = null;
        Throwable oldError = null, newError = null;
        try { before = BuildingCacheBlobBefore.decode(bytes); } catch (Throwable e) { oldError = e; }
        try { after = BuildingCacheBlob.decode(bytes); } catch (Throwable e) { newError = e; }
        if (oldError != null || newError != null) { assertEquals(signature(oldError), signature(newError)); return; }
        assertEquals(before.cellCount(), after.cellCount());
        for (int i=0;i<4096;i++) { assertEquals(before.state(i), after.state(i)); assertEquals(before.managed(i), after.managed(i)); }
        assertArrayEquals(before.encode(), after.encode());
    }
    private static String signature(Throwable e) {
        return e == null ? "success" : e.getClass().getName()+":"+e.getMessage()+"/"+signature(e.getCause());
    }
    private static byte[] unpack(byte[] bytes) throws IOException {
        try(var in = new InflaterInputStream(new ByteArrayInputStream(bytes))) { return in.readAllBytes(); }
    }
    private static byte[] pack(byte[] bytes) throws IOException {
        var out = new ByteArrayOutputStream();
        try(var zip = new DeflaterOutputStream(out)) { zip.write(bytes); }
        return out.toByteArray();
    }

    @FunctionalInterface private interface Work { Object run() throws Exception; }
    private record Sample(double nsPerOp, double allocatedBytesPerOp) {}
    private static Sample measure(Work work, int count) throws Exception {
        var bean = ManagementFactory.getThreadMXBean();
        var allocation = bean instanceof com.sun.management.ThreadMXBean b && b.isThreadAllocatedMemorySupported() ? b : null;
        if (allocation != null && !allocation.isThreadAllocatedMemoryEnabled()) allocation.setThreadAllocatedMemoryEnabled(true);
        long id = Thread.currentThread().threadId();
        long bytes = allocation == null ? -1 : allocation.getThreadAllocatedBytes(id), start = System.nanoTime();
        for (int i=0;i<count;i++) consumed = work.run();
        long elapsed = System.nanoTime()-start;
        return new Sample(elapsed/(double)count, allocation==null ? -1 : (allocation.getThreadAllocatedBytes(id)-bytes)/(double)count);
    }
    private static void benchmark(String name, Work before, Work after, int count) throws Exception {
        for (int i=0;i<4;i++) { measure(before,count); measure(after,count); }
        for (int round=0;round<7;round++) {
            Sample oldSample, newSample;
            if ((round&1)==0) { oldSample=measure(before,count); newSample=measure(after,count); }
            else { newSample=measure(after,count); oldSample=measure(before,count); }
            System.out.printf(Locale.ROOT,"FOLLOWUP_BENCH name=%s round=%d beforeNs=%.2f afterNs=%.2f beforeBytes=%.2f afterBytes=%.2f operations=%d%n",
                    name,round,oldSample.nsPerOp,newSample.nsPerOp,oldSample.allocatedBytesPerOp,newSample.allocatedBytesPerOp,count);
        }
    }
    @Test void boundedInterleavedBenchmark() throws Exception {
        for (int[] config : new int[][]{{1,1},{64,1},{64,127}}) {
            var f=fixture(config[0],config[1]); var before=new BuildingCacheBlobBefore(f.states,f.managed);
            var after=new BuildingCacheBlob(f.states,f.managed); byte[] bytes=before.encode();
            String label=config[0]+"-palette-"+config[1]+"-stride";
            benchmark("encode-"+label,before::encode,after::encode,256);
            benchmark("decode-"+label,()->BuildingCacheBlobBefore.decode(bytes),()->BuildingCacheBlob.decode(bytes),256);
        }
        String hash=BuildingCacheBlob.hash(new byte[]{1,2,3});
        benchmark("validHash",()->BuildingCacheBlobBefore.validHash(hash),()->BuildingCacheBlob.validHash(hash),10000);
    }
}
