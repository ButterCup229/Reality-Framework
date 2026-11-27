package com.reality.common.creator.content;
import com.reality.common.creator.assets.AssetPayloads;

import com.reality.common.creator.schema.GameplayPresentationSchema;
import com.reality.common.creator.schema.ModelAssetSchema;
import com.reality.common.creator.schema.PeekProfileSchema;
import com.reality.common.creator.schema.PlayerRecipientsSchema;
import com.reality.common.creator.schema.TimeConditionSchema;

import com.google.gson.*;
import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.creator.content.ItemBlueprint;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Immutable, world-only copy-on-write definitions. A hash is never a mutable holder slot.
 * No pruning is safe here: unloaded inventories and containers may still reference any snapshot. */
public final class ItemDefinitionSnapshotStore {
    public static final int FORMAT=26, MAX_ENTRIES = 512, MAX_RECORDS = MAX_ENTRIES,
            MAX_RECORD_BYTES = 192_000, MAX_TOTAL_BYTES = 4 * 1024 * 1024;
    public record Entry(int format, String hash, UUID template, ItemBlueprint definition) {
        public Entry {
            if(format<26&&!definition.areas().isEmpty())throw new IllegalArgumentException("物品影响范围需要快照版本 26");
            if(format<24&&com.reality.common.creator.schema.ItemPlayerEffectsSchema.item(definition))throw new IllegalArgumentException("物品玩家效果需要快照版本 24");
            if(format<26&&(com.reality.common.creator.schema.AnimationLayoutSchema.item(definition)))throw new IllegalArgumentException("动画或物品影响范围需要新版存储格式");
            if(format<25&&com.reality.common.creator.schema.AudioEffectsSchema.item(definition))throw new IllegalArgumentException("语音音效需要版本 25");
            if(format<23&&com.reality.common.creator.schema.TimedAttributeSchema.item(definition))throw new IllegalArgumentException("限时属性需要版本 23");
            if(format<22&&PlayerRecipientsSchema.item(definition))throw new IllegalArgumentException("效果玩家名单需要快照版本 22");
            if(format<21&&GameplayPresentationSchema.has(definition))throw new IllegalArgumentException("游戏视听与状态展示需要快照版本 21");
            if(format<20&&(ModelAssetSchema.has(definition)||PeekProfileSchema.has(definition)))throw new IllegalArgumentException("模型／窥视覆盖快照需要版本 20");
            requireHash(hash); Objects.requireNonNull(template); Objects.requireNonNull(definition);
            definition.validatePhysicalItem();
            if(format<18&&definition.events().stream().anyMatch(com.reality.core.creator.script.CanvasPhysicalScripts::scripted))throw new IllegalArgumentException("物理代码需要快照版本 18，旧快照保留");
            if(format<19&&com.reality.core.creator.script.CanvasPhysicalScripts.placed(definition))throw new IllegalArgumentException("放置方块代码需要快照版本 19，旧快照保留");
            if(format<17&&TimeConditionSchema.functionTime(definition))throw new IllegalArgumentException("功能出口时间要求需要版本 17");
            if(format<16&&TimeConditionSchema.objectPeriodicAccumulation(definition))throw new IllegalArgumentException("物理对象周期累计组合需要快照版本 16");
            if(format<15&&TimeConditionSchema.objectPeriodicAny(definition))throw new IllegalArgumentException("物理对象周期任一事件需要快照版本 15");
            if(format<14&&TimeConditionSchema.actionInterval(definition))throw new IllegalArgumentException("动作间隔门控需要快照版本 14");
            if(format<13&&TimeConditionSchema.objectBudgetDelay(definition))throw new IllegalArgumentException("方块储量延迟需要快照版本 13");
            if(format<12&&TimeConditionSchema.itemBudgetDelay(definition))throw new IllegalArgumentException("物品储量完成后延迟需要快照版本 12");
            if(format<11&&TimeConditionSchema.budgetDisplay(definition))throw new IllegalArgumentException("储量显示授权需要快照版本 11");
            if(format<10&&TimeConditionSchema.itemBudgetVisual(definition))throw new IllegalArgumentException("物品储量外观需要快照版本 10");
            if(format<9&&!definition.budgets().isEmpty())throw new IllegalArgumentException("物品计时储量需要快照版本 9");
            if(format<8&&TimeConditionSchema.groundDelay(definition))throw new IllegalArgumentException("地面新建延迟需要快照版本 8");
            if(format<7&&TimeConditionSchema.periodicDelay(definition))throw new IllegalArgumentException("单周期延迟需要快照版本 7");
            if(format<6&&TimeConditionSchema.itemSustained(definition))throw new IllegalArgumentException("物品持续状态需要快照版本 6");
            if (format < 1 || format > FORMAT || format < 2 && TimeConditionSchema.expanded(definition) || format < 3 && TimeConditionSchema.singlePeriodic(definition) || format < 4 && TimeConditionSchema.reactive(definition) || format < 5 && TimeConditionSchema.budget(definition) || !template.equals(definition.id()) || !hash.equals(fingerprint(definition)))
                throw new IllegalArgumentException("物品快照版本、身份或内容哈希不一致");
        }
    }
    private record Prepared(String hash, byte[] bytes, boolean existing) {}
    private final Path root;
    private final Map<String, ItemBlueprint> snapshots = new HashMap<>();
    private long totalBytes;

