package com.reality.common.creator.building;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.util.*;

/** Streams old, monolithic recordings without retaining a JSON tree or full temporary cell maps.
 * Shared slices are interned for this one entry only, never in a process-wide cache. */
final class BuildingSceneLegacyReader {
    private static final Gson JSON = new Gson();
    private static final TypeToken<Map<String, BuildingScene.Box>> BOXES = new TypeToken<>() {};
    private record Fingerprint(String section, int hash) {}
    private final Map<String, BuildingScene.Cell> palette = new HashMap<>();
    private final Map<Fingerprint, List<BuildingCellMap.Slice>> slices = new HashMap<>();

    BuildingSceneStore.Entry read(JsonReader in) throws IOException {
        long revision = 0;
        BuildingScene.Recording draft = null, published = null;
        boolean enabled = false;
        String lastCopyId = null;
        var fields = new HashSet<String>();
        in.beginObject();
        while (in.hasNext()) {
            BuildingSceneStore.checkLoadingInterrupted();
            String name = field(in, fields);
            switch (name) {
                case "revision" -> revision = in.nextLong();
                case "draft" -> draft = recording(in);
                case "published" -> published = recording(in);
                case "enabled" -> enabled = in.nextBoolean();
                case "lastCopyId" -> { if (in.peek() == JsonToken.NULL) in.nextNull(); else lastCopyId = in.nextString(); }
                default -> in.skipValue();
            }
        }
        in.endObject();
        if (in.peek() != JsonToken.END_DOCUMENT) throw new IOException("建筑记录末尾有多余内容");
        return new BuildingSceneStore.Entry(revision, draft, published, enabled, lastCopyId);
    }

    private BuildingScene.Recording recording(JsonReader in) throws IOException {
        if (in.peek() == JsonToken.NULL) { in.nextNull(); return null; }
        BuildingScene.Config config = null;
        BuildingCellMap original = null, base = null;
        Map<String, Map<String, BuildingScene.Cell>> states = null;
        Map<String, BuildingScene.Box> initialized = Map.of();
        var fields = new HashSet<String>();
        in.beginObject();
        while (in.hasNext()) {
            BuildingSceneStore.checkLoadingInterrupted();
            switch (field(in, fields)) {
                case "config" -> config = JSON.getAdapter(BuildingScene.Config.class).read(in);
                case "original" -> original = cells(in);
                case "base" -> base = cells(in);
                case "states" -> {
                    states = new LinkedHashMap<>();
                    in.beginObject();
                    while (in.hasNext()) {
                        BuildingSceneStore.checkLoadingInterrupted();
                        String id = in.nextName();
                        UUID.fromString(id);
                        if (states.containsKey(id) || states.size() >= 32) throw new IOException("建筑状态重复或超过 32 个");
                        states.put(id, cells(in));
                    }
                    in.endObject();
                }
                case "initialized" -> initialized = JSON.getAdapter(BOXES).read(in);
                default -> in.skipValue();
            }
        }
        in.endObject();
        if (config == null || original == null || base == null || states == null) throw new IOException("建筑记录缺失");
        // Recording trusts internal immutable maps, so validate persisted coordinates here.
        if (!original.keySet().containsAll(base.keySet())) throw new IOException("建筑记录缺少原始坐标");
        for (var map : states.values()) if (!original.keySet().containsAll(map.keySet())) throw new IOException("建筑状态缺少原始坐标");
        return new BuildingScene.Recording(config, original, base, states, initialized);
    }

    private BuildingCellMap cells(JsonReader in) throws IOException {
        // Fixed 4096-slot arrays avoid millions of temporary coordinate strings/map nodes.
        var pending = new HashMap<String, BuildingScene.Cell[]>();
        in.beginObject();
        while (in.hasNext()) {
            BuildingSceneStore.checkLoadingInterrupted();
            var pos = BuildingScene.Pos.parse(in.nextName());
            String section = (pos.x() >> 4) + "," + (pos.y() >> 4) + "," + (pos.z() >> 4);
            var cells = pending.computeIfAbsent(section, key -> new BuildingScene.Cell[4096]);
            int local = (pos.x() & 15) << 8 | (pos.y() & 15) << 4 | (pos.z() & 15);
            if (cells[local] != null) throw new IOException("建筑坐标重复：" + pos.key());
            String block = null;
            var fields = new HashSet<String>();
            in.beginObject();
            while (in.hasNext()) {
                BuildingSceneStore.checkLoadingInterrupted();
                if (field(in, fields).equals("block")) block = in.nextString(); else in.skipValue();
            }
            in.endObject();
            cells[local] = palette.computeIfAbsent(Objects.requireNonNull(block, "建筑方块状态缺失"), BuildingScene.Cell::new);
        }
        in.endObject();
        var result = new HashMap<String, BuildingCellMap.Slice>();
        for (var it = pending.entrySet().iterator(); it.hasNext();) {
            var part = it.next();
            result.put(part.getKey(), freeze(part.getKey(), part.getValue()));
            it.remove();
        }
        return BuildingCellMap.fromSlices(result);
    }

    private BuildingCellMap.Slice freeze(String section, BuildingScene.Cell[] cells) {
        var fingerprint = new Fingerprint(section, Arrays.hashCode(cells));
        var candidates = slices.computeIfAbsent(fingerprint, key -> new ArrayList<>());
        int[] origin = Arrays.stream(section.split(",")).mapToInt(Integer::parseInt).map(v -> v << 4).toArray();
        int count = 0;
        for (var cell : cells) if (cell != null) count++;
        for (var candidate : candidates) {
            if (candidate.size() != count) continue;
            boolean same = true;
            for (int i = 0; i < cells.length; i++) if (cells[i] != null && !cells[i].equals(candidate.get(key(origin, i)))) { same = false; break; }
            if (same) return candidate;
        }
        var entries = new HashMap<String, BuildingScene.Cell>();
        for (int i = 0; i < cells.length; i++) if (cells[i] != null) entries.put(key(origin, i), cells[i]);
        var result = BuildingCellMap.copyOf(entries).storageSlices().get(section);
        candidates.add(result);
        return result;
    }

    private static String key(int[] origin, int local) {
        return (origin[0] + (local >> 8)) + "," + (origin[1] + (local >> 4 & 15)) + "," + (origin[2] + (local & 15));
    }

    private static String field(JsonReader in, Set<String> fields) throws IOException {
        String name = in.nextName();
        if (!fields.add(name)) throw new IOException("建筑记录字段重复：" + name);
        return name;
    }
}
