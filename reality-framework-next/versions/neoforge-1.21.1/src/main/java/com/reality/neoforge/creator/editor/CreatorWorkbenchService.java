package com.reality.neoforge.creator.editor;
import com.reality.neoforge.creator.content.ContentDefinitionValidation;

import com.reality.common.creator.content.ContentApplicationStore;
import com.reality.common.creator.content.EntityBlueprintStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.editor.CreatorWorkspaceStore;
import com.reality.common.creator.editor.WorkbenchSnapshot;
import com.reality.common.creator.graph.CardGraphEngine;
import com.reality.common.creator.trigger.CanvasEventSubjects;
import com.reality.neoforge.creator.content.ExternalBlockInstanceEditor;
import com.reality.neoforge.creator.content.ExternalEntityInstanceEditor;
import com.reality.neoforge.creator.content.ExternalItemInstanceEditor;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.core.creator.trigger.CanvasBudgetView;
import com.reality.core.creator.script.CanvasPhysicalScripts;

import com.google.gson.*;
import com.reality.core.creator.graph.CardGraph;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.BlockResolutionCache;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.neoforge.item.blueprint.BlueprintItem;
import com.reality.neoforge.item.blueprint.BlueprintStacks;
import com.reality.neoforge.item.blueprint.BlueprintItemOverrides;
import com.reality.neoforge.item.blueprint.BlueprintItemTimeBudgets;
import com.reality.core.creator.content.DefinitionIdentity;
import com.reality.neoforge.network.creator.ItemBlueprintsPayload;
import com.reality.core.creator.graph.CardGraph.Subject;
import com.reality.core.event.*;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.NeoForgeNetworkHandler;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import java.nio.file.Path;
import java.util.*;

