package com.reality.common.creator.rule;

import com.reality.common.storage.SafeFileWriter;
import com.reality.common.creator.schema.EditorContentSchema;
import com.reality.common.creator.schema.GameplayPresentationSchema;
import com.reality.common.creator.schema.PlayerRecipientsSchema;
import com.reality.common.creator.schema.PlayerSkinAssetSchema;
import com.reality.common.creator.schema.TimeConditionSchema;
import com.reality.common.creator.schema.VoiceControlSchema;
import com.google.gson.*;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.CanvasPlayerInventory;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.util.*;
public final class ExternalRuleStore {
    public static final int FORMAT=44;
    public record Catalog(int format,long revision,List<ExternalRule> rules,List<CanvasPlayerView> views,List<CanvasPlayerBehavior> behaviors,List<CanvasPlayerInventory> inventories){
        public Catalog(int format,long revision,List<ExternalRule> rules,List<CanvasPlayerView> views,List<CanvasPlayerBehavior> behaviors){this(format,revision,rules,views,behaviors,List.of());}
        public Catalog(int format,long revision,List<ExternalRule> rules){this(format,revision,rules,List.of(),List.of());}
        public Catalog(int format,long revision,List<ExternalRule> rules,List<CanvasPlayerView> views){this(format,revision,rules,views,List.of());}
        public Catalog{
            if(format<43&&(rules.stream().anyMatch(com.reality.common.creator.schema.AnimationLayoutSchema::rule)))throw new IllegalArgumentException("动画或物品影响范围需要新版存储格式");
            if(format<42&&rules.stream().anyMatch(com.reality.common.creator.schema.AudioEffectsSchema::rule))throw new IllegalArgumentException("语音音效需要版本 42");
            if(format<41&&rules.stream().anyMatch(com.reality.common.creator.schema.TimedAttributeSchema::rule))throw new IllegalArgumentException("限时属性需要新版目录格式");views=views==null?List.of():List.copyOf(views);behaviors=behaviors==null?List.of():List.copyOf(behaviors);if(format<1||format>FORMAT||revision<0||rules.size()+views.size()+behaviors.size()>256||format<7&&!views.isEmpty()||format<8&&(views.stream().flatMap(v->v.nodes().stream()).anyMatch(n->n.display()!=null&&n.display().skin()!=null)||rules.stream().anyMatch(r->r.mounts()!=null&&r.mounts().timeWindow()!=null)))throw new IllegalArgumentException("外部规则目录无效");rules=List.copyOf(rules);
            inventories=inventories==null?List.of():List.copyOf(inventories);
            if (format < 44 && (behaviors.stream().flatMap(b -> b.nodes().stream()).anyMatch(n -> n.action() == CanvasPlayerBehavior.Action.DEATH)
                    || rules.stream().anyMatch(r -> r.listenedEvents().contains("death_intercepted")
                    || r.eventPrograms().stream().flatMap(p -> p.nodes().stream()).map(n -> n.effect())
                    .anyMatch(e -> e != null && e.behaviorAction() != null && e.behaviorAction().action() == CanvasPlayerBehavior.Action.DEATH))))
                throw new IllegalArgumentException("死亡拦截需要规则目录版本 44");
            if(format<40&&rules.stream().flatMap(r->r.eventPrograms().stream()).anyMatch(PlayerRecipientsSchema::program))throw new IllegalArgumentException("效果玩家名单需要规则库版本 40");
            if(format<39&&rules.stream().flatMap(r->r.eventPrograms().stream()).anyMatch(com.reality.core.creator.trigger.CanvasInputKeys::usesPlayerInput))throw new IllegalArgumentException("玩家按键与动作触发需要规则库版本 39");
            if(format<38&&(rules.stream().anyMatch(GameplayPresentationSchema::has)||behaviors.stream().anyMatch(GameplayPresentationSchema::has)))throw new IllegalArgumentException("扩展玩家属性、游戏视听与状态展示需要规则库版本 38");
            if(format<37&&rules.stream().anyMatch(r->r.playerObjects()!=null))throw new IllegalArgumentException("玩家形态和原生属性需要规则库版本 37");
            for(var r:rules)for(var p:r.eventPrograms())for(var n:p.nodes())if(n.effect()!=null&&n.effect().operation().equals("object_stage")){
                var stage=com.reality.core.creator.content.CanvasObjectStage.parse(n.effect().variable());var objects=r.playerObjects();
                if(objects==null||!stage.flow().equals(objects.flow())||objects.nodes().stream().noneMatch(o->o.object()&&o.id().equals(stage.node())))throw new IllegalArgumentException("玩家阶段输出必须属于同一画板的玩家对象");
            }
            if(format<36&&rules.stream().flatMap(r->r.eventPrograms().stream()).anyMatch(VoiceControlSchema::program))throw new IllegalArgumentException("语音控制需要规则库版本 36");
            if(format<35&&rules.stream().flatMap(r->r.eventPrograms().stream()).anyMatch(p->p.references().stream().anyMatch(com.reality.core.creator.trigger.CanvasTriggerQuota::input)||p.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().quotaAction())))throw new IllegalArgumentException("触发次数限制与恢复需要规则库版本 35");
            if(format<35&&(rules.stream().flatMap(r->r.eventPrograms().stream()).anyMatch(p->p.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().mediaAction()!=null)||p.references().stream().anyMatch(com.reality.core.creator.player.PlayerIdentity::input))
                    ||views.stream().anyMatch(v->v.references().stream().anyMatch(com.reality.core.creator.player.PlayerIdentity::input))
                    ||behaviors.stream().anyMatch(v->v.references().stream().anyMatch(com.reality.core.creator.player.PlayerIdentity::input))
                    ||inventories.stream().anyMatch(v->v.references().stream().anyMatch(com.reality.core.creator.player.PlayerIdentity::input))))
                throw new IllegalArgumentException("媒体播放与检查卡玩家 ID 锁定需要规则库版本 35");
            if(format<29&&!inventories.isEmpty()||rules.size()+views.size()+behaviors.size()+inventories.size()>256)throw new IllegalArgumentException("背包规则需要目录版本 29，规则总数最多 256");
            if(format<34&&(rules.stream().anyMatch(r->!r.playerId().isEmpty())||views.stream().anyMatch(r->!r.playerId().isEmpty())||behaviors.stream().anyMatch(r->!r.playerId().isEmpty())||inventories.stream().anyMatch(r->!r.playerId().isEmpty())
                    ||views.stream().flatMap(v->v.nodes().stream()).anyMatch(n->fixedSkin(n.display()))
                    ||rules.stream().flatMap(r->r.eventPrograms().stream()).flatMap(p->p.nodes().stream()).anyMatch(n->n.effect()!=null&&n.effect().displayAction()!=null&&fixedSkin(n.effect().displayAction().display()))))
                throw new IllegalArgumentException("玩家 ID 锁定与指定玩家皮肤需要规则库版本 34");
            var inventoryIds=new HashSet<UUID>();for(var inv:inventories)if(!inventoryIds.add(inv.id())||rules.stream().anyMatch(r->r.id().equals(inv.id()))||views.stream().anyMatch(v->v.id().equals(inv.id()))||behaviors.stream().anyMatch(b->b.id().equals(inv.id())))throw new IllegalArgumentException("重复背包规则身份");
            if(inventories.stream().flatMap(r->r.nodes().stream()).filter(n->n.selection()!=null).map(n->n.selection().profile()).distinct().count()>CanvasPlayerInventory.MAX_PROFILES)throw new IllegalArgumentException("已发布背包方案最多 64 套");
            if(format<24&&!behaviors.isEmpty())throw new IllegalArgumentException("玩家行为需要规则库版本 24，不能按旧格式静默执行");
            var skinAssets=PlayerSkinAssetSchema.references(views,rules);if(format<28&&!skinAssets.isEmpty())throw new IllegalArgumentException("自定义玩家皮肤需要规则库版本 28");com.reality.common.creator.assets.VisualAssetBudget.validateVisualAssetReferences(skinAssets);
            if(format<33&&rules.stream().flatMap(r->r.eventPrograms().stream()).flatMap(p->p.nodes().stream()).anyMatch(n->n.effect()!=null&&n.effect().behaviorAction()!=null))throw new IllegalArgumentException("定时玩家行为需要规则库版本 33");
            for(var r:rules)for(var p:r.eventPrograms())for(var n:p.nodes())if(n.effect()!=null&&n.effect().behaviorAction()!=null&&!n.effect().behaviorAction().rule().equals(r.id()))throw new IllegalArgumentException("行为输出不能修改另一条规则");
            if(format<27&&rules.stream().flatMap(r->r.eventPrograms().stream()).flatMap(p->p.nodes().stream()).anyMatch(n->n.effect()!=null&&n.effect().displayAction()!=null))throw new IllegalArgumentException("事件显示需要规则库版本 27");
            for(var r:rules)for(var p:r.eventPrograms())for(var n:p.nodes())if(n.effect()!=null&&n.effect().displayAction()!=null&&!n.effect().displayAction().rule().equals(r.id()))throw new IllegalArgumentException("显示输出不能修改另一条规则");
            if(format<25&&behaviors.stream().flatMap(b->b.nodes().stream()).anyMatch(n->n.action()==CanvasPlayerBehavior.Action.ENTITY_COLLISION))throw new IllegalArgumentException("玩家实体碰撞控制需要规则库版本 25");
            if(format<30&&behaviors.stream().flatMap(b->b.nodes().stream()).anyMatch(n->n.action()!=null&&n.action().ordinal()>=CanvasPlayerBehavior.Action.MOVE.ordinal()))throw new IllegalArgumentException("移动、跳跃、使用物品与放置控制需要规则库版本 30");
            if(format<31&&behaviors.stream().flatMap(b->b.nodes().stream()).anyMatch(n->n.action()!=null&&n.action().ordinal()>=CanvasPlayerBehavior.Action.EAT_ITEM.ordinal()))throw new IllegalArgumentException("食用、饮用、丢弃、互动、实体攻击与姿态控制需要规则库版本 31");
            if(format<32&&rules.stream().anyMatch(EditorContentSchema::clicks))throw new IllegalArgumentException("新增点击事件需要规则库版本 32");
            if(format<26&&behaviors.stream().flatMap(b->b.nodes().stream()).anyMatch(n->n.action()==CanvasPlayerBehavior.Action.BLOCK_CONTACT||n.targets().configured()))throw new IllegalArgumentException("目标白名单／黑名单及方块操作接触需要规则库版本 26");
            if(behaviors.stream().flatMap(b->b.nodes().stream()).flatMap(n->n.targets().ids().stream()).distinct().count()>4096)throw new IllegalArgumentException("目标名单总 ID 超过同步安全容量 4096");
            if(format<23&&rules.stream().anyMatch(r->r.flow()!=null&&r.eventPrograms().stream().flatMap(p->p.nodes().stream()).anyMatch(n->n.script()!=null)))throw new IllegalArgumentException("多入口代码、组合及等待需要规则库版本 23");
            if(format<22&&rules.stream().anyMatch(r->r.flow()!=null&&(!r.flow().functionClocks().isEmpty()||r.flow().programs().stream().anyMatch(p->p.event()==com.reality.core.event.EventType.CONDITION_SUSTAINED))))throw new IllegalArgumentException("全局功能时钟和并行持续分支需要规则库版本 22");
            if(format<22&&rules.stream().anyMatch(r->r.budget()!=null&&r.listenedEvents().stream().anyMatch(e->!ExternalRule.JAVASCRIPT_EVENTS.contains(e))))throw new IllegalArgumentException("新增原生动作的全局计时储量需要规则库版本 22");
            if(format<21&&rules.stream().anyMatch(r->r.listenedEvents().stream().anyMatch(e->Set.of("world_load","weather_change","die","equipment_tick","block_hit","potion_drink","potion_hit","potion_pulse").contains(e))||r.eventPrograms().stream().flatMap(p->p.nodes().stream()).anyMatch(n->n.effect()!=null&&n.effect().worldAction()!=null)))throw new IllegalArgumentException("世界设置及新增生命周期事件需要规则库版本 21");
            if(format<20&&rules.stream().anyMatch(r->r.flow()!=null))throw new IllegalArgumentException("多入口／连续规则需要规则库版本 20，不能按旧格式静默执行");
            if(format<20&&rules.stream().anyMatch(r->r.changeWatch()!=null&&r.mounts()!=null&&r.mounts().delayed()))throw new IllegalArgumentException("保留数值连锁的规则等待需要规则库版本 20");
            if(format<11&&rules.stream().anyMatch(TimeConditionSchema::expanded))throw new IllegalArgumentException("独立时间窗或周期组合时间窗需要规则库版本 11");
            if(format<12&&rules.stream().anyMatch(ExternalRule::singlePeriodicWindow))throw new IllegalArgumentException("全局单周期每日时段需要规则库版本 12");
            if(format<13&&rules.stream().anyMatch(ExternalRule::singlePeriodicWindowDelayed))throw new IllegalArgumentException("全局单周期每日时段与延迟需要规则库版本 13");
            if(format<13&&rules.stream().anyMatch(ExternalRule::reactiveWindow))throw new IllegalArgumentException("全局变化／持续时间窗需要规则库版本 13");
            if(format<14&&views.stream().flatMap(v->v.nodes().stream()).anyMatch(n->n.timeWindow()!=null))throw new IllegalArgumentException("玩家实时显示每日时段需要规则库版本 14");
            if(format<15&&rules.stream().anyMatch(r->r.budget()!=null))throw new IllegalArgumentException("全局计时储量需要规则库版本 15");
            if(format<16&&rules.stream().anyMatch(ExternalRule::scheduledJavaScript))throw new IllegalArgumentException("全局周期代码需要规则库版本 16");
            if(format<17&&rules.stream().anyMatch(r->r.budget()!=null&&r.budget().display()!=null))throw new IllegalArgumentException("储量显示授权需要规则库版本 17");
            if(format<19&&rules.stream().anyMatch(r->r.combination()!=null&&r.combination().events().stream().anyMatch(com.reality.core.creator.trigger.CanvasEventProgram::spatialEvent)))throw new IllegalArgumentException("范围事件组合需要规则库版本 19");
            if(format<18&&rules.stream().anyMatch(r->r.budget()!=null&&r.mounts()!=null&&r.mounts().delayed()))throw new IllegalArgumentException("储量完成后延迟需要规则库版本 18");
            if(format<9&&rules.stream().flatMap(r->r.program().events().stream()).flatMap(p->p.nodes().stream()).anyMatch(n->n.script()!=null))throw new IllegalArgumentException("JavaScript 代码规则需要目录版本 9，禁止按旧版本保存");if(format<10&&rules.stream().anyMatch(r->r.combination()!=null&&r.combination().events().contains(com.reality.core.event.EventType.INTERVAL)))throw new IllegalArgumentException("全局周期事件组合需要目录版本 10，禁止按旧版本保存");var ids=new HashSet<UUID>();for(var r:rules)if(!ids.add(r.id()))throw new IllegalArgumentException("重复规则身份");var viewIds=new HashSet<UUID>();for(var v:views){if(!viewIds.add(v.id()))throw new IllegalArgumentException("重复显示规则身份");if(!ids.add(v.id())){var r=rules.stream().filter(x->x.id().equals(v.id())).findFirst().orElseThrow();if(format<27||r.enabled()!=v.enabled()||!r.name().equals(v.name())||!r.playerId().equals(v.playerId()))throw new IllegalArgumentException("同一画板的显示与实际流程须同名并使用同一开关");}}var behaviorIds=new HashSet<UUID>();for(var b:behaviors){if(!behaviorIds.add(b.id()))throw new IllegalArgumentException("重复行为规则身份");if(!ids.add(b.id())&&(format<32||rules.stream().anyMatch(r->r.id().equals(b.id())&&(!r.name().equals(b.name())||r.enabled()!=b.enabled()||!r.playerId().equals(b.playerId())))||views.stream().anyMatch(v->v.id().equals(b.id())&&(!v.name().equals(b.name())||v.enabled()!=b.enabled()||!v.playerId().equals(b.playerId())))))throw new IllegalArgumentException("同一画板的行为与实际流程须同名并使用同一开关");}}}
    private static boolean fixedSkin(CanvasPlayerView.Display d){return d!=null&&d.skin()!=null&&!d.skin().playerId().isEmpty();}
    @FunctionalInterface interface FileReplacement { void move(Path temporary,Path target,CopyOption... options)throws IOException; }
    private static final Gson JSON=com.reality.common.creator.schema.CreatorJson.JSON;private final Path root,file;private final FileReplacement replacement;private Catalog catalog=new Catalog(FORMAT,0,List.of());
    public ExternalRuleStore(Path root)throws IOException{this(root,Files::move);}
    ExternalRuleStore(Path root,FileReplacement replacement)throws IOException{this.replacement=Objects.requireNonNull(replacement);this.root=root.toAbsolutePath().normalize();file=this.root.resolve("external-rules.json");safe(file);if(Files.exists(file)){if(Files.size(file)>2_000_000)throw new IOException("规则文件过大，保留原件");try{catalog=Objects.requireNonNull(JSON.fromJson(Files.readString(file),Catalog.class));}catch(RuntimeException e){throw new IOException("规则文件损坏，保留原件",e);}}}
    public Catalog catalog(){return catalog;}
    /** Toggle every typed part of the selected rules in one catalog write; unrelated generations stay intact. */
    public void setEnabled(Map<UUID,Boolean> changes)throws IOException{
        var known=new HashSet<UUID>();catalog.rules().forEach(r->known.add(r.id()));catalog.views().forEach(r->known.add(r.id()));catalog.behaviors().forEach(r->known.add(r.id()));catalog.inventories().forEach(r->known.add(r.id()));
        if(!known.containsAll(changes.keySet()))throw new IllegalArgumentException("规则不存在");
        changes.values().forEach(Objects::requireNonNull);
        boolean changed=ExternalRuleCatalog.rows(catalog).asList().stream().map(JsonElement::getAsJsonObject).anyMatch(r->{var id=UUID.fromString(r.get("id").getAsString().substring(9));return changes.containsKey(id)&&changes.get(id)!=r.get("enabled").getAsBoolean();});
        if(!changed)return;
        long revision=Math.addExact(catalog.revision(),1);
        write(new Catalog(FORMAT,revision,
                catalog.rules().stream().map(r->changes.containsKey(r.id())&&changes.get(r.id())!=r.enabled()?r.enabled(changes.get(r.id())).generation(revision):r).toList(),
                catalog.views().stream().map(r->changes.containsKey(r.id())?r.enabled(changes.get(r.id())):r).toList(),
                catalog.behaviors().stream().map(r->changes.containsKey(r.id())?r.enabled(changes.get(r.id())):r).toList(),
                catalog.inventories().stream().map(r->changes.containsKey(r.id())?r.enabled(changes.get(r.id())):r).toList()));
    }
    public void remove(UUID id)throws IOException{
        write(new Catalog(FORMAT,Math.addExact(catalog.revision(),1),catalog.rules().stream().filter(r->!r.id().equals(id)).toList(),catalog.views().stream().filter(r->!r.id().equals(id)).toList(),catalog.behaviors().stream().filter(r->!r.id().equals(id)).toList(),otherInventories(id)));
    }
    /** Replace all branches of one authoring identity with one atomic file write. */
    public void save(ExternalRule rule,CanvasPlayerView view,CanvasPlayerBehavior behavior)throws IOException{
        UUID id=rule!=null?rule.id():view!=null?view.id():Objects.requireNonNull(behavior).id();
        if(view!=null&&!id.equals(view.id())||behavior!=null&&!id.equals(behavior.id()))throw new IllegalArgumentException("同一画板的分支必须使用同一身份");
        long revision=Math.addExact(catalog.revision(),1);
        var rules=new ArrayList<>(catalog.rules().stream().filter(r->!r.id().equals(id)).toList());if(rule!=null)rules.add(rule.generation(revision));
        var views=new ArrayList<>(catalog.views().stream().filter(v->!v.id().equals(id)).toList());if(view!=null)views.add(view);
        var behaviors=new ArrayList<>(catalog.behaviors().stream().filter(b->!b.id().equals(id)).toList());if(behavior!=null)behaviors.add(behavior);
        write(new Catalog(FORMAT,revision,rules,views,behaviors,otherInventories(id)));
    }
    public void save(ExternalRule rule,CanvasPlayerView view)throws IOException{
        if(rule==null){save(Objects.requireNonNull(view));return;}if(view==null){save(rule);return;}
        if(!rule.id().equals(view.id()))throw new IllegalArgumentException("混合画板必须使用同一身份");
        long revision=Math.addExact(catalog.revision(),1);var rules=new ArrayList<>(catalog.rules());rules.removeIf(r->r.id().equals(rule.id()));rules.add(rule.generation(revision));
        var views=new ArrayList<>(catalog.views());views.removeIf(v->v.id().equals(rule.id()));views.add(view);
        write(new Catalog(FORMAT,revision,rules,views,catalog.behaviors().stream().filter(b->!b.id().equals(rule.id())).toList(),otherInventories(rule.id())));
    }
    public void save(ExternalRule rule)throws IOException{
        // Publishing and an actual enabled-state change start a new generation. This also
        // invalidates offline players lazily; never enumerate/rewrite every player file.
        long revision=Math.addExact(catalog.revision(),1);var next=new ArrayList<>(catalog.rules());next.removeIf(r->r.id().equals(rule.id()));next.add(rule.generation(revision));
        var result=new Catalog(FORMAT,revision,next,catalog.views().stream().filter(v->!v.id().equals(rule.id())).toList(),catalog.behaviors().stream().filter(b->!b.id().equals(rule.id())).toList(),otherInventories(rule.id()));write(result);
    }
    public void save(CanvasPlayerView view)throws IOException{
        var views=new ArrayList<>(catalog.views());views.removeIf(v->v.id().equals(view.id()));views.add(view);
        write(new Catalog(FORMAT,Math.addExact(catalog.revision(),1),catalog.rules().stream().filter(r->!r.id().equals(view.id())).toList(),views,catalog.behaviors().stream().filter(b->!b.id().equals(view.id())).toList(),otherInventories(view.id())));
    }
    public void save(CanvasPlayerBehavior behavior)throws IOException{
        var behaviors=new ArrayList<>(catalog.behaviors());behaviors.removeIf(b->b.id().equals(behavior.id()));behaviors.add(behavior);
        write(new Catalog(FORMAT,Math.addExact(catalog.revision(),1),catalog.rules().stream().filter(r->!r.id().equals(behavior.id())).toList(),catalog.views().stream().filter(v->!v.id().equals(behavior.id())).toList(),behaviors,otherInventories(behavior.id())));
    }
    private List<CanvasPlayerInventory> otherInventories(UUID id){return catalog.inventories().stream().filter(r->!r.id().equals(id)).toList();}
    public void save(CanvasPlayerInventory inventory)throws IOException{
        var next=new ArrayList<>(otherInventories(inventory.id()));next.add(inventory);
        write(new Catalog(FORMAT,Math.addExact(catalog.revision(),1),catalog.rules().stream().filter(r->!r.id().equals(inventory.id())).toList(),catalog.views().stream().filter(v->!v.id().equals(inventory.id())).toList(),catalog.behaviors().stream().filter(b->!b.id().equals(inventory.id())).toList(),next));
    }
    private void write(Catalog result)throws IOException{
        String text=JSON.toJson(result);
        if(text.getBytes(StandardCharsets.UTF_8).length>2_000_000)throw new IllegalArgumentException("规则目录过大");
        safe(file);Files.createDirectories(root);
        if(catalog.format()<FORMAT&&Files.exists(file)){
            // Reads never rewrite. First upgrade keeps the exact source for explicit downgrade recovery.
            var backup=Files.createTempFile(root,"external-rules-v"+catalog.format()+"-",".backup");Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING);
        }
        var temp=Files.createTempFile(root,"external-rules-",".tmp");
        IOException failure=null;
        try{
            Files.writeString(temp,text,StandardCharsets.UTF_8);
            try{replacePrepared(temp,true);}
            // Preserve the existing compatibility path only for filesystems without atomic moves.
            // A Windows lock is NOT permission to fall back to a non-atomic overwrite.
            catch(AtomicMoveNotSupportedException unsupported){replacePrepared(temp,false);}
            catalog=result;
        }catch(IOException error){failure=error;throw error;}
        finally{try{Files.deleteIfExists(temp);}catch(IOException cleanup){if(failure!=null)failure.addSuppressed(cleanup);else throw cleanup;}}
    }
    /** Retry only the already-written file's rename, never publication, generation or game effects.
     * Four attempts, at most 2 + 4 + 8 ms requested waiting; persistent errors preserve the catalog. */
    private void replacePrepared(Path temporary,boolean atomic)throws IOException{
        CopyOption[] options=atomic?new CopyOption[]{StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE}:new CopyOption[]{StandardCopyOption.REPLACE_EXISTING};
        SafeFileWriter.retryAccessDenied(temporary, "外部规则保存重试已中断", () -> replacement.move(temporary, file, options));
    }

    private void safe(Path p)throws IOException{
        new com.reality.common.path.DefaultRealityPathService().validatePathSafety(p,root,null);
        if(Files.exists(p,LinkOption.NOFOLLOW_LINKS)&&(Files.isSymbolicLink(p)||!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)))throw new IOException("规则路径不是普通文件，保留原件");
    }
}
