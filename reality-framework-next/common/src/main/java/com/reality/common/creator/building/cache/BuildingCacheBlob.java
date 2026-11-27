package com.reality.common.creator.building.cache;

import com.reality.common.diagnostics.PipelineMetrics;
import static com.reality.common.diagnostics.PipelineMetrics.Stage.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Portable, content-addressed section data. No registry numeric IDs, inventories or paths. */
public final class BuildingCacheBlob {
    public static final int CELLS = 4096, MAX_COMPRESSED = 262144, MAX_EXPANDED = 2_200_000;
    private static final int MAGIC = 0x52464331;
    private static final ThreadLocal<MessageDigest> SHA256 = ThreadLocal.withInitial(() -> {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    });

    private final List<String> palette;
    private final short[] indices;
    private final BitSet managed;
    private final BitSet present = new BitSet(CELLS);
    // A negotiated client recipe has its own content address. Persist the input bytes
    // under that address even after expanding them for placement.
    private byte[] recipe;
    private static final int OWNED_AIR = 0x52464131;

    public static byte[] withOwnedAir(byte[] source) {
        if(source.length==0||source.length>MAX_COMPRESSED-4)throw new IllegalArgumentException("Invalid source length");
        return java.nio.ByteBuffer.allocate(4+source.length).putInt(OWNED_AIR).put(source).array();
    }