    public ItemDefinitionSnapshotStore(Path data) throws IOException {
        root = data.toAbsolutePath().normalize().resolve("item-definition-snapshots"); safe(root);
        if (!Files.exists(root)) return;
        try (var files = Files.newDirectoryStream(root, "*.json")) {
            for (var file : files) {
                safe(file); long size = Files.size(file);
                if (snapshots.size() >= MAX_ENTRIES || size > MAX_RECORD_BYTES || totalBytes + size > MAX_TOTAL_BYTES)
                    throw new IOException("物品快照超过容量，全部原文件保留");
                var row = read(file);
                if (!file.getFileName().toString().equals(row.hash() + ".json") || snapshots.putIfAbsent(row.hash(), row.definition()) != null)
                    throw new IOException("物品快照文件名或内容身份不一致，原文件保留");
                totalBytes += size;
            }
        }
    }
    public synchronized Optional<ItemBlueprint> find(String hash) { requireHash(hash); return Optional.ofNullable(snapshots.get(hash)); }
    public synchronized Collection<ItemBlueprint> all() { return List.copyOf(snapshots.values()); }
    public synchronized Map<String, ItemBlueprint> entries() { return Map.copyOf(snapshots); }

    /** Canonical object keys and semantic sets; graph/card/condition/event arrays retain their order. */
    public static String fingerprint(ItemBlueprint definition) {
        return AssetPayloads.sha256(canonical(com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(Objects.requireNonNull(definition)))
                .toString().getBytes(StandardCharsets.UTF_8));
    }
    private static JsonElement canonical(JsonElement value) {
        if (value.isJsonObject()) {
            var object = value.getAsJsonObject(); var result = new JsonObject();
            // These are the only Set fields reachable from the typed ItemBlueprint contract.
            boolean scriptAccess = object.has("variables") && object.has("read") && object.has("write")
                    && object.has("nativeStatuses") && object.has("buffs");
            for (String key : new TreeSet<>(object.keySet())) {
                var child = canonical(object.get(key));
                if (child.isJsonArray() && (key.equals("actions") || scriptAccess && Set.of("read", "write", "nativeStatuses", "buffs").contains(key))) {
                    var sorted = new JsonArray(); child.getAsJsonArray().asList().stream().sorted(Comparator.comparing(JsonElement::toString)).forEach(sorted::add); child = sorted;
                }
                result.add(key, child);
            }
            return result;
        }
        if (value.isJsonArray()) { var result = new JsonArray(); value.getAsJsonArray().forEach(v -> result.add(canonical(v))); return result; }
        return value;
    }
    private static void requireHash(String hash) {
        if (!validHash(hash)) throw new IllegalArgumentException("物品快照哈希无效");
    }
    /** Hot item lookups must not compile a regular expression for every render/event. */
    public static boolean validHash(String hash){
        if(hash==null||hash.length()!=64)return false;
        for(int i=0;i<64;i++){char c=hash.charAt(i);if(!(c>='0'&&c<='9'||c>='a'&&c<='f'))return false;}
        return true;
    }
    /** Pure preflight. It never creates a directory, installs a snapshot, or evicts an old one. */
    public synchronized String validateSave(ItemBlueprint definition) throws IOException { return prepare(definition).hash(); }
    private Prepared prepare(ItemBlueprint definition) throws IOException {
        Objects.requireNonNull(definition); String hash = fingerprint(definition); var file = root.resolve(hash + ".json"); safe(file);
        var known = snapshots.get(hash);
        if (known != null) {
            if (!known.equals(definition)) throw new IllegalArgumentException("相同快照哈希对应不同内容，拒绝覆盖");
            if (!Files.exists(file) || !read(file).definition().equals(definition))
                throw new IOException("已有物品快照缺失或被修改，未重建或覆盖原文件");
            return new Prepared(hash, null, true);
        }
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("存在未索引的物品快照，保留原件；请重新加载世界数据");
        byte[] bytes = com.reality.common.creator.schema.CreatorJson.JSON.toJson(new Entry(FORMAT, hash, definition.id(), definition)).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_RECORD_BYTES || totalBytes + bytes.length > MAX_TOTAL_BYTES || snapshots.size() >= MAX_ENTRIES)
            throw new IllegalStateException("物品快照容量已满，未清理仍可能被引用的旧快照；未应用此次修改");
        return new Prepared(hash, bytes, false);
    }
    public synchronized String save(ItemBlueprint definition) throws IOException {
        var prepared = prepare(definition); if (prepared.existing()) return prepared.hash();
        Files.createDirectories(root); safe(root); var file = root.resolve(prepared.hash() + ".json"); safe(file);
        var temporary = Files.createTempFile(root, "snapshot-", ".tmp");
        try {
            try (var output = FileChannel.open(temporary, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                var bytes = ByteBuffer.wrap(prepared.bytes()); while (bytes.hasRemaining()) output.write(bytes); output.force(true);
            }
            safe(file); safe(temporary);
            // Atomic hard-link installation cannot replace an existing destination. ATOMIC_MOVE
            // alone may replace it on some filesystems, even without REPLACE_EXISTING.
            try { Files.createLink(file, temporary); }
            catch (UnsupportedOperationException unsupported) { throw new IOException("此世界文件系统不支持不可覆盖的原子快照发布", unsupported); }
            snapshots.put(prepared.hash(), definition); totalBytes += prepared.bytes().length;
            return prepared.hash();
        } finally { Files.deleteIfExists(temporary); }
    }
    private Entry read(Path file) throws IOException {
        safe(file);
        try (var input = Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(MAX_RECORD_BYTES + 1);
            if (bytes.length > MAX_RECORD_BYTES) throw new IOException("物品快照过大，原文件保留");
            try { return Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString(), Entry.class)); }
            catch (RuntimeException invalid) { throw new IOException("物品快照损坏，禁止猜测模板或覆盖原文件：" + file, invalid); }
        }
    }
    private void safe(Path path) throws IOException {
        if (!path.normalize().startsWith(root)) throw new IOException("物品快照路径越界");
        com.reality.common.path.SafePathAncestors.validateRealAncestors(path);
        new DefaultRealityPathService().validatePathSafety(path, path.equals(root) ? root.getParent() : root, null);
        if (Files.exists(root, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) throw new IOException("物品快照目录不安全");
        if (!path.equals(root) && Files.exists(path, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("物品快照文件不安全");
    }
}
