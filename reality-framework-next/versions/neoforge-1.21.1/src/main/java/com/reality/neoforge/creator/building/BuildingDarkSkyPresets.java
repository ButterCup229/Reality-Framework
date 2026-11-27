package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingPreparedExtras;
import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.ChunkPos;

import java.io.*;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Saved with the structural PAK, on its IO executor. The index contains only
 * authored, immutable zero candidates. No world object or runtime registry ID is saved. */
public final class BuildingDarkSkyPresets implements BuildingPreparedExtras {
    private static final String PREFIX = "sky-zero/";
    private static final String EMPTY_INDEX = "sky-zero-empty-v1";
    // Each PAK frame is bounded at 3 MiB (8-byte header, 9 bytes per candidate).
    private static final int MAX_SECTIONS = (3*1024*1024-8)/9;
    private volatile long generation;
    long generation() { return generation; }
    private static final int MAGIC = 0x534B5A31;
    private final Map<String, Map<String, Card>> boards = new ConcurrentHashMap<>();

    static final class Index {
        final long[] keys;
        final byte[] flags;
        Index(long[] keys, byte[] flags) { this.keys = keys; this.flags = flags; }
        int get(long section) {
            int i = Arrays.binarySearch(keys, section);
            return i < 0 ? 0 : flags[i];
        }
        byte[] encode() throws IOException {
            var bytes = new ByteArrayOutputStream(8 + keys.length * 9);
            try (var out = new DataOutputStream(bytes)) {
                out.writeInt(MAGIC); out.writeInt(keys.length);
                for (int i = 0; i < keys.length; i++) { out.writeLong(keys[i]); out.writeByte(flags[i]); }
            }
            return bytes.toByteArray();
        }
        static Index decode(byte[] bytes) throws IOException {
            try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
                if (in.readInt() != MAGIC) throw new IOException("Invalid dark sky index");
                int count = in.readInt();
                if (count < 0 || count > MAX_SECTIONS || bytes.length != 8L + count * 9L)
                    throw new IOException("Invalid dark sky index length");
                var keys = new long[count]; var flags = new byte[count];
                for (int i = 0; i < count; i++) {
                    keys[i] = in.readLong(); flags[i] = in.readByte();
                    if ((i > 0 && keys[i-1] >= keys[i]) || flags[i] < 1 || flags[i] > 3)
                        throw new IOException("Invalid dark sky entry");
                }
                return new Index(keys, flags);
            }
        }
    }
    private record Card(WeakReference<Map<String, BuildingScene.Cell>> cells, BuildingScene.Box box,
                        boolean empty, Index index) {}
    private static Map<String, BuildingScene.Cell> cells(BuildingScene.Recording record, String card) {
        return card.equals("base") ? record.base() : record.states().get(card);
    }

    Index index(BuildingScene.Recording record, String id) {
        var board = boards.get(record.config().id());
        var card = board == null ? null : board.get(id);
        var source = cells(record, id);
        if (card == null || source == null || card.cells.get() != source || !card.box.equals(record.config().boxFor(id))
                || card.empty != record.config().emptyCard(id)) return null;
        return card.index;
    }
    public int flags(BuildingScene.Recording record, String card, long section) {
        var index=index(record,card);
        return index==null?0:index.get(section);
    }
    void forget(String id) { boards.remove(id); }
    @Override public int version() { return 1; }

    @Override public Map<String, byte[]> prepare(BuildingSceneStore.Entry entry) throws IOException {
        var record = entry.published();
        if (record == null) return Map.of();
        var result = new LinkedHashMap<String, byte[]>();
        var opaque = new HashMap<String, Boolean>();
        var cards = new ArrayList<String>();
        for(var phase:record.config().phases()) if(record.states().containsKey(phase.id()))cards.add(phase.id());
        if (!record.config().rootRemoved()) cards.add("base");
        for (String card : cards) {
            var index = cook(record, card, opaque);
            if (index.keys.length > 0) result.put(PREFIX + card, index.encode());
        }
        // Distinguish a cooked empty index from an older optional lighting provider.
        if (result.isEmpty()) result.put(EMPTY_INDEX, new Index(new long[0], new byte[0]).encode());
        return result;
    }
    @Override public void loaded(BuildingSceneStore.Entry entry, Map<String, byte[]> frames) throws IOException {
        var record = entry.published();
        if (record == null) return;
        if (frames.isEmpty()) throw new IOException("Missing sky preset index");
        var board = new HashMap<String, Card>();
        for (var frame : frames.entrySet()) {
            if (frame.getKey().equals(EMPTY_INDEX)) {
                if (frames.size() != 1 || Index.decode(frame.getValue()).keys.length != 0)
                    throw new IOException("Invalid empty sky preset index");
                continue;
            }
            if (!frame.getKey().startsWith(PREFIX)) throw new IOException("Unknown sky preset format");
            String id = frame.getKey().substring(PREFIX.length());
            var source = cells(record,id);
            if (source != null) board.put(id,new Card(new WeakReference<>(source), record.config().boxFor(id),
                    record.config().emptyCard(id), Index.decode(frame.getValue())));
        }
        boards.put(record.config().id(), Map.copyOf(board));
        generation++;
    }

    private static boolean opaque(String state) {
        if (!state.startsWith("minecraft:") || state.equals("minecraft:air")) return false;
        try {
            return PortableDarkSky.opaque(BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(),state,false).blockState());
        } catch (CommandSyntaxException invalid) { return false; }
    }
    private static int[] openRays() {
        int[] rays = new int[256];
        Arrays.fill(rays,Integer.MIN_VALUE);
        return rays;
    }
    static Index cook(BuildingScene.Recording record, String card, Map<String, Boolean> opacity) throws IOException {
        var tops = new Long2ObjectOpenHashMap<int[]>();
        var candidates = new Long2ByteOpenHashMap();
        var box = record.config().boxFor(card);
        boolean empty = record.config().emptyCard(card);
        for (var row : record.cardProjectionSlices(card,List.of()).entrySet()) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Sky cook cancelled");
            var s = BuildingScene.Pos.parse(row.getKey()); var slice = row.getValue();
            int x0 = s.x()<<4, y0 = s.y()<<4, z0 = s.z()<<4;
            boolean whole = x0 >= box.min().x() && x0+15 <= box.max().x()
                    && y0 >= box.min().y() && y0+15 <= box.max().y() && z0 >= box.min().z() && z0+15 <= box.max().z();
            long key = SectionPos.asLong(s.x(),s.y(),s.z()), column = ChunkPos.asLong(s.x(),s.z());
            if (whole && (empty || slice.first().size() == 4096)) candidates.put(key,(byte)0);
            if (slice.first().isEmpty()) continue;
            var prepared=whole?slice.prepared():null;
            if(prepared!=null){
                int blockers=0;
                for(String state:prepared.palette())if(opacity.computeIfAbsent(state,BuildingDarkSkyPresets::opaque))blockers++;
                if(blockers==0)continue;
                if(blockers==prepared.palette().size()){
                    var rays=tops.computeIfAbsent(column,k->openRays());
                    for(int i=0;i<256;i++)rays[i]=Math.max(rays[i],y0+16);
                    candidates.put(key,(byte)PortableDarkSky.SHELL);
                    continue;
                }
            }
            var uniform = whole ? slice.uniformBoxCell(s) : null;
            if (uniform != null) {
                if (opacity.computeIfAbsent(uniform.block(),BuildingDarkSkyPresets::opaque)) {
                    int[] rays = tops.computeIfAbsent(column,k -> openRays());
                    for (int i = 0; i < 256; i++) rays[i] = Math.max(rays[i],y0+16);
                    candidates.put(key,(byte)PortableDarkSky.SHELL);
                }
                continue;
            }
            var local = slice.localCells(s);
            if (local == null) {
                local = new BuildingScene.Cell[4096]; var target = local;
                slice.visit((p,cell) -> target[((p.x()&15)<<8)|((p.z()&15)<<4)|(p.y()&15)] = cell);
            }
            var occupied = new BitSet(4096);
            for (int i = 0; i < local.length; i++) {
                var cell = local[i];
                if (cell != null && opacity.computeIfAbsent(cell.block(),BuildingDarkSkyPresets::opaque))
                    occupied.set(i);
            }
            if (occupied.isEmpty()) continue;
            var rays = tops.computeIfAbsent(column,k -> openRays());
            // Projection cells use X/Z/Y bit order. Native sky rays use X + 16*Z.
            for (int i = occupied.nextSetBit(0); i >= 0; i = occupied.nextSetBit(i+1)) {
                int ray = (i>>>8) | (i&240);
                rays[ray] = Math.max(rays[ray],y0+(i&15)+1);
            }
            if (candidates.containsKey(key) && PortableDarkSky.sealed((x,y,z)->occupied.get((x<<8)|(z<<4)|y)))
                candidates.put(key,(byte)PortableDarkSky.SHELL);
        }
        var ceilings = new Long2IntOpenHashMap();
        for (var it = candidates.long2ByteEntrySet().fastIterator(); it.hasNext();) {
            var row = it.next(); long key = row.getLongKey();
            int cx=SectionPos.x(key), cz=SectionPos.z(key);
            int ceiling = ceilings.computeIfAbsent(ChunkPos.asLong(cx,cz), ignored ->
                    PortableDarkSky.darkThrough(cx,cz,(x,z)->tops.get(ChunkPos.asLong(x,z))));
            if ((SectionPos.y(key)<<4)+15 <= ceiling) row.setValue((byte)(row.getByteValue()|PortableDarkSky.ROOF));
            else if (row.getByteValue() == 0) it.remove();
        }
        // Derived data is optional. Oversized cards still commit all structural frames.
        if (candidates.size() > MAX_SECTIONS) return new Index(new long[0],new byte[0]);
        long[] keys = candidates.keySet().toLongArray(); Arrays.sort(keys);
        byte[] flags = new byte[keys.length];
        for (int i = 0; i < keys.length; i++) flags[i] = candidates.get(keys[i]);
        return new Index(keys,flags);
    }
}