/** Server-thread only. Each server session owns one catalog; fail closed on bad files. */
public final class CreatorWorkbenchService {
    public static final Gson JSON=new Gson();
    private static CreatorWorkbenchService active;
    private final MinecraftServer server;
    private final CreatorWorkspaceStore store;
    private final ItemBlueprintStore items;
    private final EntityBlueprintStore entities;
    private final ContentApplicationStore applications;
    private final Set<String> givenRequests=new HashSet<>();
    private final CardGraphEngine engine=new CardGraphEngine();
    private final Set<String> processed=new LinkedHashSet<>();
    private record EventReferences(ItemBlueprint definition,List<StudioDataInput> references){
    }
    private final Map<DefinitionIdentity<ItemBlueprint>,EventReferences> eventReferences=new LinkedHashMap<>(16,.75f,true);
    private List<StudioDataInput> eventReferences(ItemBlueprint item){
        var key=new DefinitionIdentity<>(item);
        var found=eventReferences.get(key);
        if(found==null){
            found=new EventReferences(item,item.events().stream().flatMap(p->p.references().stream()).distinct().toList());
            eventReferences.put(key,found);
            if(eventReferences.size()>128)eventReferences.remove(eventReferences.keySet().iterator().next());
        }
        return found.references();
    }
    private final Deque<String> trace=new ArrayDeque<>();
    private Map<String,Double> lastWorldValues=Map.of();
    private Set<String> worldViewKeys=Set.of();
    private boolean itemBudgetViews;
    private Set<com.reality.core.creator.appearance.VisualAssetReference> visualAssets=Set.of();
    private List<CardGraph> tickGraphs=List.of();
    private final BlockResolutionCache blockSelections=new BlockResolutionCache(128,128);
    public static ItemBlueprint.Resolved resolveBlock(net.minecraft.server.MinecraftServer server,BlockBlueprint definition,StudioDataInput.Context context){
        if(active==null||active.server!=server)return definition.canvas().resolve("放置对象","",context);
        return active.blockSelections.resolve(definition,context);
    }
    private long budgetTick=Long.MIN_VALUE;
    private int evaluatedThisTick;
    private final Map<UUID,Long> lastWarning=new HashMap<>();
    private CreatorWorkbenchService(MinecraftServer server,Path data) throws java.io.IOException {
        this.server=server;
        store=new CreatorWorkspaceStore(data);
        items=new ItemBlueprintStore(data);
        entities=new EntityBlueprintStore(data);
        applications=new ContentApplicationStore(data);
        refreshIndexes();
    }
    public static void start(MinecraftServer server,Path data) {
        BlueprintItemTimeBudgets.stop();
        BlueprintItemOverrides.stop();
        ExternalItemInstanceEditor.stop();
        com.reality.neoforge.entity.BlueprintEntityRuntime.clearViews();
        active=null;
        BlueprintItem.clearAll();
        com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.stop();
        com.reality.neoforge.item.blueprint.BlueprintBlockOverrides.stop();
        com.reality.neoforge.entity.BlueprintEntityOverrides.stop();
        ExternalBlockInstanceEditor.stop();
        ExternalEntityInstanceEditor.stop();
        ExternalRuleService.stop();
        try {
            active=new CreatorWorkbenchService(server,data);
            ExternalRuleService.start(server,data);
            BlueprintItemTimeBudgets.start(server,data);
            BlueprintItemOverrides.start(server,data);
            com.reality.neoforge.item.blueprint.BlueprintBlockOverrides.start(server,data);
            com.reality.neoforge.entity.BlueprintEntityOverrides.start(server,data);
            collectCatalogVisualAssets(active.items.catalog().items(),active.entities.catalog().entities(),instanceVisualAssets());
            var allKeys=new HashSet<>(active.worldViewKeys);
            allKeys.addAll(BlueprintItemOverrides.worldReferences());
            if(allKeys.size()>1024)throw new IllegalArgumentException("物品模板与单件配置的世界显示引用超过容量");
            ExternalItemInstanceEditor.start(server,data);
            ExternalBlockInstanceEditor.start(server,data);
            ExternalEntityInstanceEditor.start(server,data);
            com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.start(server,data);
        }
        catch(Exception e) {
            active=null;
            BlueprintItemTimeBudgets.stop();
            BlueprintItemOverrides.stop();
            ExternalItemInstanceEditor.stop();
            com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.stop();
            com.reality.neoforge.item.blueprint.BlueprintBlockOverrides.stop();
            com.reality.neoforge.entity.BlueprintEntityOverrides.stop();
            ExternalBlockInstanceEditor.stop();
            ExternalEntityInstanceEditor.stop();
            RealityMod.LOGGER.error("Creator workbench disabled; original data preserved",e);
        }
    }
    public static void stop() {
        active=null;
        com.reality.neoforge.item.blueprint.ItemAreaRuntime.resetApplications();
        BlueprintItemTimeBudgets.stop();
        BlueprintItem.clearAll();
        BlueprintItemOverrides.stop();
        ExternalItemInstanceEditor.stop();
        ExternalRuleService.stop();
        ExternalBlockInstanceEditor.stop();
        ExternalEntityInstanceEditor.stop();
        com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.stop();
        com.reality.neoforge.item.blueprint.BlueprintBlockOverrides.stop();
        com.reality.neoforge.entity.BlueprintEntityOverrides.stop();
        com.reality.neoforge.entity.BlueprintEntityRuntime.clearViews();
    }
    public static JsonObject ruleStatus(MinecraftServer server) {
        if(active==null||active.server!=server)throw new IllegalStateException("游戏规则未就绪");
        var result=new JsonObject();
        result.addProperty("revision",active.store.catalog().revision()+ExternalRuleService.revision()+active.applications.revision());
        var rules=new JsonArray();
        for(var graph:active.store.catalog().graphs()){
            var row=new JsonObject();
            row.addProperty("id",graph.id().toString());
            row.addProperty("name",graph.name());
            row.addProperty("enabled",graph.enabled());
            rules.add(row);
        }
        rules.addAll(ExternalRuleService.rows());
        for(var entry:active.applications.entries()){
            var row=new JsonObject();
            row.addProperty("id","content:"+entry.id());
            row.addProperty("boardId",Optional.ofNullable(ExternalEditorService.contentBoard(entry.id())).orElse(entry.board()));
            row.addProperty("name",entry.name());
            row.addProperty("kind",entry.kind());
            row.addProperty("applied",entry.applied());
            row.addProperty("enabled",entry.enabled());
            rules.add(row);
        }
        for(var item:active.items.catalog().items())if(active.applications.find(item.id()).isEmpty()){
            var row=new JsonObject();
            row.addProperty("id","content:"+item.id());
            row.addProperty("boardId",ExternalEditorService.contentBoard(item.id()));
            row.addProperty("name",item.name());
            row.addProperty("kind","item");
            row.addProperty("enabled",true);
            rules.add(row);
        }
        for(var entity:active.entities.catalog().entities())if(active.applications.find(entity.id()).isEmpty()){
            var row=new JsonObject();
            row.addProperty("id","content:"+entity.id());
            row.addProperty("boardId",ExternalEditorService.contentBoard(entity.id()));
            row.addProperty("name",entity.name());
            row.addProperty("kind","entity");
            row.addProperty("enabled",true);
            rules.add(row);
        }
        result.add("rules",rules);
        return result;
    }
    public static String setRuleEnabled(MinecraftServer server,String identity,boolean enabled,long expectedRevision) throws java.io.IOException {
        if(active==null||active.server!=server)throw new IllegalStateException("游戏规则未就绪");
        var catalog=active.store.catalog();
        if(expectedRevision>=0&&expectedRevision!=catalog.revision()+ExternalRuleService.revision()+active.applications.revision())throw new IllegalStateException("规则状态已变化，请刷新后重试");
        if(identity.startsWith("content:")){
            setContentEnabled(server,Map.of(UUID.fromString(identity.substring(8)),enabled));
            return enabled?"已开启内容能力与外观":"已关闭内容能力与外观；实物及自身数据保留";
        }
        if(ExternalRuleService.owns(identity)&&catalog.graphs().stream().anyMatch(g->g.name().equals(identity)))throw new IllegalArgumentException("存在重名规则，请使用列表中的 ID");
        if(ExternalRuleService.owns(identity)){
            try{
                return ExternalRuleService.setEnabled(identity,enabled);
            }
            catch(java.io.IOException e){
                throw e;
            }
            catch(Exception e){
                throw new IllegalArgumentException(e.getMessage(),e);
            }
        }
        var matches=catalog.graphs().stream().filter(g->g.id().toString().equals(identity)||g.name().equals(identity)).toList();
        if(matches.size()!=1)throw new IllegalArgumentException(matches.isEmpty()?"找不到已生效的卡片规则，请先查看规则列表":"存在重名规则，请用列表中的 ID 指定");
        var found=matches.getFirst();
        if(found.enabled()!=enabled){
            var next=catalog.graphs().stream().map(g->g.id().equals(found.id())?new CardGraph(g.id(),g.name(),g.trigger(),g.match(),enabled,g.nodes(),g.edges(),g.schedule()):g).toList();
            active.store.replace(catalog.revision(),next,catalog.automaticPlayers(),manager().getVariableRegistry()::find);
            active.refreshIndexes();
        }
        return (enabled?"已启用「":"已停用「")+found.name()+"」；已保存，后续事件按新状态执行";
    }
    public static Optional<ItemBlueprint> findItem(MinecraftServer server,UUID id) {
        return contentActive(server,id)?active.items.find(id):Optional.empty();
    }
    /** Server-thread board operation. Validate the complete set before writing or synchronizing any item. */
    public static void setContentEnabled(MinecraftServer server,Map<UUID,Boolean> changes)throws java.io.IOException{
        if(active==null||active.server!=server)throw new IllegalStateException("游戏规则未就绪");
        var updates=new ArrayList<ContentApplicationStore.Entry>();
        for(var change:changes.entrySet()){
            var id=change.getKey();boolean enabled=change.getValue();var row=active.applications.find(id).orElse(null);
            if(row==null){
                var item=active.items.find(id).orElse(null);var entity=active.entities.find(id).orElse(null);
                if(item==null&&entity==null)throw new IllegalArgumentException("内容不存在");
                row=new ContentApplicationStore.Entry(id,id.toString(),item!=null?"item":"entity",item!=null?item.name():entity.name(),true,true);
            }
            if(!row.applied())throw new IllegalStateException("内容已撤销应用，请先应用到游戏");
            if(row.enabled()!=enabled)updates.add(new ContentApplicationStore.Entry(id,row.board(),row.kind(),row.name(),true,enabled));
        }
        if(updates.isEmpty())return;
        active.applications.putAll(updates);
        try{for(var row:updates)if(!row.enabled())com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.deactivateTemplate(row.id());}
        finally{contentChanged();}
    }
    public static boolean contentActive(MinecraftServer server,UUID id){
        return active!=null&&active.server==server&&active.applications.active(id);
    }
    /** Immutable catalog identity lets storage discovery revisit existing containers once after edits. */
    public static Object itemAreaGeneration(MinecraftServer server){return active!=null&&active.server==server?active.items.catalog():null;}
    public static com.reality.core.holder.RuleEffectSource contentSource(UUID id){
        var row=active==null?null:active.applications.find(id).orElse(null);
        return row==null?null:new com.reality.core.holder.RuleEffectSource(id,row.generation());
    }
    public static Boolean contentSourceActive(com.reality.core.holder.RuleEffectSource source){
        if(active==null||source==null)return null;
        var row=active.applications.find(source.rule()).orElse(null);
        return row==null?null:row.applied()&&row.enabled()&&row.generation()==source.generation();
    }
    public static UUID contentId(String board){
        UUID.fromString(board);
        return UUID.nameUUIDFromBytes(("reality:external-content:"+board).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    public static boolean contentApplied(String board){
        if(active==null)return false;
        var id=contentId(board);
        return active.applications.find(id).map(ContentApplicationStore.Entry::applied).orElseGet(()->active.items.find(id).isPresent()||active.entities.find(id).isPresent());
    }
    public static Optional<ItemBlueprint> storedItem(String board){
        return active==null?Optional.empty():active.items.find(contentId(board));
    }
    public static Optional<EntityBlueprint> storedEntity(String board){
        return active==null?Optional.empty():active.entities.find(contentId(board));
    }
    public static void appliedContent(ServerPlayer actor,String board,String kind,String name)throws java.io.IOException{
        appliedContent(actor,board,kind,name,false);
    }
    public static void appliedContent(ServerPlayer actor,String board,String kind,String name,boolean reload)throws java.io.IOException{
        appliedContent(actor,board,kind,name,reload,null);
    }
    public static void appliedContent(ServerPlayer actor,String board,String kind,String name,boolean reload,Boolean boardEnabled)throws java.io.IOException{
        if(active==null||active.server!=actor.getServer()||!actor.hasPermissions(2))throw new IllegalStateException("无创作权限");
        var id=contentId(board);
        var old=active.applications.find(id).orElse(null);
        boolean enabled=boardEnabled!=null?boardEnabled:old==null?reload:old.applied()&&old.enabled();
        active.applications.put(new ContentApplicationStore.Entry(id,board,kind,name,true,enabled));
        contentChanged();
    }
    public static JsonObject withdrawContent(ServerPlayer actor,String board)throws java.io.IOException{
        if(active==null||active.server!=actor.getServer()||!actor.hasPermissions(2))throw new IllegalStateException("无创作权限");
        var id=contentId(board);
        var item=active.items.find(id).orElse(null);
        var entity=active.entities.find(id).orElse(null);
        if(item==null&&entity==null)throw new IllegalArgumentException("该内容未应用");
        active.applications.put(new ContentApplicationStore.Entry(id,board,item!=null?"item":"entity",item!=null?item.name():entity.name(),false,false));
        try{
            com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.deactivateTemplate(id);
        }
        finally{
            contentChanged();
        }
        var result=new JsonObject();
        result.addProperty("id",id.toString());
        result.addProperty("kind",item!=null?"item":"entity");
        result.addProperty("message","已撤销应用：保留实物、身份、自身数值及库存，仅卸载自定义能力和外观覆盖；草稿保留");
        return result;
    }
    private static void contentChanged(){
        active.refreshIndexes();
        active.blockSelections.clear();
        BlueprintItem.clearAll();
        com.reality.neoforge.entity.BlueprintEntityRuntime.clearViews();
        ExternalRuleService.refreshOwnedEffects();
        for(var player:active.server.getPlayerList().getPlayers()){
            syncItems(player);
            com.reality.neoforge.item.blueprint.BlueprintEquipmentRuntime.refresh(player,false);
        }
    }
    /** An async syntax check must not publish into a restarted or concurrently edited catalog. */
    public static java.util.function.BooleanSupplier publicationCurrent(MinecraftServer server){
        var accepted=active;
        if(accepted==null||accepted.server!=server)return ()->false;
        var items=accepted.items.catalog();
        var entities=accepted.entities.catalog();
        long applicationRevision=accepted.applications.revision();
        return ()->active==accepted&&accepted.server==server&&accepted.items.catalog()==items&&accepted.entities.catalog()==entities&&accepted.applications.revision()==applicationRevision;
    }
    public static boolean hasItemBudgetViews(MinecraftServer server){
        return active!=null&&active.server==server&&active.itemBudgetViews;
    }
    public static Optional<com.reality.core.creator.content.EntityBlueprint> findEntity(MinecraftServer server,UUID id){
        return contentActive(server,id)?active.entities.find(id):Optional.empty();
    }
    public static void publishExternalEntity(ServerPlayer actor,com.reality.core.creator.content.EntityBlueprint entity,List<VariableDefinition> definitions){
        validateExternalEntity(actor,entity,definitions);
        try{
            manager().publishDefinitions(definitions);
            active.entities.save(entity,active.entities.find(entity.id()).orElse(null));
        }
        catch(java.io.IOException error){
            throw new IllegalStateException("生物库保存失败",error);
        }
        active.refreshIndexes();
        NeoForgeNetworkHandler.broadcastDefinitions(manager().getVariableRegistry().all());
    }
    /** Registry, size and combined visual budgets are checked before immutable assets are committed. */
    public static void validateExternalEntity(ServerPlayer actor,EntityBlueprint entity,List<VariableDefinition> definitions){
        validateExternalEntityDefinition(actor,entity,definitions);
        var next=new ArrayList<>(active.entities.catalog().entities());
        next.removeIf(e->e.id().equals(entity.id()));
        next.add(entity);
        var catalog=new EntityBlueprintStore.Catalog(EntityBlueprintStore.FORMAT,next);
        if(com.reality.common.creator.schema.CreatorJson.JSON.toJson(catalog).getBytes(java.nio.charset.StandardCharsets.UTF_8).length>4_000_000)throw new IllegalArgumentException("生物库超过安全容量，原配置保留");
        collectCatalogVisualAssets(active.items.catalog().items(),next,instanceVisualAssets());
    }
    /** Validate an effective entity definition without treating an instance edit as a template update. */
    public static void validateExternalEntityDefinition(ServerPlayer actor,EntityBlueprint entity,List<VariableDefinition> definitions){
        if(!actor.hasPermissions(2)||active==null||active.server!=actor.getServer())throw new IllegalStateException("无创作权限或生物目录未就绪");
        com.reality.neoforge.entity.BlueprintEntityRuntime.validate(entity,actor.serverLevel());
        var merged=new HashMap<VariableId,VariableDefinition>();
        manager().getVariableRegistry().all().forEach(d->merged.put(d.id(),d));
        for(var d:definitions){
            var previous=merged.putIfAbsent(d.id(),d);
            if(previous!=null&&(previous.domain()!=d.domain()||previous.type()!=d.type()))throw new IllegalArgumentException("数值分区或类型冲突："+d.id());
        }
        ContentDefinitionValidation.validateEntityVariables(entity,id->Optional.ofNullable(merged.get(id)));
    }

    public static void ensureExternalEntityDefinitions(ServerPlayer actor,List<VariableDefinition> definitions){
        // The same additive import is used, but never publish a template or initialize an entity.
        ensureExternalBlockDefinitions(actor,definitions);
    }
    public static void publishExternalItem(ServerPlayer actor,ItemBlueprint item){
        if(!actor.hasPermissions(2)||active==null||active.server!=actor.getServer())throw new IllegalStateException("无创作权限或物品目录未就绪");
        publishExternalItem(actor,item,List.of());
    }
    public static void publishExternalItem(ServerPlayer actor,ItemBlueprint item,List<VariableDefinition> definitions){
        validateExternalItem(actor,item,definitions);
        var registry=manager().getVariableRegistry();
        // Publication updates display permission but never grants values or overwrites numeric settings.
        try{
            manager().publishDefinitions(definitions);
        }
        catch(Exception e){
            throw new IllegalStateException("数值库导入失败",e);
        }
        NeoForgeNetworkHandler.broadcastDefinitions(registry.all());
        try{
            active.items.save(item,active.items.find(item.id()).orElse(null),CreatorWorkbenchService::validateItem);
        }
        catch(java.io.IOException e){
            throw new IllegalStateException("物品定义保存失败",e);
        }
        active.refreshIndexes();
        for(var player:active.server.getPlayerList().getPlayers())syncItems(player);
    }
    /** Check the whole publication before writing assets, definitions or creator sources. */
    public static void validateExternalItem(ServerPlayer actor,ItemBlueprint item,List<VariableDefinition> definitions){
        validateExternalPlacementContinuity(actor,item);
        validateExternalItemDefinition(actor,item,definitions);
        var displayed=new HashSet<>(com.reality.neoforge.item.blueprint.BlueprintBlockOverrides.worldReferences());
        displayed.addAll(BlueprintItemOverrides.worldReferences());
        for(var existing:active.items.catalog().items())if(!existing.id().equals(item.id()))displayed.addAll(BlueprintItemOverrides.worldReferences(existing));
        displayed.addAll(BlueprintItemOverrides.worldReferences(item));
        if(displayed.size()>1024)throw new IllegalArgumentException("模板与已加载实例的世界显示引用合计超过容量");
        var next=new ArrayList<>(active.items.catalog().items());
        next.removeIf(i->i.id().equals(item.id()));
        next.add(item);
        var catalog=new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,next);
        if(com.reality.common.creator.schema.CreatorJson.JSON.toJson(catalog).getBytes(java.nio.charset.StandardCharsets.UTF_8).length>256_000)throw new IllegalArgumentException("物品库超过当前同步容量，原配置保留");
        collectCatalogVisualAssets(next,active.entities.catalog().entities(),instanceVisualAssets());
    }
    public static void validateExternalItemDefinition(ServerPlayer actor,ItemBlueprint item,List<VariableDefinition> definitions){
        if(!actor.hasPermissions(2)||active==null||active.server!=actor.getServer())throw new IllegalStateException("无创作权限或物品目录未就绪");
        var merged=new HashMap<VariableId,VariableDefinition>();
        manager().getVariableRegistry().all().forEach(d->merged.put(d.id(),d));
        for(var d:definitions){
            var previous=merged.putIfAbsent(d.id(),d);
            if(previous!=null&&(previous.domain()!=d.domain()||previous.type()!=d.type()))throw new IllegalArgumentException("数值与已有游戏定义的分区或类型冲突："+d.id());
        }
        ContentDefinitionValidation.validateItem(item,id->Optional.ofNullable(merged.get(id)));
    }
    public static void validateExternalItemInstance(ServerPlayer actor,ItemBlueprint item,List<VariableDefinition> definitions)throws java.io.IOException{
        validateExternalItemDefinition(actor,item,definitions);
        BlueprintItemOverrides.validateSave(actor.getServer(),item);
        var displayed=new HashSet<>(active.worldViewKeys);
        displayed.addAll(BlueprintItemOverrides.worldReferences());
        displayed.addAll(com.reality.neoforge.item.blueprint.BlueprintBlockOverrides.worldReferences());
        displayed.addAll(BlueprintItemOverrides.worldReferences(item));
        if(displayed.size()>1024)throw new IllegalArgumentException("物品实例的世界显示引用超出容量");
        var assets=new HashSet<>(instanceVisualAssets());
        assets.addAll(BlueprintItemOverrides.references(item));
        collectCatalogVisualAssets(active.items.catalog().items(),active.entities.catalog().entities(),assets);
    }
    /** Offline chunks may still reference any published flow; never silently orphan their identity. */
    static void validateExternalPlacementContinuity(ServerPlayer actor,ItemBlueprint item){
        if(!actor.hasPermissions(2)||active==null||active.server!=actor.getServer())throw new IllegalStateException("无创作权限或物品目录未就绪");
        var previous=active.items.find(item.id()).orElse(null);
        if(previous==null)return;
        var next=new HashSet<UUID>();
        item.placements().values().forEach(flow->next.add(flow.id()));
        var removed=previous.placements().values().stream().map(flow->flow.id()).filter(id->!next.contains(id)).distinct().sorted().toList();
        if(!removed.isEmpty())throw new IllegalArgumentException("更新删除或更换了已发布的放置流程入口（"+removed+"）。旧方块可能仍引用这些流程；请保留原入口卡及其连接，或复制画板创建独立新模板。此次未更新模板");
    }
    public static void syncItems(ServerPlayer player) {
        var catalog=active!=null&&active.server==player.getServer()?active.items.catalog():new ItemBlueprintStore.Catalog(1,List.of());
        PacketDistributor.sendToPlayer(player,new ItemBlueprintsPayload(catalog,active!=null?active.applications.inactive():Set.of()));
        com.reality.neoforge.item.blueprint.BlueprintItemBudgetViews.invalidate(player);
        BlueprintItemOverrides.sync(player);
        if(active!=null&&active.server==player.getServer())PacketDistributor.sendToPlayer(player,new com.reality.neoforge.network.creator.BlueprintWorldValuesPayload(active.worldValues()));
    }
    private void refreshIndexes(){
        var keys=new HashSet<String>();
        itemBudgetViews=items.catalog().items().stream().anyMatch(i->CanvasBudgetView.needed(i.canvas())||CanvasBudgetView.needed(i.ground()));
        visualAssets=collectCatalogVisualAssets(items.catalog().items(),entities.catalog().entities(),List.of());
        for(var item:items.catalog().items())for(var input:item.visualReferences())
            if(input.kind()==com.reality.core.creator.graph.StudioDataInput.Kind.VARIABLE&&input.source()==VariableDomain.WORLD)keys.add(input.key());
        worldViewKeys=Set.copyOf(keys);
        tickGraphs=store.catalog().graphs().stream().filter(g->g.enabled()&&g.trigger()==EventType.INTERVAL).toList();
    }
    private Map<String,Double> worldValues(){
        var result=new LinkedHashMap<String,Double>();
        var holder=bridge().ofLevel(server.overworld());
        var keys=new HashSet<>(worldViewKeys);
        keys.addAll(BlueprintItemOverrides.worldReferences());
        keys.addAll(com.reality.neoforge.item.blueprint.BlueprintBlockOverrides.worldReferences());
        for(String key:keys)holder.effectiveRaw(VariableId.parse(key)).ifPresent(value->result.put(key,value));
        return Map.copyOf(result);
    }
    public static Set<String> templateWorldReferences(){
        return active==null?Set.of():active.worldViewKeys;
    }
    public static Set<com.reality.core.creator.appearance.VisualAssetReference> templateVisualAssets(){
        return active==null?Set.of():active.visualAssets;
    }
    public static Set<VisualAssetReference> instanceVisualAssets(){
        var assets=new HashSet<>(com.reality.neoforge.item.blueprint.BlueprintBlockOverrides.visualAssets());
        assets.addAll(BlueprintItemOverrides.visualAssets());
        assets.addAll(com.reality.neoforge.entity.BlueprintEntityOverrides.visualAssets());
        return Set.copyOf(assets);
    }
    private static void collectVisualAssets(ItemBlueprint item,Set<com.reality.core.creator.appearance.VisualAssetReference> assets){
        var flows=new ArrayList<com.reality.core.creator.trigger.CanvasItemProgram>();
        if(item.canvas()!=null)flows.add(item.canvas());
        if(item.ground()!=null)flows.add(item.ground());
        item.placements().values().forEach(b->flows.add(b.canvas()));
        for(var flow:flows)for(var n:flow.nodes())assets.addAll(n.assets());
        assets.addAll(item.eventVisualAssets());
    }
    /** Includes unselected forms and saved (even unloaded) instance overlays, never private variable values. */
    static Set<VisualAssetReference> collectCatalogVisualAssets(Collection<ItemBlueprint> items,Collection<EntityBlueprint> entities,Collection<VisualAssetReference> instances){
        var assets=new HashSet<>(instances);
        items.forEach(item->collectVisualAssets(item,assets));
        for(var entity:entities)assets.addAll(entity.visualAssets());
        com.reality.common.creator.assets.VisualAssetBudget.validateVisualAssetReferences(assets);
        return Set.copyOf(assets);
    }
    public static void tickWorldViews(){
        if(active==null||active.server.overworld()==null)return;
        var values=active.worldValues();
        if(values.equals(active.lastWorldValues))return;
        active.lastWorldValues=values;
        var payload=new com.reality.neoforge.network.creator.BlueprintWorldValuesPayload(values);
        for(var player:active.server.getPlayerList().getPlayers())PacketDistributor.sendToPlayer(player,payload);
    }
    private static com.reality.neoforge.storage.NeoForgePlayerStateManager manager() {
        return RealityMod.getInstance().getPlayerStateManager();
    }
    private static com.reality.neoforge.holder.NeoForgeHolderBridge bridge() {
        return RealityMod.getInstance().getHolderBridge();
    }
    public static CreatorResult executeRequest(ServerPlayer player,CreatorRequest request) {
        if(!player.hasPermissions(2)) {
            return reply(player,request,false,"需要管理员权限","");
        }
        if(active==null || active.server!=player.getServer()) {
            return reply(player,request,false,"工作台数据未就绪或损坏；请查看服务端日志","");
        }
        String message="已刷新";
        boolean ok=true;
        JsonObject body;
        try {
            body=JsonParser.parseString(request.body()).getAsJsonObject();
        }
        catch(RuntimeException e) {
            return reply(player,request,false,"请求格式错误","");
        }
        try {
            message=active.execute(player,request,body);
        }
        catch(Exception e) {
            ok=false;
            message=Objects.toString(e.getMessage(),e.getClass().getSimpleName());
        }
        String snapshot="";
        try {
            snapshot=JSON.toJson(active.snapshot(player,body));
        }
        catch(Exception e) {
            ok=false;
            message+="；读取结果失败："+e.getMessage();
        }
        return reply(player,request,ok,message,snapshot);
    }
    private static CreatorResult reply(ServerPlayer player,CreatorRequest req,boolean ok,String message,String data) {
        if(message.length()>512) message=message.substring(0,512);
        if(data.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>900_000) {
            ok=false;
            message+="；工作台快照超过本批同步容量";
            data="";
        }
        return new CreatorResult(req.id(),ok,message,data);
    }
    private String execute(ServerPlayer actor,CreatorRequest request,JsonObject body) throws Exception {
        var registry=manager().getVariableRegistry();
        switch(request.operation()) {
            case REFRESH -> {
                return "已从服务器刷新";
            }
            case SAVE_ITEM -> {
                var item=JSON.fromJson(body.get("item"),ItemBlueprint.class);
                if(item.events().stream().anyMatch(CanvasPhysicalScripts::scripted)||CanvasPhysicalScripts.placed(item))throw new IllegalArgumentException("含代码模板请从外部编辑器发布，以完成异步语法与会话检查");
                var previous=JSON.fromJson(body.get("previous"),ItemBlueprint.class);
                validateExternalItem(actor,item,List.of());
                items.save(item,previous,CreatorWorkbenchService::validateItem);
                refreshIndexes();
                for(var player:server.getPlayerList().getPlayers())syncItems(player);
                return "物品模板已保存；继承此模板的物品使用更新，单件独立配置保留";
            }
            case GIVE_ITEM -> {
                String key=actor.getUUID()+":"+request.id();
                if(givenRequests.contains(key))return "此给予请求已经完成，不重复发放";
                // Refuse new requests at the bound instead of evicting replay protection.
                if(givenRequests.size()>=8192)throw new IllegalStateException("本次服务器会话给予次数已达安全容量");
                var item=items.find(UUID.fromString(body.get("itemId").getAsString())).orElseThrow(()->new IllegalArgumentException("请先保存物品"));
                var expected=JSON.fromJson(body.get("expected"),ItemBlueprint.class);
                if(!item.equals(expected))throw new IllegalStateException("物品定义已变化，请重新读取后给予");
                validateItem(item);
                if(!BlueprintStacks.giveOne(actor,BlueprintItem.create(item)))throw new IllegalStateException("背包已满，且没有可合并的物品；未丢弃或覆盖任何物品");
                givenRequests.add(key);
                actor.getInventory().setChanged();
                actor.containerMenu.broadcastChanges();
                return "已给予你 1 个「"+item.name()+"」"+(item.initialValues().isEmpty()?"，相同无独立状态物品会自动堆叠":"，按模板初始化了这一件的独立数值");
            }
            case SAVE_DEFINITION -> {
                VariableDefinition definition=JSON.fromJson(body.get("definition"),VariableDefinition.class);
                VariableDefinition previous=JSON.fromJson(body.get("previous"),VariableDefinition.class);
                if(!Objects.equals(previous,registry.find(definition.id()).orElse(null)))
                    throw new IllegalStateException("数值已被其他创作者修改；刷新后再编辑");
                if(definition.domain()==VariableDomain.LEGACY) throw new IllegalArgumentException("旧版定义暂为只读，请在正确分区新建");
                var validation=new com.reality.common.editor.variable.VariableEditorService().validateDefinition(definition);
                if(!validation.isValid()) throw new IllegalArgumentException(String.join("；",validation.errors()));
                manager().saveDefinition(definition);
                NeoForgeNetworkHandler.broadcastDefinitions(registry.all());
                return "数值定义已保存；已有目标数值不会被重置";
            }
            case SAVE_GRAPH, DELETE_GRAPH -> {
                List<CardGraph> next=new ArrayList<>(store.catalog().graphs());
                UUID id=UUID.fromString(body.get("graphId").getAsString());
                var previous=next.stream().filter(g->g.id().equals(id)).findFirst().orElse(null);
                next.removeIf(g->g.id().equals(id));
                if(request.operation()==CreatorRequest.Operation.SAVE_GRAPH) {
                    CardGraph graph=JSON.fromJson(body.get("graph"),CardGraph.class);
                    if(!id.equals(graph.id())) throw new IllegalArgumentException("图身份不一致");
                    graph.requireSameItemOwner(previous);
                    if(graph.itemOwner().isPresent()&&items.find(graph.itemOwner().get()).isEmpty())throw new IllegalArgumentException("此效果所属物品不存在");
                    if(graph.itemStateScope().isPresent()&&!graph.itemStateScope().get().equals("default")) {
                        var owner=items.find(graph.itemOwner().orElseThrow()).orElseThrow();
                        if(owner.states().stream().noneMatch(s->s.id().toString().equals(graph.itemStateScope().get())))
                            throw new IllegalArgumentException("此效果绑定的形态不存在或不属于当前物品");
                    }
                    next.add(graph);
                }
                store.replace(request.revision(),next,store.catalog().automaticPlayers(),registry::find);
                refreshIndexes();
                return "规则已保存并应用";
            }
            case TOGGLE_AUTO -> {
                VariableDefinition def=registry.find(VariableId.parse(body.get("variable").getAsString())).orElseThrow();
                if(def.domain()!=VariableDomain.PLAYER) throw new IllegalArgumentException("只能自动给予玩家分区的数值");
                Set<String> next=new HashSet<>(store.catalog().automaticPlayers());
                boolean enabled=body.get("enabled").getAsBoolean();
                if(enabled) next.add(def.id().toString());
                else next.remove(def.id().toString());
                store.replace(request.revision(),store.catalog().graphs(),next,registry::find);
                if(enabled) for(ServerPlayer p:server.getPlayerList().getPlayers()) giveDefault(bridge().ofPlayer(p),def);
                flushValues();
                return enabled?"已开启自动给予：当前和今后加入的玩家；已有值保留":"已停止自动给予，已有玩家数值保留";
            }
            case ASSIGN, SET_VALUE -> {
                VariableDefinition def=registry.find(VariableId.parse(body.get("variable").getAsString())).orElseThrow();
                VariableHolder holder=switch(def.domain()) {
                    case PLAYER -> bridge().ofPlayer(selectedPlayer(actor,body));
                    case WORLD -> bridge().ofLevel(actor.level());
                    case ITEM -> bridge().ofItemStack(request.operation()==CreatorRequest.Operation.ASSIGN?
                        BlueprintStacks.prepareHeldIndividual(actor):actor.getMainHandItem());
                    default -> throw new IllegalArgumentException("本批赋予界面仅接入玩家、世界和不可堆叠手持物品");
                }
                ;
                if(holder==null) throw new IllegalArgumentException("请手持创作物品或不可堆叠物品，并先给予它数值");
                if(request.operation()==CreatorRequest.Operation.ASSIGN) giveDefault(holder,def);
                else {
                    if(!holder.snapshot().containsKey(def.id())) throw new IllegalArgumentException("目标尚未被给予该数值");
                    double value=body.get("value").getAsDouble();
                    if(!Double.isFinite(value)) throw new IllegalArgumentException("数值必须是有限数字");
                    holder.set(def.id(),value);
                }
                flushValues();
                actor.getInventory().setChanged();
                actor.containerMenu.broadcastChanges();
                return "已应用到目标（给予不会覆盖已有值）";
            }
        }
        throw new IllegalArgumentException("未知操作");
    }
    private static void giveDefault(VariableHolder holder,VariableDefinition def) {
        if(!holder.snapshot().containsKey(def.id())) holder.set(def.id(),def.defaultValue());
    }
    private static void validateItem(ItemBlueprint item) {
        ContentDefinitionValidation.validateItem(item,manager().getVariableRegistry()::find);
    }
    public static void validateExternalBlock(ServerPlayer actor,BlockBlueprint block){
        validateExternalBlock(actor,block,List.of());
    }
    public static void validateExternalBlock(ServerPlayer actor,BlockBlueprint block,List<VariableDefinition> definitions){
        if(!actor.hasPermissions(2)||active==null||active.server!=actor.getServer())throw new IllegalStateException("无创作权限或物品目录未就绪");
        var merged=new HashMap<VariableId,VariableDefinition>();
        manager().getVariableRegistry().all().forEach(d->merged.put(d.id(),d));
        for(var d:definitions){
            var previous=merged.putIfAbsent(d.id(),d);
            if(previous!=null&&(previous.domain()!=d.domain()||previous.type()!=d.type()))throw new IllegalArgumentException("数值与已有游戏定义的分区或类型冲突："+d.id());
        }
        var wrapper=new ItemBlueprint(UUID.randomUUID(),"实例配置校验","minecraft:stone","",ItemBlueprint.Capabilities.empty(),List.of(),Map.of(),Map.of(),null,List.of(),Map.of(block.id(),block));
        ContentDefinitionValidation.validateItem(wrapper,id->Optional.ofNullable(merged.get(id)));
    }
    /** Import a validated instance's referenced library definitions, without binding values or
    * republishing its shared template. Existing definitions remain authoritative. */
    public static void ensureExternalBlockDefinitions(ServerPlayer actor,List<VariableDefinition> definitions){
        if(!actor.hasPermissions(2)||active==null||active.server!=actor.getServer())throw new IllegalStateException("无创作权限或物品目录未就绪");
        try{
            manager().ensureDefinitions(definitions);
        }
        catch(Exception error){
            throw new IllegalStateException("实例数值库导入失败",error);
        }
        NeoForgeNetworkHandler.broadcastDefinitions(manager().getVariableRegistry().all());
    }

    private ServerPlayer selectedPlayer(ServerPlayer actor,JsonObject body) {
        if(!body.has("player")||body.get("player").isJsonNull()) return actor;
        return Objects.requireNonNull(server.getPlayerList().getPlayer(UUID.fromString(body.get("player").getAsString())),"所选玩家已离线");
    }
    private WorkbenchSnapshot snapshot(ServerPlayer actor,JsonObject body) {
        ServerPlayer target;
        try {
            target=selectedPlayer(actor,body);
        }
        catch(RuntimeException e) {
            target=actor;
        }
        var item=actor.getMainHandItem();
        // Reading the library must not assign an item identity or run auto-bindings.
        Map<String,Double> itemValues=new LinkedHashMap<>();
        var tag=item.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.EMPTY).copyTag();
        var values=tag.getCompound("reality:variables");
        for(String key:values.getAllKeys()) if(values.contains(key,net.minecraft.nbt.Tag.TAG_ANY_NUMERIC)) itemValues.put(key,values.getDouble(key));
        return new WorkbenchSnapshot(store.catalog(),List.copyOf(manager().getVariableRegistry().all()),
            server.getPlayerList().getPlayers().stream().map(p->new WorkbenchSnapshot.PlayerChoice(p.getUUID(),p.getScoreboardName())).toList(),
            target.getUUID(),strings(bridge().ofPlayer(target).snapshot()),strings(bridge().ofLevel(actor.level()).snapshot()),
            itemValues,item.isEmpty()?"空手":item.getHoverName().getString(),!item.isEmpty()&&(item.getMaxStackSize()==1||BlueprintItem.id(item).isPresent()),List.copyOf(trace),items.catalog().items());
    }
    private static Map<String,Double> strings(Map<VariableId,Double> values) {
        Map<String,Double> result=new LinkedHashMap<>();
        values.forEach((id,value)->result.put(id.toString(),value));
        return result;
    }
    private void flushValues() throws Exception {
        manager().getPlayerStateService().saveAll();
        RealityMod.getInstance().getWorldVariableStorage().save(bridge().ofLevel(server.overworld()));
    }
    public static void event(EventContext context) {
        if(active==null) return;
        try {
            if(active.run(context))ExternalRuleService.gameEvent(context);
        }
        catch(Exception e) {
            RealityMod.LOGGER.error("Creator graph event failed",e);
        }
    }
    /** Called only by actual server tick adapters. No schedules run in rendering or client ticks. */
    public static void itemTick(net.minecraft.world.level.Level level,ServerPlayer player,net.minecraft.world.item.ItemStack stack,
        CardGraph.TickLocation location,String instance){
        itemTick(level,player,stack,location,instance,player);
    }
    public static void itemTick(net.minecraft.world.level.Level level,ServerPlayer player,net.minecraft.world.item.ItemStack stack,
        CardGraph.TickLocation location,String instance,net.minecraft.world.entity.Entity carrier){
        if(active==null||level.isClientSide()||stack.isEmpty()||active.server!=level.getServer())return;
        var id=BlueprintItem.id(stack);
        if(id.isEmpty())return;
        com.reality.neoforge.item.blueprint.ItemAreaRuntime.carried(stack,carrier);
        String eventId="reality:crafted/"+id.get();
        long time=level.getGameTime();
        if(location==CardGraph.TickLocation.INVENTORY||location==CardGraph.TickLocation.OFF_HAND||location==CardGraph.TickLocation.EQUIPMENT||location==CardGraph.TickLocation.GROUND)
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,player,stack,carrier);
        if(active.tickGraphs.stream().noneMatch(g->g.itemOwner().filter(id.get()::equals).isPresent()&&g.schedule().due(time,location)))return;
        event(EventContext.builder(EventType.INTERVAL,eventId).withExecutor(player==null?null:bridge().ofPlayer(player))
            .withWorld(bridge().ofLevel(level)).withHeldItem(bridge().ofItemStack(stack)).withGameTime(time)
            .withDeduplicationKey(location+":"+instance+":"+time).withAttribute("studio_tick_location",location)
            .withAttribute("studio_inputs",new com.reality.neoforge.item.blueprint.BlueprintContext(stack,level,player).withPosition("self",carrier)).build());
    }
    private void runExternalEffects(EventContext context,String state,Map<Subject,VariableHolder> holders){
        if(state==null)return;
        try{
            var rawInput=context.getAttribute("studio_inputs").orElse(null);
            if(rawInput instanceof com.reality.neoforge.item.blueprint.BlueprintContext actual&&!actual.readyForItemEvents())return;
            UUID id=rawInput instanceof com.reality.neoforge.item.blueprint.BlueprintContext actual?actual.blueprintId().orElse(null):context.eventId().startsWith("reality:crafted/")?UUID.fromString(context.eventId().substring("reality:crafted/".length())):null;
            if(id==null||!contentActive(server,id))return;
            var item=rawInput instanceof com.reality.neoforge.item.blueprint.BlueprintContext actual?actual.definition().orElse(null):items.find(id).orElse(null);
            if(item==null||item.events().isEmpty())return;
            var input=(com.reality.core.creator.graph.StudioDataInput.Context)context.getAttribute("studio_inputs").orElse(null);
            if(input==null)return;
            var domains=new EnumMap<VariableDomain,VariableHolder>(VariableDomain.class);
            holders.forEach((k,v)->domains.put(k.domain,v));
            var owner=UUID.fromString(state);
            var roleInput=CanvasEventSubjects.freeze(context,input,eventReferences(item));
            com.reality.neoforge.item.blueprint.BlueprintEventTransaction.execute(item,owner,context,
                rawInput instanceof com.reality.neoforge.item.blueprint.BlueprintContext actual?actual:null,roleInput,
                CanvasEventSubjects.holders(context,domains),manager().getVariableRegistry()::find,p->true);
            trace.addFirst(item.name()+" · "+context.eventType()+" · 流程已检查");
            while(trace.size()>20)trace.removeLast();
        }
        catch(RuntimeException failure){
            long now=server.getTickCount();
            UUID key=UUID.nameUUIDFromBytes(context.eventId().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            long last=lastWarning.getOrDefault(key,Long.MIN_VALUE/2);
            if(now-last>=100){
                lastWarning.put(key,now);
                RealityMod.LOGGER.warn("External canvas event rejected: {}",failure.getMessage(),failure);
            }
        }
    }
    private boolean run(EventContext context) {
        String key=context.deduplicationKey().map(k->context.eventType()+":"+k).orElse(null);
        if(key!=null) {
            if(!processed.add(key)) return false;
            if(processed.size()>4096) processed.remove(processed.iterator().next());
        }
        if(context.eventType()==EventType.PLAYER_JOIN) context.executorHolder().ifPresent(holder->{
                for(String id:store.catalog().automaticPlayers()) manager().getVariableRegistry().find(VariableId.parse(id))
                .filter(d->d.domain()==VariableDomain.PLAYER).ifPresent(d->giveDefault(holder,d));
            }
            );
        Map<Subject,VariableHolder> holders=new EnumMap<>(Subject.class);
        context.executorHolder().or(()->context.observerHolder()).filter(h->h.type()==HolderType.PLAYER).ifPresent(h->holders.put(Subject.PLAYER,h));
        context.worldHolder().ifPresent(h->holders.put(Subject.WORLD,h));
        context.heldItemHolder().ifPresent(h->holders.put(Subject.ITEM,h));
        context.targetHolder().filter(h->h.type()==HolderType.ENTITY).ifPresent(h->holders.put(Subject.ENTITY,h));
        // Freeze once before any graph writes. Earlier effects cannot activate another form's rule
        // during this same event; a later real event takes a fresh snapshot.
        String eventState=(String)context.getAttribute("studio_item_state").orElse(null);
        if(eventState==null&&context.getAttribute("studio_inputs").orElse(null) instanceof com.reality.neoforge.item.blueprint.BlueprintContext input)
            eventState=input.eventState();
        runExternalEffects(context,eventState,holders);
        for(CardGraph graph:store.catalog().graphs()) if(graph.matches(context.eventType(),context.eventId(),eventState)) {
            if(graph.trigger()==EventType.INTERVAL&&!(context.getAttribute("studio_tick_location").orElse(null) instanceof CardGraph.TickLocation location&&graph.schedule().due(context.gameTime(),location)))continue;
            long now=server.getTickCount();
            if(budgetTick!=now){
                budgetTick=now;
                evaluatedThisTick=0;
            }
            if(++evaluatedThisTick>2048){
                if(evaluatedThisTick==2049)trace.addFirst("本 tick 创作规则预算已用完（2048 次），后续规则跳过");
                break;
            }
            String result;
            try {
                var inputs=(com.reality.core.creator.graph.StudioDataInput.Context)context.getAttribute("studio_inputs").orElse(null);
                var writes=engine.plan(graph,holders,manager().getVariableRegistry()::find,inputs);
                engine.apply(writes);
                result="更新 "+writes.size()+" 项";
            }
            catch(RuntimeException e) {
                result="未执行："+e.getMessage();
                long last=lastWarning.getOrDefault(graph.id(),Long.MIN_VALUE/2);
                if(now-last>=100){
                    lastWarning.put(graph.id(),now);
                    RealityMod.LOGGER.warn("Creator graph {} rejected: {}",graph.name(),result);
                }
            }
            trace.addFirst(graph.name()+" · "+context.eventId()+" · "+result);
            while(trace.size()>20) trace.removeLast();
        }
        return true;
    }
}
