package com.reality.neoforge.client.render.block;

import com.reality.common.creator.building.storage.BuildingPreparedPak;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LayerLightEventListener;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.LongFunction;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** Immutable derived SKY frames for one geometry variant. A nullable native layer and
 * an allocated uniform layer are distinct. The directory is committed after the PAK. */
public final class SkyLightPak {
    private static final int MAGIC = 0x5246534B, VERSION = 1;
    private static final int MAX_COLUMNS = 32768, MAX_LAYERS = 260;
    private static final long MAX_DECODED_BYTES = 192L << 20;
    private final Map<Long, String> keys;
    private final Map<Long, DataLayer[]> columns;

    private SkyLightPak(Map<Long, String> keys, Map<Long, DataLayer[]> columns) {
        this.keys = keys;
        this.columns = columns;
    }

    /** Full vertical inputs in the 3x3 neighborhood cover direct sky and all
     * indirect paths into this chunk. Each horizontal step loses at least one. */
    public boolean matches(long column, LongFunction<String> liveKey) {
        if (!columns.containsKey(column)) return false;
        int cx = ChunkPos.getX(column), cz = ChunkPos.getZ(column);
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            long key = ChunkPos.asLong(cx + dx, cz + dz);
            String expected = keys.get(key);
            if (expected == null || !expected.equals(liveKey.apply(key))) return false;
        }
        return true;
    }

    public int size() { return columns.size(); }
    public boolean allocated(long column, int layer) { return columns.get(column)[layer] != null; }
    /** Frame bytes are immutable. Every engine receives its own copy. */
    public DataLayer copy(long column, int layer) {
        var value = columns.get(column)[layer];
        return value == null ? null : value.copy();
    }
    boolean same(long column, int index, DataLayer current) {
        return BuildingLightVolume.equal(current, columns.get(column)[index]);
    }

    private static Path pointer(Path file) {
        return file.resolveSibling(file.getFileName() + ".ref");
    }

    private static String reference(Path file) throws IOException {
        Path ref = pointer(file);
        com.reality.common.path.SafePathAncestors.validateRealAncestors(ref);
        if (Files.size(ref) != 64) throw new IOException("Sky light directory pointer");
        String hash = Files.readString(ref);
        if (!hash.matches("[0-9a-f]{64}")) throw new IOException("Sky light directory key");
        return hash;
    }

    private static Path choice(Path file) { return file.resolveSibling(file.getFileName() + ".choice"); }

    private static byte[] machineKey() {
        var info = String.join("|", System.getProperty("os.arch"), System.getProperty("java.version"),
                Objects.toString(System.getenv("PROCESSOR_IDENTIFIER"), "unknown"),
                String.valueOf(Runtime.getRuntime().availableProcessors()));
        return HexFormat.of().parseHex(BuildingPreparedPak.hash(info.getBytes(StandardCharsets.UTF_8)));
    }

    /** Performance metadata only. Certification still uses the live optical inputs.
     * A decision belongs to this immutable pack and local runtime. */
    public static void recordTimings(Path file, double fastestNativeMs, double slowestReplayMs) throws IOException {
        if (!timing(fastestNativeMs) || !timing(slowestReplayMs)) throw new IOException("Invalid sky calibration");
        try (var out = new DataOutputStream(Files.newOutputStream(choice(file), StandardOpenOption.CREATE_NEW))) {
            out.writeInt(VERSION);
            out.write(HexFormat.of().parseHex(reference(file)));
            out.write(machineKey());
            out.writeDouble(fastestNativeMs);
            out.writeDouble(slowestReplayMs);
        }
    }

    private static boolean timing(double ms) { return Double.isFinite(ms) && ms > 0; }

    public static boolean replayWasFaster(Path file) throws IOException {
        Path data = choice(file);
        com.reality.common.path.SafePathAncestors.validateRealAncestors(data);
        if (!Files.isRegularFile(data, LinkOption.NOFOLLOW_LINKS) || Files.size(data) != 84) return false;
        try (var in = new DataInputStream(Files.newInputStream(data))) {
            if (in.readInt() != VERSION || !Arrays.equals(in.readNBytes(32), HexFormat.of().parseHex(reference(file)))
                    || !Arrays.equals(in.readNBytes(32), machineKey())) return false;
            double nativeMs = in.readDouble(), replayMs = in.readDouble();
            return timing(nativeMs) && timing(replayMs) && replayMs < nativeMs;
        }
    }

    public static void write(Path file, String dimension, int low, int count, Map<Long, String> inputs,
                             Collection<ChunkPos> targets, LayerLightEventListener sky) throws IOException {
        if (count <= 0 || count > MAX_LAYERS || inputs.size() > MAX_COLUMNS || targets.size() > MAX_COLUMNS)
            throw new IOException("Sky light layout exceeds pack bounds");
        var bodies = new HashMap<String, byte[]>();
        var frames = new TreeMap<Long, String>();
        var keys = new TreeMap<Long, String>();
        inputs.forEach((key, value) -> { if (value != null) keys.put(key, value); });
        for (var cp : targets) {
            boolean covered = true;
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                covered &= keys.containsKey(ChunkPos.asLong(cp.x + dx, cp.z + dz));
            if (!covered) continue;
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(new DeflaterOutputStream(bytes))) {
                for (int i = 0; i < count; i++) {
                    var layer = sky.getDataLayerData(SectionPos.of(cp, low + i));
                    if (layer == null) { out.writeByte(16); continue; }
                    if (layer.isDefinitelyHomogenous()) { out.writeByte(layer.get(0,0,0)); continue; }
                    byte[] cells = layer.copy().getData();
                    int first = cells[0] & 255;
                    if ((first & 15) == (first >>> 4) && Arrays.mismatch(cells, 1, cells.length, cells, 0, cells.length - 1) < 0)
                        out.writeByte(first & 15);
                    else { out.writeByte(17); out.write(cells); }
                }
            }
            var body = bytes.toByteArray();
            String hash = BuildingPreparedPak.hash(body);
            bodies.putIfAbsent(hash, body);
            frames.put(cp.toLong(), hash);
        }
        var directory = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(directory)) {
            out.writeInt(MAGIC); out.writeInt(VERSION); out.writeUTF(dimension);
            out.writeInt(low); out.writeInt(count);
            writeDirectory(out, keys);
            writeDirectory(out, frames);
        }
        var index = directory.toByteArray();
        String hash = BuildingPreparedPak.hash(index);
        bodies.put(hash, index);
        BuildingPreparedPak.write(file, bodies);
        Files.writeString(pointer(file), hash, StandardOpenOption.CREATE_NEW);
    }

    private static void writeDirectory(DataOutputStream out, Map<Long, String> map) throws IOException {
        out.writeInt(map.size());
        for (var row : map.entrySet()) {
            out.writeLong(row.getKey()); out.write(HexFormat.of().parseHex(row.getValue()));
        }
    }

    private static Map<Long, String> readDirectory(DataInputStream in) throws IOException {
        int size = in.readInt();
        if (size < 0 || size > MAX_COLUMNS) throw new IOException("Sky light directory size");
        var map = new HashMap<Long, String>();
        byte[] hash = new byte[32];
        for (int i = 0; i < size; i++) {
            long pos = in.readLong(); in.readFully(hash);
            if (map.put(pos, HexFormat.of().formatHex(hash)) != null) throw new IOException("Duplicate sky column");
        }
        return map;
    }

    public static SkyLightPak read(Path file, String dimension, int low, int count) throws IOException {
        return read(file, dimension, low, count, () -> false);
    }

    static SkyLightPak read(Path file, String dimension, int low, int count, BooleanSupplier obsolete) throws IOException {
        if (count <= 0 || count > MAX_LAYERS) throw new IOException("Sky light height");
        String key = reference(file);
        try (var pak = new BuildingPreparedPak(file)) {
            byte[] index = pak.read(List.of(key)).get(key);
            Map<Long, String> keys, frames;
            try (var in = new DataInputStream(new ByteArrayInputStream(index))) {
                if (in.readInt() != MAGIC || in.readInt() != VERSION || !dimension.equals(in.readUTF())
                        || in.readInt() != low || in.readInt() != count) throw new IOException("Incompatible sky light pack");
                keys = readDirectory(in); frames = readDirectory(in);
                if (in.available() != 0) throw new IOException("Trailing sky directory");
            }
            var decoded = new HashMap<String, DataLayer[]>();
            var unique = new ArrayList<>(new TreeSet<>(frames.values()));
            long compressed = 0, allocated = 0;
            for (String hash : unique) compressed = Math.addExact(compressed, pak.size(hash));
            if (compressed > MAX_DECODED_BYTES) throw new IOException("Sky frame input exceeds memory budget");
            var constants = new DataLayer[16];
            for (int i = 0; i < constants.length; i++) constants[i] = new DataLayer(i);
            for (int start = 0; start < unique.size(); start += 64) {
              if (obsolete.getAsBoolean()) throw new CancellationException();
              var batch = pak.read(unique.subList(start, Math.min(start + 64, unique.size())));
              for (var entry : batch.entrySet()) {
                var layers = new DataLayer[count];
                try (var in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(entry.getValue())))) {
                    for (int i = 0; i < count; i++) {
                        int kind = in.readUnsignedByte();
                        if (kind <= 15) layers[i] = constants[kind];
                        else if (kind == 17) {
                            allocated += 2048;
                            if (allocated > MAX_DECODED_BYTES) throw new IOException("Expanded sky frame budget");
                            byte[] bytes = new byte[2048]; in.readFully(bytes); layers[i] = new DataLayer(bytes);
                        } else if (kind != 16) throw new IOException("Unknown sky layer");
                    }
                    if (in.read() != -1) throw new IOException("Trailing sky frame");
                }
                decoded.put(entry.getKey(), layers);
              }
            }
            var columns = new HashMap<Long, DataLayer[]>();
            frames.forEach((pos, hash) -> columns.put(pos, decoded.get(hash)));
            return new SkyLightPak(Map.copyOf(keys), Map.copyOf(columns));
        }
    }
}
