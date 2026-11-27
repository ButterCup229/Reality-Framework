package com.reality.common.creator.content;

import com.reality.common.creator.schema.GameplayPresentationSchema;
import com.reality.common.creator.schema.ModelAssetSchema;
import com.reality.common.creator.schema.PlayerRecipientsSchema;
import com.reality.common.creator.schema.TimeConditionSchema;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** World-only authored configuration. Native entity values, health and event progress stay
 * entity-owned; the same UUID carries its override across dimensions and chunk unloads. */
public final class EntityInstanceOverrideStore {
    public static final int FORMAT=20, MAX_RECORDS = 4096, MAX_RECORD_BYTES = 256_000, MAX_TOTAL_BYTES = 16_000_000;
    public record Locator(UUID instance, UUID template) {
        public Locator { Objects.requireNonNull(instance); Objects.requireNonNull(template); }
    }
    /** Inheritance is a retained revision, not record deletion; stale editors cannot exploit ABA. */
    public record Entry(int format, Locator locator, long revision, EntityBlueprint definition) {
        public Entry {
            if(format<20&&(com.reality.common.creator.schema.AnimationLayoutSchema.entity(definition)))throw new IllegalArgumentException("动画或物品影响范围需要新版存储格式");
            if(format<19&&com.reality.common.creator.schema.AudioEffectsSchema.entity(definition))throw new IllegalArgumentException("语音音效需要版本 19");
            if(format<18&&com.reality.common.creator.schema.TimedAttributeSchema.entity(definition))throw new IllegalArgumentException("限时属性需要版本 18");
            if(format<17&&PlayerRecipientsSchema.entity(definition))throw new IllegalArgumentException("效果玩家名单需要生物实例版本 17");
            if(format<16&&definition!=null&&(definition.hasSharedAbilities()||GameplayPresentationSchema.has(definition)))throw new IllegalArgumentException("共享生物属性、AI 或新版视听／状态显示实例需要版本 16");
            if(format<14&&ModelAssetSchema.has(definition))throw new IllegalArgumentException("生物模型实例需要版本 14");
            if(format<15&&definition!=null&&(definition.hasAttitude()||definition.hasPerPlayerCollision()))throw new IllegalArgumentException("生物态度或按玩家穿过实例需要版本 15");
            if (format < 1 || format > FORMAT || format < 2 && TimeConditionSchema.expanded(definition) || format < 3 && TimeConditionSchema.singlePeriodic(definition) || format < 4 && TimeConditionSchema.reactive(definition) || format < 5 && TimeConditionSchema.budget(definition)||format<6&&TimeConditionSchema.periodicDelay(definition)||format<7&&TimeConditionSchema.budgetDisplay(definition)||format<8&&TimeConditionSchema.objectBudgetDelay(definition)||format<9&&TimeConditionSchema.actionInterval(definition)||format<10&&TimeConditionSchema.objectPeriodicAny(definition)||format<11&&TimeConditionSchema.objectPeriodicAccumulation(definition)) throw new IllegalArgumentException("实体实例覆盖版本不支持");
            Objects.requireNonNull(locator);
            if(format<12&&TimeConditionSchema.functionTime(definition))throw new IllegalArgumentException("功能出口时间要求需要实例版本 12");
            if(format<13&&com.reality.core.creator.script.CanvasPhysicalScripts.scripted(definition))throw new IllegalArgumentException("生物代码需要实例版本 13");
            if (revision < 1) throw new IllegalArgumentException("实体实例覆盖修订号无效");
            if (definition != null && !definition.id().equals(locator.template()))
                throw new IllegalArgumentException("实体实例覆盖不能更换原模板身份");
        }
        public boolean overridden() { return definition != null; }
    }
    private final Path root;
    private final Map<UUID, Entry> entries = new HashMap<>();
    private final Map<UUID, Integer> sizes = new HashMap<>();
    private long totalBytes, writes;

