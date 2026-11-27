package com.reality.common.creator.building.cache;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Optional derived local heights for four caller-defined, versioned state predicates.
 * Each entry is 0 for empty or local top Y + 1. No world coordinates, registry IDs,
 * player identity or authority are stored; identical content can share this index.
 */
public final class BuildingSliceHeights {
    private static final int MAGIC = 0x52464831;
    public static final int ENCODED_BYTES = 4 + 64 + 64 + 1024 + 64;
    private final String predicates;
    private final byte[] tops;

    private BuildingSliceHeights(String predicates, byte[] tops) {
        this.predicates = predicates;
        this.tops = tops;
    }

    private static String signature(byte[] flags) {
        for (byte flag : flags) if (flag < 0 || flag > 15) throw new IllegalArgumentException("Invalid height predicates");
        return BuildingCacheBlob.hash(flags);
    }

    public static BuildingSliceHeights create(BuildingCacheBlob blob, byte[] flags) {
        if (blob.cellCount() != 4096 || flags.length != blob.palette().size() + 1 || flags[0] != 0)
            throw new IllegalArgumentException("Height summary requires a complete palette");
        String signature = signature(flags);
        byte[] tops = new byte[1024];
        for (int column = 0; column < 256; column++) {
            int remaining = 15;
            for (int y = 15; y >= 0 && remaining != 0; y--) {
                int matches = flags[blob.paletteIndex(column * 16 + y)] & remaining;
                for (int type = 0; type < 4; type++) if ((matches & (1 << type)) != 0)
                    tops[type * 256 + column] = (byte) (y + 1);
                remaining &= ~matches;
            }
        }
        return new BuildingSliceHeights(signature, tops);
    }

    public int top(int type, int x, int z) { return tops[type * 256 + x * 16 + z] - 1; }
    public long estimatedBytes() { return 1280; }

    /** A checksum detects damaged summaries; content hash and predicate signature
     * prevent reuse for another slice or changed installed block semantics.
     * This local derived cache is never accepted as server-side world authority.
     */
    public byte[] encode(String contentHash) {
        if (!BuildingCacheBlob.validHash(contentHash)) throw new IllegalArgumentException("Invalid content hash");
        var buffer = ByteBuffer.allocate(ENCODED_BYTES);
        buffer.putInt(MAGIC).put(contentHash.getBytes(StandardCharsets.US_ASCII))
                .put(predicates.getBytes(StandardCharsets.US_ASCII)).put(tops);
        buffer.put(BuildingCacheBlob.hash(Arrays.copyOf(buffer.array(), ENCODED_BYTES - 64)).getBytes(StandardCharsets.US_ASCII));
        return buffer.array();
    }

    public static BuildingSliceHeights decode(byte[] encoded, String contentHash, byte[] flags) throws IOException {
        if (encoded == null || encoded.length != ENCODED_BYTES || !BuildingCacheBlob.validHash(contentHash))
            throw new IOException("Invalid height index size or key");
        var buffer = ByteBuffer.wrap(encoded);
        if (buffer.getInt() != MAGIC) throw new IOException("Unsupported height index version");
        var hash = new byte[64]; buffer.get(hash);
        var predicates = new byte[64]; buffer.get(predicates);
        String expected = signature(flags);
        if (!contentHash.equals(new String(hash, StandardCharsets.US_ASCII))
                || !expected.equals(new String(predicates, StandardCharsets.US_ASCII)))
            throw new IOException("Height index identity changed");
        var tops = new byte[1024]; buffer.get(tops);
        for (byte top : tops) if (top < 0 || top > 16) throw new IOException("Invalid local height");
        var checksum = new byte[64]; buffer.get(checksum);
        if (!BuildingCacheBlob.hash(Arrays.copyOf(encoded, ENCODED_BYTES - 64)).equals(new String(checksum, StandardCharsets.US_ASCII)))
            throw new IOException("Damaged height index");
        return new BuildingSliceHeights(expected, tops);
    }
}
