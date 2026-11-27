package com.reality.common.creator.content;

import com.reality.common.creator.schema.GameplayPresentationSchema;
import com.reality.common.creator.schema.ModelAssetSchema;
import com.reality.common.creator.schema.PeekProfileSchema;
import com.reality.common.creator.schema.PlayerRecipientsSchema;
import com.reality.common.creator.schema.TimeConditionSchema;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** World-authoritative configuration only. Physical values, inventory and progress stay chunk-owned.
 * All bounded records are loaded once; resolving an active block never opens a JSON file. */
public final class BlockInstanceOverrideStore {
    public static final int FORMAT=19,MAX_RECORDS=4096,MAX_RECORD_BYTES=256_000,MAX_TOTAL_BYTES=16_000_000;
    public record Locator(UUID instance,String dimension,long position,UUID item,UUID flow){
        public Locator{Objects.requireNonNull(instance);Objects.requireNonNull(item);Objects.requireNonNull(flow);
            if(dimension==null||!dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))throw new IllegalArgumentException("实例维度无效");}
    }
    /** A null definition is an inheritance tombstone. Retaining its revision prevents ABA edits. */
    public record Entry(int format,Locator locator,long revision,BlockBlueprint definition){
        public Entry{
            if(format<19&&(com.reality.common.creator.schema.AnimationLayoutSchema.block(definition)))throw new IllegalArgumentException("动画或物品影响范围需要新版存储格式");
            if(format<18&&com.reality.common.creator.schema.AudioEffectsSchema.block(definition))throw new IllegalArgumentException("语音音效需要版本 18");
            if(format<17&&com.reality.common.creator.schema.TimedAttributeSchema.block(definition))throw new IllegalArgumentException("限时属性需要版本 17");if(format<16&&PlayerRecipientsSchema.block(definition))throw new IllegalArgumentException("效果玩家名单需要方块实例版本 16");
            if(format<14&&(ModelAssetSchema.has(definition)||PeekProfileSchema.has(definition)))throw new IllegalArgumentException("方块模型／窥视覆盖实例需要版本 14");if(format<1||format>FORMAT||format<2&&TimeConditionSchema.expanded(definition)||format<3&&TimeConditionSchema.singlePeriodic(definition)||format<4&&TimeConditionSchema.reactive(definition) || format < 5 && TimeConditionSchema.budget(definition)||format<6&&TimeConditionSchema.periodicDelay(definition)||format<7&&TimeConditionSchema.budgetDisplay(definition)||format<8&&TimeConditionSchema.objectBudgetDelay(definition)||format<9&&TimeConditionSchema.actionInterval(definition)||format<10&&TimeConditionSchema.objectPeriodicAny(definition)||format<11&&TimeConditionSchema.objectPeriodicAccumulation(definition))throw new IllegalArgumentException("实例覆盖版本不支持");Objects.requireNonNull(locator);
            if(format<12&&TimeConditionSchema.functionTime(definition))throw new IllegalArgumentException("功能出口时间要求需要实例版本 12");
            if(format<13&&com.reality.core.creator.script.CanvasPhysicalScripts.scripted(definition))throw new IllegalArgumentException("方块代码需要实例版本 13");
            if(revision<1)throw new IllegalArgumentException("实例覆盖修订号无效");
            if(format<15&&GameplayPresentationSchema.has(definition))throw new IllegalArgumentException("游戏视听与状态展示需要方块实例版本 15");
            if(definition!=null&&!definition.id().equals(locator.flow()))throw new IllegalArgumentException("覆盖不能更换原放置流程身份");}
        public boolean overridden(){return definition!=null;}
    }
    private final Path root;
    private final Map<UUID,Entry> entries=new HashMap<>();
    private final Map<UUID,Integer> sizes=new HashMap<>();
    private long totalBytes,writes;
    public BlockInstanceOverrideStore(Path data)throws IOException{
        root=data.toAbsolutePath().normalize().resolve("block-instance-overrides");safeRoot();
        if(!Files.exists(root))return;
        try(var files=Files.newDirectoryStream(root,"*.json")){
            for(var file:files){
                if(entries.size()>=MAX_RECORDS)throw new IOException("实例覆盖记录超过容量；原文件保留");
                safe(file);long size=Files.size(file);
                if(size>MAX_RECORD_BYTES||totalBytes+size>MAX_TOTAL_BYTES)throw new IOException("实例覆盖数据超过容量；原文件保留");
                try{
                    String name=file.getFileName().toString();var id=UUID.fromString(name.substring(0,name.length()-5));
                    if(!name.equals(id+".json"))throw new IllegalArgumentException("实例覆盖文件身份无效");
                    var row=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(file),Entry.class));
                    if(!row.locator().instance().equals(id)||entries.putIfAbsent(id,row)!=null)throw new IllegalArgumentException("实例覆盖身份重复或不匹配");
                    sizes.put(id,Math.toIntExact(size));totalBytes+=size;
                }catch(RuntimeException error){throw new IOException("实例覆盖损坏，禁止退回模板或覆盖原文件："+file,error);}
            }
        }
    }
    public Optional<Entry> find(Locator locator){
        var row=entries.get(locator.instance());
        if(row!=null&&!row.locator().equals(locator))throw new IllegalStateException("实例身份对应另一位置或模板，拒绝借用覆盖");
        return Optional.ofNullable(row);
    }
    public long revision(Locator locator){return find(locator).map(Entry::revision).orElse(0L);}
    public int size(){return entries.size();}
    public long writes(){return writes;}
    /** Includes every saved override, even when its world/chunk is not currently loaded. This
     * is a publication preflight view, not part of the per-block gameplay resolution path. */
    public Set<VisualAssetReference> visualAssets(){return collectVisualAssets(null,null);}
    /** Replacement is evaluated without mutating the store. Null restores inheritance and thus
     * removes only that instance's private references, not references shared by other instances. */
    public Set<VisualAssetReference> visualAssetsAfter(UUID instance,BlockBlueprint replacement){
        return collectVisualAssets(Objects.requireNonNull(instance),replacement);
    }
    private Set<VisualAssetReference> collectVisualAssets(UUID excluded,BlockBlueprint replacement){
        var assets=new HashSet<VisualAssetReference>();
        for(var entry:entries.values())if(!entry.locator().instance().equals(excluded))addVisualAssets(assets,entry.definition());
        addVisualAssets(assets,replacement);return Set.copyOf(assets);
    }
    private static void addVisualAssets(Set<VisualAssetReference> assets,BlockBlueprint definition){
        if(definition!=null)for(var node:definition.canvas().nodes())if(node.visualAsset()!=null)assets.add(node.visualAsset());
    }
    /** Validate every deterministic rejection before another store imports referenced definitions.
     * No directory, file, revision or in-memory entry is changed by this preflight. */
    public Entry validateReplace(Locator locator,long expectedRevision,BlockBlueprint definition)throws IOException{
        var previous=find(locator).orElse(null);long current=previous==null?0:previous.revision();
        if(expectedRevision!=current)throw new IllegalStateException("实例已被其他创作者修改，请重新读取");
        var next=new Entry(FORMAT,locator,Math.addExact(current,1),definition);
        if(previous==null&&entries.size()>=MAX_RECORDS)throw new IllegalStateException("实例覆盖记录容量已满；未删除旧数据，请先整理世界数据");
        com.reality.common.creator.assets.VisualAssetBudget.validateVisualAssetReferences(visualAssetsAfter(locator.instance(),definition));
        byte[] bytes=com.reality.common.creator.schema.CreatorJson.JSON.toJson(next).getBytes(StandardCharsets.UTF_8);int oldSize=sizes.getOrDefault(locator.instance(),0);
        if(bytes.length>MAX_RECORD_BYTES||totalBytes-oldSize+bytes.length>MAX_TOTAL_BYTES)throw new IllegalStateException("实例覆盖数据容量已满；旧数据保留，未应用此次更改");
        safe(root.resolve(locator.instance()+".json"));return next;
    }
    public Entry replace(Locator locator,long expectedRevision,BlockBlueprint definition)throws IOException{
        var next=validateReplace(locator,expectedRevision,definition);
        byte[] bytes=com.reality.common.creator.schema.CreatorJson.JSON.toJson(next).getBytes(StandardCharsets.UTF_8);int oldSize=sizes.getOrDefault(locator.instance(),0);
        var file=root.resolve(locator.instance()+".json");Files.createDirectories(root);safe(file);
        var previous=entries.get(locator.instance());
        if(previous!=null&&previous.format()<FORMAT&&Files.exists(file,LinkOption.NOFOLLOW_LINKS)){
            var backup=Files.createTempFile(root,"override-v"+previous.format()+"-",".backup");safe(backup);
            Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING,LinkOption.NOFOLLOW_LINKS);
        }
        var temporary=Files.createTempFile(root,"override-",".tmp");
        try{Files.write(temporary,bytes);Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
        finally{Files.deleteIfExists(temporary);}
        entries.put(locator.instance(),next);sizes.put(locator.instance(),bytes.length);totalBytes+=bytes.length-oldSize;writes++;return next;
    }
    private void safeRoot()throws IOException{
        com.reality.common.path.SafePathAncestors.validateRealAncestors(root);
        if(Files.exists(root,LinkOption.NOFOLLOW_LINKS)&&(Files.isSymbolicLink(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)))throw new IOException("不安全的实例覆盖目录");
        new DefaultRealityPathService().validatePathSafety(root,root.getParent(),null);
    }
    private void safe(Path file)throws IOException{
        safeRoot();new DefaultRealityPathService().validatePathSafety(file,root,null);
        if(Files.exists(file,LinkOption.NOFOLLOW_LINKS)&&(Files.isSymbolicLink(file)||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)))throw new IOException("不安全的实例覆盖文件");
    }
}
