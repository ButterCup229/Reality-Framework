package com.reality.common.creator.content;

import com.reality.common.creator.schema.EditorContentSchema;
import com.reality.common.creator.schema.GameplayPresentationSchema;
import com.reality.common.creator.schema.MediaQuotaIdentitySchema;
import com.reality.common.creator.schema.ModelAssetSchema;
import com.reality.common.creator.schema.PeekProfileSchema;
import com.reality.common.creator.schema.PlayerRecipientsSchema;
import com.reality.common.creator.schema.TimeConditionSchema;
import com.reality.common.creator.schema.VoiceControlSchema;

import static com.reality.common.creator.schema.CreatorJson.JSON;
import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.creator.content.ItemBlueprint;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/** New typed ITEM definitions; legacy item JSON is neither rewritten nor guessed into this schema. */
public final class ItemBlueprintStore {
    public static final int FORMAT=54;

    public record Catalog(int format, List<ItemBlueprint> items) {
        public Catalog {
            if(format<52&&items.stream().anyMatch(com.reality.common.creator.schema.ItemPlayerEffectsSchema::item))throw new IllegalArgumentException("物品玩家行为需要物品库版本 52");
            if(format<54&&(items.stream().anyMatch(com.reality.common.creator.schema.AnimationLayoutSchema::item)))throw new IllegalArgumentException("动画或物品影响范围需要新版存储格式");
            if(format<53&&items.stream().anyMatch(com.reality.common.creator.schema.AudioEffectsSchema::item))throw new IllegalArgumentException("语音音效需要版本 53");
            if(format<51&&items.stream().anyMatch(com.reality.common.creator.schema.TimedAttributeSchema::item))throw new IllegalArgumentException("限时属性需要新版目录格式");
            if (format < 1 || format > FORMAT) throw new IllegalArgumentException("物品库版本不支持，保留原文件");
            items = List.copyOf(items);
            if(format<54&&items.stream().anyMatch(i->!i.areas().isEmpty()))throw new IllegalArgumentException("物品影响范围需要物品库版本 54");
            if(format<50&&items.stream().anyMatch(i->i.capabilities().maxStackSize()!=null || visualFlows(i).stream().flatMap(c->c.nodes().stream()).anyMatch(n->n.capabilities().maxStackSize()!=null)))throw new IllegalArgumentException("自定义堆叠数量需要物品库版本 50");
            if(format<49&&items.stream().anyMatch(PlayerRecipientsSchema::item))throw new IllegalArgumentException("效果玩家名单需要物品库版本 49");
            if(format<48&&items.stream().flatMap(i->i.events().stream()).anyMatch(com.reality.core.creator.trigger.CanvasInputKeys::usesPlayerInput))throw new IllegalArgumentException("玩家按键与动作触发需要物品库版本 48");
            if(format<47&&items.stream().anyMatch(GameplayPresentationSchema::has))throw new IllegalArgumentException("游戏视听与状态展示需要物品库版本 47");
            items.forEach(ItemBlueprint::validatePhysicalItem);
            if(format<46&&items.stream().anyMatch(i->i.canvas()!=null&&i.canvas().stages()!=null||i.ground()!=null&&i.ground().stages()!=null))throw new IllegalArgumentException("物品事件阶段需要物品库版本 46");
            if(format<45&&items.stream().anyMatch(VoiceControlSchema::has))throw new IllegalArgumentException("语音规则需要内容库版本 45");
            if(format<44&&items.stream().anyMatch(MediaQuotaIdentitySchema::has))throw new IllegalArgumentException("视听、触发次数与检查卡玩家 ID 需要物品库版本 44");
            if(format<43&&items.stream().anyMatch(EditorContentSchema::has))throw new IllegalArgumentException("名称、书籍、分位置素材与新增点击操作需要物品库版本 43");
            if(format<42&&items.stream().anyMatch(i->ModelAssetSchema.has(i)||PeekProfileSchema.has(i)))throw new IllegalArgumentException("自定义模型／窥视自身覆盖需要物品库版本 42");
            if(format<40&&items.stream().anyMatch(i->i.events().stream().anyMatch(com.reality.core.creator.script.CanvasPhysicalScripts::scripted)))throw new IllegalArgumentException("物理代码需要物品库版本 40，旧库保留");
            if(format<41&&items.stream().anyMatch(com.reality.core.creator.script.CanvasPhysicalScripts::placed))throw new IllegalArgumentException("放置方块代码需要物品库版本 41，旧库保留");
            if(format<39&&items.stream().anyMatch(TimeConditionSchema::functionTime))throw new IllegalArgumentException("功能出口时间要求需要版本 39");
            if(format<38&&items.stream().anyMatch(TimeConditionSchema::objectPeriodicAccumulation))throw new IllegalArgumentException("物理对象周期累计组合需要物品库版本 38");
            if(format<37&&items.stream().anyMatch(TimeConditionSchema::objectPeriodicAny))throw new IllegalArgumentException("物理对象周期任一事件需要物品库版本 37");
            if(format<36&&items.stream().anyMatch(TimeConditionSchema::actionInterval))throw new IllegalArgumentException("动作间隔门控需要物品库版本 36");
            if(format<35&&items.stream().anyMatch(TimeConditionSchema::objectBudgetDelay))throw new IllegalArgumentException("方块储量延迟需要物品库版本 35");
            if(format<33&&items.stream().anyMatch(TimeConditionSchema::budgetDisplay))throw new IllegalArgumentException("储量显示授权需要物品库版本 33");
            if(format<34&&items.stream().anyMatch(TimeConditionSchema::itemBudgetDelay))throw new IllegalArgumentException("物品储量完成后延迟需要物品库版本 34");
            if(format<32&&items.stream().anyMatch(TimeConditionSchema::itemBudgetVisual))throw new IllegalArgumentException("物品计时储量外观需要物品库版本 32");
            if(format<31&&items.stream().anyMatch(i->!i.budgets().isEmpty()))throw new IllegalArgumentException("手持物品计时储量需要物品库版本 31");
            if(format<30&&items.stream().anyMatch(TimeConditionSchema::groundDelay))throw new IllegalArgumentException("地面新建延迟需要物品库版本 30");
            if(format<29&&items.stream().anyMatch(TimeConditionSchema::periodicDelay))throw new IllegalArgumentException("物理对象单周期延迟需要物品库版本 29");
            if(format<28&&items.stream().anyMatch(TimeConditionSchema::itemSustained))throw new IllegalArgumentException("物品持续状态需要物品库版本 28");
            if(format<27&&items.stream().anyMatch(TimeConditionSchema::budget))throw new IllegalArgumentException("计时储量需要新版本内容库");
            if(format<24&&items.stream().anyMatch(TimeConditionSchema::expanded))throw new IllegalArgumentException("组合时间窗或时间窗加延迟需要物品库版本 24");
            if(format<25&&items.stream().anyMatch(TimeConditionSchema::singlePeriodic))throw new IllegalArgumentException("物理对象单周期时间窗需要物品库版本 25");
            if(format<26&&items.stream().anyMatch(TimeConditionSchema::reactive))throw new IllegalArgumentException("变化／持续时间窗需要物品库版本 26");
            if(format<23&&items.stream().flatMap(i->i.events().stream()).anyMatch(com.reality.core.creator.trigger.CanvasEventProgram::periodicCombination))
                throw new IllegalArgumentException("物品周期组合要求物品库版本 23，禁止按旧版本保存");
            if(format<22&&items.stream().flatMap(i->visualFlows(i).stream()).flatMap(c->c.nodes().stream())
                    .anyMatch(n->n.visualAsset()!=null&&com.reality.core.creator.appearance.VisualAssetReference.BLOCK_TEXTURE.equals(n.visualAsset().category())))
                throw new IllegalArgumentException("方块贴图要求物品库版本 22，禁止按旧版本保存");
            if(format<21&&items.stream().anyMatch(ItemBlueprintStore::hasPeek))throw new IllegalArgumentException("窥视能力要求物品库版本 21，禁止按旧版本保存");
            if(format<20&&items.stream().anyMatch(i->i.events().stream().anyMatch(e->e.timeWindow()!=null)
                    ||i.placements().values().stream().flatMap(b->b.events().stream()).anyMatch(e->e.program().timeWindow()!=null)))
                throw new IllegalArgumentException("时间窗要求物品库版本 20，禁止按旧版本保存");
            if (items.size() > 128) throw new IllegalArgumentException("物品库超过当前同步容量");
            var ids = new HashSet<UUID>();
            for (var item : items) if (!ids.add(item.id())) throw new IllegalArgumentException("重复物品身份");
            var shared=new HashSet<String>();for(var item:items)for(var ref:item.visualReferences())
                if(ref.kind()==com.reality.core.creator.graph.StudioDataInput.Kind.VARIABLE&&ref.source()==com.reality.core.variable.VariableDomain.WORLD)shared.add(ref.key());
            if(shared.size()>1024)throw new IllegalArgumentException("显示引用的世界数值超过同步容量");
            validateVisualAssetBudget(items);
        }
    }
    private static boolean hasPeek(ItemBlueprint item){
        if(item.capabilities().peek()!=null)return true;
        return visualFlows(item).stream().flatMap(c->c.nodes().stream()).anyMatch(n->n.capabilities().peek()!=null);
    }
    private static List<com.reality.core.creator.trigger.CanvasItemProgram> visualFlows(ItemBlueprint item){
        var flows=new ArrayList<com.reality.core.creator.trigger.CanvasItemProgram>();
        if(item.canvas()!=null)flows.add(item.canvas());if(item.ground()!=null)flows.add(item.ground());item.placements().values().forEach(b->flows.add(b.canvas()));
        return flows;
    }
    /** Content budget by hash; atlas sprites and standalone entity textures may have separate GPU representations. */
    private static void validateVisualAssetBudget(List<ItemBlueprint> items) {
        com.reality.common.creator.assets.VisualAssetBudget.validateVisualAssetReferences(items.stream().flatMap(i->java.util.stream.Stream.concat(i.eventVisualAssets().stream(),visualFlows(i).stream().flatMap(c->c.nodes().stream()).flatMap(n->n.assets().stream()))).toList());
    }
    private final Path root, file;
    private Map<UUID,ItemBlueprint> index=Map.of();
    private Catalog catalog = new Catalog(FORMAT, List.of());
    public ItemBlueprintStore(Path data) throws IOException {
        root = data.toAbsolutePath().normalize(); file = root.resolve("creator-items.json");
        safe(file);
        if (Files.exists(file)) {
            if (Files.size(file) > 256_000) throw new IOException("物品库过大，保留原文件");
            try { catalog = Objects.requireNonNull(JSON.fromJson(Files.readString(file), Catalog.class)); }
            catch (RuntimeException e) { throw new IOException("物品库损坏，禁止覆盖", e); }
        }
        reindex();
    }
    private void reindex(){var next=new HashMap<UUID,ItemBlueprint>();catalog.items().forEach(item->next.put(item.id(),item));index=Map.copyOf(next);}
    public Catalog catalog() { return catalog; }
    public Optional<ItemBlueprint> find(UUID id) { return Optional.ofNullable(index.get(id)); }
    public void save(ItemBlueprint item, ItemBlueprint expected, Consumer<ItemBlueprint> validation) throws IOException {
        if (!Objects.equals(find(item.id()).orElse(null), expected))
            throw new IllegalStateException("此物品已被其他创作者修改，请重新读取后编辑");
        validation.accept(item);
        var items = new ArrayList<>(catalog.items());
        items.removeIf(i -> i.id().equals(item.id())); items.add(item);
        Catalog next = new Catalog(FORMAT, items);
        String data = JSON.toJson(next);
        if (data.getBytes(StandardCharsets.UTF_8).length > 256_000) throw new IOException("物品库超过当前同步容量");
        safe(file); Files.createDirectories(root);
        if(catalog.format()<FORMAT&&Files.exists(file)){
            // Preserve the exact source before attempting the first upgraded save, including failed saves.
            Path backup=Files.createTempFile(root,"creator-items-v"+catalog.format()+"-",".backup");
            Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING);
        }
        Path tmp = Files.createTempFile(root, "creator-items-", ".tmp");
        try {
            Files.writeString(tmp, data, StandardCharsets.UTF_8);
            try { Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING); }
            catalog = next;reindex();
        } finally { Files.deleteIfExists(tmp); }
    }
    private void safe(Path path) throws IOException {
        new DefaultRealityPathService().validatePathSafety(path, root, null);
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("物品库路径不是普通文件，禁止覆盖");
            if (!path.toRealPath().startsWith(root.toRealPath())) throw new IOException("物品库路径超出数据目录");
        }
    }
}
