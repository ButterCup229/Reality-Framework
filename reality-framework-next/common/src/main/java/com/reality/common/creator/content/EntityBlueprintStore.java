package com.reality.common.creator.content;

import com.reality.common.creator.schema.EditorContentSchema;
import com.reality.common.creator.schema.GameplayPresentationSchema;
import com.reality.common.creator.schema.MediaQuotaIdentitySchema;
import com.reality.common.creator.schema.ModelAssetSchema;
import com.reality.common.creator.schema.PlayerRecipientsSchema;
import com.reality.common.creator.schema.TimeConditionSchema;
import com.reality.common.creator.schema.VoiceControlSchema;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.creator.content.EntityBlueprint;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** World-only entity library. A bad source is preserved and never replaced with an empty catalog. */
public final class EntityBlueprintStore {
    public static final int FORMAT=28;
    public record Catalog(int format,List<EntityBlueprint> entities){
        public Catalog{
            if(format<28&&(entities.stream().anyMatch(com.reality.common.creator.schema.AnimationLayoutSchema::entity)))throw new IllegalArgumentException("动画或物品影响范围需要新版存储格式");
            if(format<27&&entities.stream().anyMatch(com.reality.common.creator.schema.AudioEffectsSchema::entity))throw new IllegalArgumentException("语音音效需要版本 27");
            if(format<26&&entities.stream().anyMatch(com.reality.common.creator.schema.TimedAttributeSchema::entity))throw new IllegalArgumentException("限时属性需要新版目录格式");
            if(format<25&&entities.stream().anyMatch(PlayerRecipientsSchema::entity))throw new IllegalArgumentException("效果玩家名单需要生物库版本 25");
            if(format<1||format>FORMAT)throw new IllegalArgumentException("生物库版本不支持");entities=List.copyOf(entities);
            if(format<24&&entities.stream().anyMatch(e->e.hasSharedAbilities()||GameplayPresentationSchema.has(e)))throw new IllegalArgumentException("共享生物属性、AI 或新版视听／状态显示需要生物库版本 24");
            if(format<23&&entities.stream().anyMatch(VoiceControlSchema::has))throw new IllegalArgumentException("语音规则需要内容库版本 23");
            if(format<22&&entities.stream().anyMatch(MediaQuotaIdentitySchema::has))throw new IllegalArgumentException("视听、触发次数与检查卡玩家 ID 需要生物库版本 22");
            if(format<11&&entities.stream().anyMatch(TimeConditionSchema::periodicDelay))throw new IllegalArgumentException("生物单周期延迟需要目录版本 11");
            if(format<17&&entities.stream().anyMatch(TimeConditionSchema::functionTime))throw new IllegalArgumentException("功能出口时间要求需要版本 17");
            if(format<18&&entities.stream().anyMatch(com.reality.core.creator.script.CanvasPhysicalScripts::scripted))throw new IllegalArgumentException("生物代码需要目录版本 18，旧库保留");
            if(format<12&&entities.stream().anyMatch(TimeConditionSchema::budgetDisplay))throw new IllegalArgumentException("储量显示授权需要生物库版本 12");
            if(format<14&&entities.stream().anyMatch(TimeConditionSchema::actionInterval))throw new IllegalArgumentException("动作间隔门控需要生物库版本 14");
            if(format<16&&entities.stream().anyMatch(TimeConditionSchema::objectPeriodicAccumulation))throw new IllegalArgumentException("物理对象周期累计组合需要生物库版本 16");
            if(format<15&&entities.stream().anyMatch(TimeConditionSchema::objectPeriodicAny))throw new IllegalArgumentException("物理对象周期任一事件需要生物库版本 15");
            if(format<13&&entities.stream().anyMatch(TimeConditionSchema::objectBudgetDelay))throw new IllegalArgumentException("生物储量延迟需要生物库版本 13");
            if(format<10&&entities.stream().anyMatch(TimeConditionSchema::budget))throw new IllegalArgumentException("计时储量需要新版本内容库");if(entities.size()>1024)throw new IllegalArgumentException("生物库超过安全容量");
            if(format<7&&entities.stream().anyMatch(TimeConditionSchema::expanded))throw new IllegalArgumentException("生物事件时间窗加延迟需要目录版本 7");
            if(format<8&&entities.stream().anyMatch(TimeConditionSchema::singlePeriodic))throw new IllegalArgumentException("生物单周期时间窗需要目录版本 8");
            if(format<9&&entities.stream().anyMatch(TimeConditionSchema::reactive))throw new IllegalArgumentException("生物变化／持续时间窗需要目录版本 9");
            if(format<4&&entities.stream().flatMap(e->e.events().stream()).anyMatch(e->e.program().timeWindow()!=null))throw new IllegalArgumentException("时间窗要求生物库版本 4，禁止按旧版本保存");
            if(format<5&&entities.stream().anyMatch(e->e.sharedBody().custom()))throw new IllegalArgumentException("共享身体要求生物库版本 5，禁止按旧版本保存");
            if(format<19&&entities.stream().anyMatch(ModelAssetSchema::has))throw new IllegalArgumentException("自定义模型需要生物库版本 19");
            if(format<20&&entities.stream().anyMatch(e->e.hasAttitude()||e.hasPerPlayerCollision()))throw new IllegalArgumentException("生物态度或按玩家穿过需要生物库版本 20");
            if(format<21&&entities.stream().anyMatch(EditorContentSchema::has))throw new IllegalArgumentException("生物名称与描述需要生物库版本 21");
            var textures=entities.stream().flatMap(e->e.visualAssets().stream()).toList();
            if(format<6&&!textures.isEmpty())throw new IllegalArgumentException("生物贴图要求生物库版本 6，禁止按旧版本保存");
            com.reality.common.creator.assets.VisualAssetBudget.validateVisualAssetReferences(textures);
            var ids=new HashSet<UUID>();for(var entity:entities)if(!ids.add(entity.id()))throw new IllegalArgumentException("重复生物内容身份");
        }
    }
    private final Path root,file;
    private Catalog catalog=new Catalog(FORMAT,List.of());
    private Map<UUID,EntityBlueprint> index=Map.of();
    public EntityBlueprintStore(Path data)throws IOException{
        root=data.toAbsolutePath().normalize();file=root.resolve("creator-entities.json");safe();
        if(Files.exists(file)){if(Files.size(file)>4_000_000)throw new IOException("生物库过大，原文件保留");try{catalog=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(file),Catalog.class));}catch(RuntimeException error){throw new IOException("生物库损坏，原文件保留",error);}}
        reindex();
    }
    private void reindex(){var entries=new LinkedHashMap<UUID,EntityBlueprint>();catalog.entities().forEach(e->entries.put(e.id(),e));index=Map.copyOf(entries);}
    public Optional<EntityBlueprint> find(UUID id){return Optional.ofNullable(index.get(id));}
    public Catalog catalog(){return catalog;}
    public void save(EntityBlueprint entity,EntityBlueprint expected)throws IOException{
        if(!Objects.equals(index.get(entity.id()),expected))throw new IllegalStateException("生物内容已被其他创作者修改");
        var list=new ArrayList<>(catalog.entities());list.removeIf(e->e.id().equals(entity.id()));list.add(entity);var next=new Catalog(FORMAT,list);
        if(next.equals(catalog))return;String json=com.reality.common.creator.schema.CreatorJson.JSON.toJson(next);if(json.getBytes(StandardCharsets.UTF_8).length>4_000_000)throw new IOException("生物库超过安全容量");
        safe();Files.createDirectories(root);
        if(catalog.format()<FORMAT&&Files.exists(file)){var backup=Files.createTempFile(root,"creator-entities-v"+catalog.format()+"-",".backup");Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING);}
        var tmp=Files.createTempFile(root,"creator-entities-",".tmp");
        try{Files.writeString(tmp,json,StandardCharsets.UTF_8);try{Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException unsupported){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}catalog=next;reindex();}finally{Files.deleteIfExists(tmp);}
    }
    private void safe()throws IOException{new DefaultRealityPathService().validatePathSafety(file,root,null);if(Files.exists(file,LinkOption.NOFOLLOW_LINKS)&&!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("生物库不是普通文件");}
}