    public EntityInstanceOverrideStore(Path data) throws IOException {
        root = data.toAbsolutePath().normalize().resolve("entity-instance-overrides"); safeRoot();
        if (!Files.exists(root)) return;
        try (var files = Files.newDirectoryStream(root, "*.json")) {
            for (var file : files) {
                if (entries.size() >= MAX_RECORDS) throw new IOException("实体实例覆盖记录超过容量；原文件保留");
                safe(file); long size = Files.size(file);
                if (size > MAX_RECORD_BYTES || totalBytes + size > MAX_TOTAL_BYTES)
                    throw new IOException("实体实例覆盖数据超过容量；原文件保留");
                try {
                    String name = file.getFileName().toString(); var id = UUID.fromString(name.substring(0, name.length() - 5));
                    if (!name.equals(id + ".json")) throw new IllegalArgumentException("实体实例覆盖文件身份无效");
                    var row = Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(file), Entry.class));
                    if (!row.locator().instance().equals(id) || entries.putIfAbsent(id, row) != null)
                        throw new IllegalArgumentException("实体实例覆盖身份重复或不匹配");
                    sizes.put(id, Math.toIntExact(size)); totalBytes += size;
                } catch (RuntimeException error) {
                    throw new IOException("实体实例覆盖损坏，禁止退回模板或覆盖原文件：" + file, error);
                }
            }
        }
        try { com.reality.common.creator.assets.VisualAssetBudget.validateVisualAssetReferences(visualAssets()); }
        catch (RuntimeException error) { throw new IOException("实体实例贴图超过容量或相互冲突；原文件保留", error); }
    }
    public Optional<Entry> find(Locator locator) {
        var row = entries.get(locator.instance());
        if (row != null && !row.locator().equals(locator))
            throw new IllegalStateException("同一实体 UUID 已对应另一模板，拒绝借用覆盖");
        return Optional.ofNullable(row);
    }
    public long revision(Locator locator) { return find(locator).map(Entry::revision).orElse(0L); }
    public int size() { return entries.size(); }
    public long writes() { return writes; }
    /** Includes durable overrides for entities that are unloaded or in other dimensions. */
    public Set<VisualAssetReference> visualAssets() { return collectVisualAssets(null, null); }
    public Set<VisualAssetReference> visualAssetsAfter(UUID instance, EntityBlueprint replacement) {
        return collectVisualAssets(Objects.requireNonNull(instance), replacement);
    }
    private Set<VisualAssetReference> collectVisualAssets(UUID excluded, EntityBlueprint replacement) {
        var assets = new HashSet<VisualAssetReference>();
        for (var entry : entries.values()) if (!entry.locator().instance().equals(excluded)) addVisualAssets(assets, entry.definition());
        addVisualAssets(assets, replacement); return Set.copyOf(assets);
    }
    private static void addVisualAssets(Set<VisualAssetReference> assets, EntityBlueprint definition) {
        if (definition != null) assets.addAll(definition.visualAssets());
    }
    /** Pure deterministic preflight: no directories, files, values or revisions are changed. */
    public Entry validateReplace(Locator locator, long expectedRevision, EntityBlueprint definition) throws IOException {
        var previous = find(locator).orElse(null); long current = previous == null ? 0 : previous.revision();
        if (expectedRevision != current) throw new IllegalStateException("实体实例已被其他创作者修改，请重新读取");
        var next = new Entry(FORMAT, locator, Math.addExact(current, 1), definition);
        if (previous == null && entries.size() >= MAX_RECORDS) throw new IllegalStateException("实体实例覆盖记录容量已满；未删除旧数据");
        com.reality.common.creator.assets.VisualAssetBudget.validateVisualAssetReferences(visualAssetsAfter(locator.instance(), definition));
        byte[] encoded = com.reality.common.creator.schema.CreatorJson.JSON.toJson(next).getBytes(StandardCharsets.UTF_8); int old = sizes.getOrDefault(locator.instance(), 0);
        if (encoded.length > MAX_RECORD_BYTES || totalBytes - old + encoded.length > MAX_TOTAL_BYTES)
            throw new IllegalStateException("实体实例覆盖数据容量已满；旧数据保留，未应用此次更改");
        safe(root.resolve(locator.instance() + ".json")); return next;
    }
    public Entry replace(Locator locator, long expectedRevision, EntityBlueprint definition) throws IOException {
        var next = validateReplace(locator, expectedRevision, definition);
        byte[] encoded = com.reality.common.creator.schema.CreatorJson.JSON.toJson(next).getBytes(StandardCharsets.UTF_8); int old = sizes.getOrDefault(locator.instance(), 0);
        var file = root.resolve(locator.instance() + ".json"); Files.createDirectories(root); safe(file);
        var previous=entries.get(locator.instance());
        if(previous!=null&&previous.format()<FORMAT&&Files.exists(file,LinkOption.NOFOLLOW_LINKS)){
            var backup=Files.createTempFile(root,"override-v"+previous.format()+"-",".backup");safe(backup);
            Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING,LinkOption.NOFOLLOW_LINKS);
        }
        var temporary = Files.createTempFile(root, "override-", ".tmp");
        try { Files.write(temporary, encoded); Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        finally { Files.deleteIfExists(temporary); }
        entries.put(locator.instance(), next); sizes.put(locator.instance(), encoded.length); totalBytes += encoded.length - old; writes++; return next;
    }
    private void safeRoot() throws IOException {
        com.reality.common.path.SafePathAncestors.validateRealAncestors(root);
        if (Files.exists(root, LinkOption.NOFOLLOW_LINKS) && (Files.isSymbolicLink(root) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)))
            throw new IOException("不安全的实体实例覆盖目录");
        new DefaultRealityPathService().validatePathSafety(root, root.getParent(), null);
    }
    private void safe(Path file) throws IOException {
        safeRoot(); new DefaultRealityPathService().validatePathSafety(file, root, null);
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS) && (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)))
            throw new IOException("不安全的实体实例覆盖文件");
    }
}