    public BuildingCacheBlob(String[] states, BitSet managed) {
        if (states.length != CELLS || managed.length() > CELLS) throw new IllegalArgumentException("Invalid building slice");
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
            if (indices[i] == 0) throw new IllegalArgumentException("Missing managed cell");
        }
    }

    /** Takes ownership of decoder-local arrays; none of these inputs escape the decoder. */
    private BuildingCacheBlob(List<String> palette, short[] indices, BitSet managed, BitSet present) {
        this.palette = List.copyOf(palette);
        this.indices = indices;
        this.managed = managed;
        this.present.or(present);
    }

    public String state(int local) {
        int index = Short.toUnsignedInt(indices[local]);
        return index == 0 ? null : palette.get(index - 1);
    }

    /** Immutable palette order. Index zero means absent; present indices are one-based.
     * Consumers may resolve each palette entry once instead of retaining 4096 references. */
    public List<String> palette() { return palette; }
    public int paletteIndex(int local) { return Short.toUnsignedInt(indices[local]); }

    public boolean managed(int local) {
        return managed.get(local);
    }

    /** Sparse edits must not spend the client application budget scanning 4096 absent cells. */
    public int nextCell(int from) {
        return present.nextSetBit(from);
    }

    public int cellCount() {
        return present.cardinality();
    }

    public long estimatedBytes() {
        return 10544L + (recipe==null?0:recipe.length) + palette.stream().mapToLong(s -> 64L + s.length() * 2L).sum();
    }

    public byte[] encode() throws IOException {
        if(recipe!=null)return recipe.clone();
        return encodeMaterialized();
    }
    byte[] encodeMaterialized() throws IOException {
        try (var metric = PipelineMetrics.begin(BLOB_ENCODE)) {
        byte[] light = managed.toByteArray();
        byte[][] texts = new byte[palette.size()][];
        int rawSize = 4 + 4 + CELLS * 2 + 4 + light.length;
        for (int i = 0; i < texts.length; i++) {
            texts[i] = palette.get(i).getBytes(StandardCharsets.UTF_8);
            rawSize += 2 + texts[i].length;
        }
        // One exactly sized buffer, no per-index stream monitor and no second 8 KiB array.
        // ByteBuffer's default order is the existing wire format's big endian order.
        var raw = java.nio.ByteBuffer.allocate(rawSize);
        raw.putInt(MAGIC).putInt(palette.size());
        for (byte[] text : texts) raw.putShort((short) text.length).put(text);
        for (short index : indices) raw.putShort(index);
        raw.putInt(light.length).put(light);
        var packed = new ByteArrayOutputStream(Math.min(rawSize, 2048));
        try (var deflate = new DeflaterOutputStream(packed)) {
            deflate.write(raw.array());
        }
        if (packed.size() > MAX_COMPRESSED) throw new IOException("Building cache slice too large");
        metric.units(1).bytes(packed.size());
        return packed.toByteArray();
        }
    }

    public static BuildingCacheBlob decode(byte[] packed) throws IOException {
        if(BuildingSectionInputs.matches(packed)){
            var result=BuildingSectionInputs.compile(packed);result.recipe=packed.clone();return result;
        }
        if(packed.length>=4 && java.nio.ByteBuffer.wrap(packed).getInt()==OWNED_AIR){
            if(packed.length>MAX_COMPRESSED)throw new IOException("Invalid air recipe size");
            // The inner decoder accepts only the original compressed blob, never a nested recipe.
            var source=decodeSource(Arrays.copyOfRange(packed,4,packed.length));
            if(!source.managed.equals(source.present)||source.present.isEmpty()||source.cellCount()==CELLS)
                throw new IOException("Invalid owned-air source coverage");
            var names=new ArrayList<>(source.palette);
            int air=names.indexOf("minecraft:air")+1;
            if(air==0){names.add("minecraft:air");air=names.size();}
            if(names.size()>256)throw new IOException("Unsupported owned-air palette");
            for(int i=source.present.nextClearBit(0);i<CELLS;i=source.present.nextClearBit(i+1))source.indices[i]=(short)air;
            var full=new BitSet(CELLS);full.set(0,CELLS);
            var result=new BuildingCacheBlob(names,source.indices,full,full);
            result.recipe=packed.clone();
            return result;
        }
        return decodeSource(packed);
    }

    /** The local disk wrapper verifies the source address and compiler-version-bound checksum. */
    public static BuildingCacheBlob decodeCached(byte[] source,byte[] materialized)throws IOException{
        if(materialized!=null&&BuildingSectionInputs.matches(source)){
            try{var result=decodeSource(materialized);result.recipe=source.clone();return result;}
            catch(IOException damaged){return decode(source);}
        }
        return decode(source);
    }

    private static BuildingCacheBlob decodeSource(byte[] packed) throws IOException {
        try (var metric = PipelineMetrics.begin(BLOB_DECODE)) {
        if (packed.length == 0 || packed.length > MAX_COMPRESSED)
            throw new IOException("Invalid cache blob size");
        byte[] raw;
        try (var input = new InflaterInputStream(new ByteArrayInputStream(packed))) {
            raw = input.readNBytes(MAX_EXPANDED + 1);
            if (raw.length > MAX_EXPANDED) throw new IOException("Cache expansion limit");
        }
        try (var in = new DataInputStream(new ByteArrayInputStream(raw))) {
            if (in.readInt() != MAGIC) throw new IOException("Unknown cache format");
            int count = in.readInt();
            if (count < 0 || count > CELLS) throw new IOException("Invalid palette");
            var palette = new String[count];
            var unique = new HashSet<String>();
            for (int i = 0; i < count; i++) {
                int n = in.readUnsignedShort();
                if (n == 0 || n > 512) throw new IOException("Invalid palette text");
                byte[] text = in.readNBytes(n);
                if (text.length != n) throw new EOFException();
                String str = new String(text, StandardCharsets.UTF_8);
                if (!Arrays.equals(text, str.getBytes(StandardCharsets.UTF_8)) || !unique.add(str))
                    throw new IOException("Invalid palette encoding");
                palette[i] = str;
            }

            var indices = new short[CELLS];
            var present = new BitSet(CELLS);
            int seenCount = 0;
            boolean isCanonical = true;
            boolean[] seen = new boolean[count + 1];

            int offset = raw.length - in.available();
            for (int i = 0; i < CELLS; i++) {
                // Keep sequential failure precedence: an invalid earlier index must still
                // win over a later truncated index, just as readUnsignedShort did.
                if (offset + 1 >= raw.length) throw new EOFException();
                int n = (Byte.toUnsignedInt(raw[offset]) << 8) | Byte.toUnsignedInt(raw[offset + 1]);
                offset += 2;
                if (n > count) throw new IOException("Invalid palette index");
                indices[i] = (short) n;
                if (n != 0) {
                    present.set(i);
                    if (!seen[n]) {
                        seen[n] = true;
                        seenCount++;
                        if (n != seenCount) isCanonical = false;
                    }
                }
            }
            if (seenCount != count) isCanonical = false;

            in.skipNBytes(CELLS * 2L);
            int n = in.readInt();
            if (n < 0 || n > 512) throw new IOException("Invalid light mask");
            byte[] bits = in.readNBytes(n);
            if (bits.length != n || in.available() != 0) throw new IOException("Invalid cache tail");

            BitSet managed = BitSet.valueOf(bits);
            // Preserve the original decoder's order: structural/tail checks precede
            // constructor semantics, including the precise nested failure reason.
            if (managed.length() > CELLS)
                throw new IOException("Invalid cache contents", new IllegalArgumentException("Invalid building slice"));
            for (int i = 1; i <= count; i++) {
                if (seen[i] && palette[i - 1].isBlank())
                    throw new IOException("Invalid cache contents", new IllegalArgumentException("Invalid block state"));
            }
            for (int i = managed.nextSetBit(0); i >= 0; i = managed.nextSetBit(i + 1)) {
                if (indices[i] == 0)
                    throw new IOException("Invalid cache contents", new IllegalArgumentException("Missing managed cell"));
            }

            if (isCanonical) {
                var result = new BuildingCacheBlob(List.of(palette), indices, managed, present);
                metric.units(1).bytes(packed.length);
                return result;
            } else {
                var states = new String[CELLS];
                for (int i = 0; i < CELLS; i++) {
                    int idx = Short.toUnsignedInt(indices[i]);
                    states[i] = idx == 0 ? null : palette[idx - 1];
                }
                try {
                    var result = new BuildingCacheBlob(states, managed);
                    metric.units(1).bytes(packed.length);
                    return result;
                } catch (IllegalArgumentException e) {
                    throw new IOException("Invalid cache contents", e);
                }
            }
        }
        }
    }

    public static String hash(byte[] bytes) {
        try (var metric = PipelineMetrics.begin(CONTENT_HASH)) {
        MessageDigest md = SHA256.get();
        md.reset();
        var result = HexFormat.of().formatHex(md.digest(bytes));
        metric.units(1).bytes(bytes.length);
        return result;
        }
    }

    public static boolean validHash(String hash) {
        if (hash == null || hash.length() != 64) return false;
        for (int i = 0; i < 64; i++) {
            char c = hash.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
        }
        return true;
    }

    public static void verify(String hash, byte[] data) throws IOException {
        if (!validHash(hash) || !hash(data).equals(hash)) throw new IOException("Building cache hash mismatch");
    }
}
