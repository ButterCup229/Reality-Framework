package com.reality.common.creator.building.cache;

import java.io.*;
import java.util.*;

/** A content-versioned section recipe. The network envelope supplies the session and update sequence. */
public record BuildingSectionManifest(String result, List<String> layers) {
    public static final int MAX_LAYERS = 32, MAX_BYTES = 4 + 1 + 32 + MAX_LAYERS * 32;
    private static final int MAGIC = 0x52464d31;

    public BuildingSectionManifest {
        layers = List.copyOf(layers);
        if (!BuildingCacheBlob.validHash(result) || layers.isEmpty() || layers.size() > MAX_LAYERS
                || layers.stream().anyMatch(hash -> !BuildingCacheBlob.validHash(hash)))
            throw new IllegalArgumentException("Invalid building section manifest");
    }

    public byte[] encode() {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) {
                out.writeInt(MAGIC); out.writeByte(layers.size());
                out.write(HexFormat.of().parseHex(result));
                for (var hash : layers) out.write(HexFormat.of().parseHex(hash));
            }
            return bytes.toByteArray();
        } catch (IOException impossible) { throw new AssertionError(impossible); }
    }

    public static BuildingSectionManifest decode(byte[] bytes) throws IOException {
        if (bytes.length > MAX_BYTES) throw new IOException("Manifest too large");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readInt() != MAGIC) throw new IOException("Unknown manifest format");
            int count = in.readUnsignedByte();
            if (count < 1 || count > MAX_LAYERS || in.available() != 32 * (count + 1))
                throw new IOException("Invalid manifest size");
            String result = HexFormat.of().formatHex(in.readNBytes(32));
            var layers = new ArrayList<String>();
            for (int i = 0; i < count; i++) layers.add(HexFormat.of().formatHex(in.readNBytes(32)));
            return new BuildingSectionManifest(result, layers);
        }
    }

    /** First authorized layer wins, including explicit air. No world or registry access. */
    public static BuildingCacheBlob compose(List<BuildingCacheBlob> layers) {
        if (layers.isEmpty() || layers.size() > MAX_LAYERS) throw new IllegalArgumentException("Invalid layer count");
        var states = new String[4096]; var managed = new BitSet(4096);
        for (var layer : layers) for (int i = layer.nextCell(0); i >= 0; i = layer.nextCell(i + 1)) {
            if (states[i] != null) continue;
            states[i] = layer.state(i); managed.set(i, layer.managed(i));
        }
        return new BuildingCacheBlob(states, managed);
    }
}
