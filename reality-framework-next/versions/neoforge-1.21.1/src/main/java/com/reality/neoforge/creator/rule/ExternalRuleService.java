package com.reality.neoforge.creator.rule;
import com.reality.neoforge.creator.player.PlayerRuleRuntime;

import com.reality.common.creator.authoring.ExternalPlayerBehaviorCompiler;
import com.reality.common.creator.authoring.ExternalPlayerInventoryCompiler;
import com.reality.common.creator.authoring.ExternalPlayerObjects;
import com.reality.common.creator.authoring.ExternalPlayerRuleCompiler;
import com.reality.common.creator.authoring.ExternalPlayerViewCompiler;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.effect.CanvasEffectBatch;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.rule.ExternalRuleClockStore;
import com.reality.common.creator.rule.ExternalRuleDelayRuntime;
import com.reality.common.creator.rule.ExternalRuleDelayStore;
import com.reality.common.creator.rule.ExternalRuleEffects;
import com.reality.common.creator.rule.ExternalRuleProgressStore;
import com.reality.common.creator.rule.ExternalRulePublication;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.common.creator.rule.ExternalRuleWaitSchedule;
import com.reality.common.creator.trigger.CanvasChangeOrigins;
import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.common.creator.trigger.CanvasSustainedState;
import com.reality.common.creator.trigger.CanvasTimeBudgetStore;
import com.reality.core.creator.graph.CanvasRandomContext;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasInputKeys;
import com.reality.core.creator.trigger.CanvasObjectChangeWatch;
import com.reality.core.creator.trigger.CanvasRangeTransition;
import com.reality.core.creator.trigger.CanvasTriggerMounts;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.media.MediaPublication;
import com.reality.neoforge.creator.media.PlayerMediaEvents;
import com.reality.neoforge.creator.player.PlayerIdentityLocks;
import com.reality.neoforge.creator.player.PlayerInputEvents;
import com.reality.neoforge.creator.player.PlayerInventoryRules;
import com.reality.neoforge.creator.player.PlayerObjectRuntime;
import com.reality.neoforge.creator.script.ExternalJavaScriptRuntime;
import com.google.gson.*;
import com.reality.core.variable.VariableDomain;
import com.reality.core.holder.VariableHolder;
import com.reality.core.holder.VariableChangeJournal;
import com.reality.core.holder.HolderType;
import com.reality.core.id.VariableId;
import com.reality.core.event.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import com.reality.neoforge.item.blueprint.BlueprintChangeRuntime;
import com.reality.neoforge.item.blueprint.BlueprintPotionChanges;
import com.reality.neoforge.item.blueprint.BlueprintBlockRuntime;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import java.nio.file.Path;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
@EventBusSubscriber(modid="reality")
public final class ExternalRuleService {
    private static MinecraftServer server;
    private static ExternalRuleStore store;
    private static ExternalRuleProgressStore progress;
    private static ExternalRuleDelayRuntime singleDelays;
    private static ExternalRuleTimeBudgets timeBudgets;
    private static ExternalRuleFlowRuntime flows;
    public static List<CanvasBudgetDisplay> budgetDisplays(ServerPlayer viewer){
        var result=new ArrayList<CanvasBudgetDisplay>();
        if(timeBudgets!=null)result.addAll(timeBudgets.displays(viewer));
        if(flows!=null)result.addAll(flows.displays(viewer));
        return List.copyOf(result);
    }
    private static String session="";
    private static long serial;
    private static long playerInputRevision;
    public static long playerInputRevision(){
        return playerInputRevision;
    }
    public static Set<Integer> playerInputKeys(ServerPlayer player){
        var keys=new TreeSet<Integer>();
        for(String event:List.of("key_press","key_release"))for(var rule:index.getOrDefault(event,List.of()))
            if(PlayerIdentityLocks.matches(rule,player))keys.addAll(CanvasInputKeys.of(rule.eventPrograms()));
        return Set.copyOf(keys);
    }
    private static Map<String,List<ExternalRule>> index=Map.of();
    private static long lastDay=Long.MIN_VALUE;
    private static final CanvasEffectEngine ENGINE=new CanvasEffectEngine();
    private static final Map<UUID,Long> warned=new HashMap<>();
    private static final ExternalRuleWaitSchedule waits=new ExternalRuleWaitSchedule();
    private static final Set<UUID> loadedPlayers=new HashSet<>();
    private static Map<UUID,ExternalRule> rulesById=Map.of();
    private static Set<UUID> scriptedRules=Set.of();
    private static final Set<CompletableFuture<JsonObject>> publications=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private record TriggerKey(UUID rule,UUID player){
    }
    private static final Map<TriggerKey,CanvasTriggerMounts.State> triggerStates=new HashMap<>();
    private static final Map<TriggerKey,CanvasRangeTransition.State> combinationRanges=new HashMap<>();
    private static List<ExternalRule> scheduled=List.of();
    private static List<CanvasPlayerView> views=List.of();
    private record Sustained(long generation,CanvasSustainedState state){
    }
    private static List<ExternalRule> sustainedRules=List.of();
    private static final Map<TriggerKey,Sustained> sustained=new HashMap<>();
    private static final Map<UUID,Long> sustainedBlocked=new HashMap<>();
    private record WatchKey(HolderType type,VariableId variable){
    }
    private static Map<WatchKey,List<ExternalRule>> changeIndex=Map.of();
    private static final CanvasChangeQueue changes=new CanvasChangeQueue();
    private static boolean changeHalted;
    public static void start(MinecraftServer current,Path path){
        stop();
        server=current;
        session=UUID.randomUUID().toString();
        try{
            store=new ExternalRuleStore(path);
            progress=new ExternalRuleProgressStore(path);
            try{
                changes.origins(new CanvasChangeOrigins(path));
            }
            catch(Exception e){
                changeHalted=true;
                RealityMod.LOGGER.error("Variable-change lineage ledger preserved; causal listeners disabled",e);
            }
            try{
                singleDelays=new ExternalRuleDelayRuntime(new ExternalRuleDelayStore(path),changes);
            }
            catch(Exception e){
                RealityMod.LOGGER.error("Ordinary rule delay file preserved; single-event delays disabled",e);
            }
            CanvasTimeBudgetStore timingStore=null;
            try{
                timingStore=new CanvasTimeBudgetStore(path);
                timeBudgets=new ExternalRuleTimeBudgets(current,timingStore,ExternalRuleService::warn);
            }
            catch(Exception e){
                RealityMod.LOGGER.error("Rule timing file preserved; timing requirements disabled",e);
            }
            flows=new ExternalRuleFlowRuntime(current,progress,timingStore,changes,new ExternalRuleClockStore(path),ExternalRuleService::warn);
            PlayerRuleRuntime.start(current,path);
            ExternalJavaScriptRuntime.start(current,path);
            reindex(false);
        }
        catch(Exception e){
            RealityMod.LOGGER.error("External rule file preserved; execution disabled",e);
        }
    }
    public static void stop(){
        PlayerInputEvents.reset();
        playerInputRevision++;
        com.reality.neoforge.holder.NativeRuleStatuses.stop();
        PlayerRuleRuntime.stop();
        views=List.of();
        if(flows!=null)try{
            flows.checkpoint();
        }
        catch(IOException error){
            RealityMod.LOGGER.error("Global timer checkpoint failed before service stop; original file retained",error);
        }
        flows=null;
        if(timeBudgets!=null)timeBudgets.stop();
        timeBudgets=null;
        for(var pending:List.copyOf(publications))pending.completeExceptionally(new IllegalStateException("世界已关闭，代码规则未发布"));
        publications.clear();
        ExternalJavaScriptRuntime.stop();
        VariableChangeJournal.listen(null);
        BlueprintChangeRuntime.clear();
        BlueprintPotionChanges.clear();
        com.reality.neoforge.item.blueprint.BlueprintItemSustained.clear();
        BlueprintBlockRuntime.clear();
        com.reality.neoforge.entity.BlueprintEntityEvents.clear();
        changeIndex=Map.of();
        changes.clear();
        changeHalted=false;
        server=null;
        store=null;
        progress=null;
        singleDelays=null;
        serial=0;
        index=Map.of();
        scheduled=List.of();
        triggerStates.clear();
        combinationRanges.clear();
        lastDay=Long.MIN_VALUE;
        warned.clear();
        waits.clear();
        loadedPlayers.clear();
        rulesById=Map.of();
        scriptedRules=Set.of();
        sustainedRules=List.of();
        sustained.clear();
        sustainedBlocked.clear();
    }
    public static void refreshChangeListener(){
        boolean gates=flows!=null&&flows.hasConditionGates();
        VariableChangeJournal.listen(server==null||!gates&&(changeHalted||changeIndex.isEmpty()&&!BlueprintChangeRuntime.active()&&!BlueprintPotionChanges.active()&&!BlueprintBlockRuntime.active()&&!com.reality.neoforge.entity.BlueprintEntityChanges.active())?null:ExternalRuleService::changed);
    }
    public static boolean behaviorServiceActive(MinecraftServer current){
        return server==current&&store!=null;
    }
    public static boolean statusSourceActive(com.reality.core.holder.RuleEffectSource source){
        var content=CreatorWorkbenchService.contentSourceActive(source);
        return content!=null?content:source==null||server==null||store==null||ExternalRuleEffects.active(source,rulesById);
    }
    public static void refreshOwnedEffects(){
        if(server==null)return;
        var mod=RealityMod.getInstance();
        if(mod.getPlayerStateManager()!=null)mod.getPlayerStateManager().retainRuleStatuses(ExternalRuleService::statusSourceActive);
        if(mod.getHolderBridge()!=null)for(var level:server.getAllLevels()){
            var holder=mod.getHolderBridge().ofLevel(level);
            var before=holder.modifiers();
            var after=before.stream().filter(m->statusSourceActive(m.source())).toList();
            if(!before.equals(after))holder.modifiers(after);
        }
        com.reality.neoforge.holder.NativeRuleStatuses.refresh(server,rulesById);
        PlayerMediaEvents.retainSources();
        PlayerRuleRuntime.refreshContentEffects(server);
    }
    public static boolean changeRuntimeAvailable(){
        return server!=null&&store!=null&&!changeHalted;
    }
    public static void failChangeRuntime(RuntimeException error){
        if(!changeHalted)haltChanges(error);
    }
    public static boolean changeVisited(CanvasChangeQueue.Key key){
        return changes.visited(key);
    }
    public static boolean changeSuppressed(CanvasChangeQueue.Key key){
        return changes.suppresses(key);
    }
    public static boolean changeSuppressed(CanvasChangeOrigins.Trace trace,CanvasChangeQueue.Key key){
        return changes.suppresses(trace,key);
    }
    public static void markChanges(Collection<CanvasChangeQueue.Key> keys){
        changes.mark(keys);
    }
    public static void commitChanges(Collection<CanvasChangeQueue.Key> keys,Runnable action){
        changes.commit(keys,action::run);
    }
    public static CanvasChangeOrigins.Trace captureChanges(){
        return changes.capture();
    }
    public static boolean hasChangeContext(){
        return changes.hasContext();
    }
    public static CanvasChangeQueue.Scope resumeChanges(CanvasChangeOrigins.Trace trace){
        if(trace!=null&&!changeRuntimeAvailable())throw new IllegalStateException("数值连锁不可用，原流程保留，不创建新来源");
        return changes.enter(trace);
    }
    private static void reindex(){
        reindex(true);
    }
    static boolean currentFlow(ExternalRuleFlowRuntime owner,ExternalRule rule){
        return flows==owner&&server!=null&&Objects.equals(rulesById.get(rule.id()),rule)&&rule.enabled();
    }
    private static void reindex(boolean persistPruning){
        playerInputRevision++;
        var mod=RealityMod.getInstance();
        if(mod.getPlayerStateManager()!=null)mod.getPlayerStateManager().expireStatuses();
        if(mod.getHolderBridge()!=null&&mod.getHolderBridge().getHolderService().getWorldHolder() instanceof com.reality.core.holder.SimpleVariableHolder world)world.expireModifiers();
        var next=new HashMap<String,List<ExternalRule>>();
        var timed=new ArrayList<ExternalRule>();
        for(var r:store.catalog().rules())if(r.enabled()){
            for(String event:r.listenedEvents())next.computeIfAbsent(event,k->new ArrayList<>()).add(r);
            // Paid waits are scheduled by their private credit runtime, never a second delay queue.
            if(r.flow()==null&&r.budget()==null&&(r.listenedEvents().stream().anyMatch(e->Set.of("tick","day").contains(e))||r.mounts()!=null&&(r.mounts().delayed()||r.mounts().spatialTransition())))timed.add(r);
        }
        index=Map.copyOf(next);
        scheduled=List.copyOf(timed);
        views=store.catalog().views().stream().filter(CanvasPlayerView::enabled).toList();
        PlayerRuleRuntime.refreshInventories(store.catalog().inventories());
        // Publishing or switching a rule cancels its pending delayed effects. Unrelated rules retain their waits.
        var current=new HashMap<UUID,ExternalRule>();
        store.catalog().rules().forEach(r->current.put(r.id(),r));
        rulesById=Map.copyOf(current);
        PlayerRuleRuntime.refreshRuleEffects(rulesById);
        PlayerRuleRuntime.refreshObjects(store.catalog().rules());
        PlayerRuleRuntime.refreshBehaviors(store.catalog().behaviors());
        if(timeBudgets!=null)timeBudgets.refresh(rulesById,server.overworld().getGameTime());
        if(singleDelays!=null)try{
            singleDelays.retainRules(rulesById,persistPruning);
        }
        catch(Exception error){
            RealityMod.LOGGER.warn("Ordinary rule wait cleanup failed; stale generations remain inactive",error);
        }
        if(progress!=null)progress.retainRules(rulesById);
        if(flows!=null)flows.refresh(rulesById,server.overworld().getGameTime());
        var scripted=new HashSet<UUID>();
        for(var rule:current.values())if(!RulePublicationValidation.scripts(rule).isEmpty())scripted.add(rule.id());
        scriptedRules=Set.copyOf(scripted);
        ExternalJavaScriptRuntime.retainRules(current.keySet());
        sustainedRules=store.catalog().rules().stream().filter(r->r.enabled()&&r.event().equals("sustain")).toList();
        sustained.entrySet().removeIf(e->{
                var r=current.get(e.getKey().rule());return r==null||!r.enabled()||r.generation()!=e.getValue().generation();
            }
            );
        sustainedBlocked.entrySet().removeIf(e->{
                var r=current.get(e.getKey());return r==null||r.generation()!=e.getValue();
            }
            );
        var watchers=new HashMap<WatchKey,List<ExternalRule>>();
        for(var r:current.values().stream().sorted(Comparator.comparing(ExternalRule::id)).toList())if(r.enabled()&&r.listenedEvents().contains("change")){
            var keys=new HashSet<WatchKey>();
            var watch=r.flow()==null?new CanvasObjectChangeWatch(r.changeWatch().all(),r.changeWatch().references()):CanvasObjectChangeWatch.union(r.flow().programs().stream().map(CanvasEventProgram::changeWatch).filter(Objects::nonNull).toList());
            if(watch.all()){
                keys.add(new WatchKey(HolderType.WORLD,null));
                if(!r.scope().equals("world"))keys.add(new WatchKey(HolderType.PLAYER,null));
            }
            else for(var ref:watch.references())keys.add(new WatchKey(ref.source()==VariableDomain.WORLD?HolderType.WORLD:HolderType.PLAYER,VariableId.parse(ref.key())));
            for(var key:keys)watchers.computeIfAbsent(key,k->new ArrayList<>()).add(r);
        }
        changeIndex=Map.copyOf(watchers);
        refreshChangeListener();
        triggerStates.keySet().removeIf(k->!current.containsKey(k.rule())||!current.get(k.rule()).enabled());
        combinationRanges.clear();
        // Publication/re-enable establishes a fresh spatial baseline, not a crossing.
        for(var player:server.getPlayerList().getPlayers())syncWaits(player.getUUID());
        // Hot close is an explicit revocation, unlike a condition that merely stops renewal.
        refreshOwnedEffects();
    }
    public static JsonObject publish(ServerPlayer actor,JsonObject state,String board)throws Exception{
        if(!actor.hasPermissions(2)||server!=actor.getServer()||store==null)throw new IllegalStateException("没有创作权限或规则目录未就绪");
        if(ExternalPlayerInventoryCompiler.applies(state,board)){
            var result=ExternalPlayerInventoryCompiler.compile(state,board);
            var manager=RealityMod.getInstance().getPlayerStateManager();
            manager.publishDefinitions(result.definitions());
            store.save(result.inventory());
            reindex();
            com.reality.neoforge.network.NeoForgeNetworkHandler.broadcastDefinitions(manager.getVariableRegistry().all());
            var response=new JsonObject();
            response.addProperty("id",result.inventory().id().toString());
            response.addProperty("kind","rule");
            response.addProperty("message","背包切换规则已发布并"+(result.inventory().enabled()?"启用":"停用")+"："+result.inventory().name());
            return response;
        }
        if(ExternalPlayerObjects.applies(state,board)||ExternalPlayerViewCompiler.applies(state,board)||ExternalPlayerBehaviorCompiler.applies(state,board)){
            var compiled=ExternalPlayerRuleCompiler.compile(state,board);
            if(compiled.rule()!=null){
                var result=RulePublicationValidation.validateRule(new ExternalRuleCompiler.Result(compiled.rule(),compiled.definitions()));
                if(!RulePublicationValidation.scripts(result.rule()).isEmpty())throw new IllegalArgumentException("代码规则需要异步语法校验");
                RuleAssetPublication.commit(actor,server,store,compiled.assets(),compiled.rule().id());
                return commitRule(actor,result,compiled.view(),compiled.behavior());
            }
            UUID id=compiled.view()!=null?compiled.view().id():compiled.behavior().id();
            boolean enabled=compiled.view()!=null?compiled.view().enabled():compiled.behavior().enabled();
            RuleAssetPublication.commit(actor,server,store,compiled.assets(),id);
            var manager=RealityMod.getInstance().getPlayerStateManager();
            manager.publishDefinitions(compiled.definitions());
            store.save(null,compiled.view(),compiled.behavior());
            reindex();
            com.reality.neoforge.network.NeoForgeNetworkHandler.broadcastDefinitions(manager.getVariableRegistry().all());
            var response=new JsonObject();
            response.addProperty("id",id.toString());
            response.addProperty("kind","rule");
            response.addProperty("message","玩家规则的全部分支已发布并"+(enabled?"启用":"停用"));
            return response;
        }
        var result=RulePublicationValidation.compileRule(state,board);
        if(!RulePublicationValidation.scripts(result.rule()).isEmpty())throw new IllegalArgumentException("JavaScript 规则需要服务端异步语法校验，请使用外部编辑器发布");
        return commitRule(actor,result);
    }
    public static boolean applied(String board){
        String id="external:"+ExternalRulePublication.identity(board);
        return rows().asList().stream().anyMatch(r->r.getAsJsonObject().get("id").getAsString().equals(id));
    }
    public static JsonObject withdraw(ServerPlayer actor,String board)throws IOException{
        if(!actor.hasPermissions(2)||server!=actor.getServer()||store==null)throw new IllegalStateException("没有创作权限或规则目录未就绪");
        var id=ExternalRulePublication.identity(board);
        store.remove(id);
        reindex();
        var result=new JsonObject();
        result.addProperty("id",id.toString());
        result.addProperty("kind","rule");
        result.addProperty("message","已撤销应用；规则及持续效果已卸载，草稿保留，已完成的数值修改不回退");
        return result;
    }

    public static void haltFlow(ExternalRule rule,RuntimeException error){
        try{
            var current=rulesById.get(rule.id());
            if(current!=null&&current.generation()==rule.generation()){
                saveEnabled(current,false);
                reindex();
            }
        }
        catch(Exception save){
            error.addSuppressed(save);
        }
        RealityMod.LOGGER.error("Global flow {} had an uncertain native rollback and is halted; inspect before re-enabling. If saving the disable failed, repair before restarting.",rule.name(),error);
    }
    private static void saveEnabled(ExternalRule rule,boolean enabled)throws IOException{
        var view=store.catalog().views().stream().filter(v->v.id().equals(rule.id())).findFirst().orElse(null);
        var behavior=store.catalog().behaviors().stream().filter(b->b.id().equals(rule.id())).findFirst().orElse(null);
        store.save(rule.enabled(enabled),view==null?null:view.enabled(enabled),behavior==null?null:behavior.enabled(enabled));
    }
    private static JsonObject commitRule(ServerPlayer actor,ExternalRuleCompiler.Result result)throws Exception{
        return commitRule(actor,result,null);
    }
    private static JsonObject commitRule(ServerPlayer actor,ExternalRuleCompiler.Result result,CanvasPlayerView view)throws Exception{
        return commitRule(actor,result,view,null);
    }
    private static JsonObject commitRule(ServerPlayer actor,ExternalRuleCompiler.Result result,CanvasPlayerView view,com.reality.core.creator.player.CanvasPlayerBehavior behavior)throws Exception{
        MediaPublication.publish(actor,result.rule().eventPrograms());
        if(!actor.hasPermissions(2)||server!=actor.getServer()||store==null)throw new IllegalStateException("创作权限或当前世界已变化，未发布");
        requireDisplayStore(result.rule());
        if(ExternalRuleDelayRuntime.supports(result.rule())&&singleDelays==null)throw new IllegalStateException("普通规则延迟存储未就绪，原文件已保留；请先检查服务端日志，未发布规则");
        if((result.rule().budget()!=null||result.rule().flow()!=null&&!result.rule().flow().budgets().isEmpty())&&timeBudgets==null)throw new IllegalStateException("规则计时储量存储未就绪，原件保留；请先检查服务端日志");
        var manager=RealityMod.getInstance().getPlayerStateManager();
        manager.publishDefinitions(result.definitions());
        store.save(result.rule(),view,behavior);
        triggerStates.keySet().removeIf(k->k.rule().equals(result.rule().id()));
        reindex();
        com.reality.neoforge.network.NeoForgeNetworkHandler.broadcastDefinitions(manager.getVariableRegistry().all());
        var response=new JsonObject();
        response.addProperty("id",result.rule().id().toString());
        response.addProperty("kind","rule");
        response.addProperty("message","规则已发布并"+(result.rule().enabled()?"启用":"停用")+"："+result.rule().name());
        return response;
    }
    private static void requireDisplayStore(ExternalRule rule){
        if(!PlayerRuleRuntime.behaviorsReady()&&rule.eventPrograms().stream().flatMap(p->p.nodes().stream()).anyMatch(n->n.effect()!=null&&n.effect().behaviorAction()!=null))throw new IllegalStateException("定时行为存储未就绪，未发布或启用；原文件保留，请检查服务端日志");
        if(!PlayerRuleRuntime.displaysReady()&&rule.eventPrograms().stream().flatMap(p->p.nodes().stream()).anyMatch(n->n.effect()!=null&&n.effect().displayAction()!=null))throw new IllegalStateException("事件显示存储未就绪，未发布或启用；原文件保留，请检查服务端日志");
    }
    /** Parses real JS outside the game thread; the exact draft/authority is checked again before replacing a rule. */
    public static CompletableFuture<JsonObject> uploadAsync(ServerPlayer actor,JsonObject state,String board,BooleanSupplier draftStillCurrent){
        return uploadAsync(actor,state,board,draftStillCurrent,null);
    }
    public static CompletableFuture<JsonObject> uploadAsync(ServerPlayer actor,JsonObject state,String board,BooleanSupplier draftStillCurrent,Boolean boardEnabled){
        if(store==null)return CompletableFuture.failedFuture(new IllegalStateException("游戏规则未就绪"));
        try{
            var prepared=ExternalRulePublication.prepareUpload(state,board,store.catalog());
            if(boardEnabled!=null)for(var raw:prepared.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards")){
                var part=raw.getAsJsonObject();if(board.equals(part.get("id").getAsString()))part.addProperty("enabled",boardEnabled);
            }
            return publishAsync(actor,prepared,board,draftStillCurrent).thenApply(receipt->{
                    var result=receipt.deepCopy();String id="external:"+receipt.get("id").getAsString();
                    var live=rows().asList().stream().map(JsonElement::getAsJsonObject).filter(r->r.get("id").getAsString().equals(id)).findFirst().orElseThrow();
                    boolean enabled=live.get("enabled").getAsBoolean();result.addProperty("enabled",enabled);
                    result.addProperty("message","已应用到游戏："+live.get("name").getAsString()+"。"+(enabled?"规则保持运行；本次更新已经应用。":"规则当前已关闭；点击“启动规则”即可热启动，无需再次应用。"));return result;
                }
                );
        }
        catch(RuntimeException error){
            return CompletableFuture.failedFuture(error);
        }
    }
    public static CompletableFuture<JsonObject> publishAsync(ServerPlayer actor,JsonObject state,String board,BooleanSupplier draftStillCurrent){
        try{
            if(!actor.hasPermissions(2)||server!=actor.getServer()||store==null||!draftStillCurrent.getAsBoolean())throw new IllegalStateException("草稿、创作权限或当前世界已变化，未发布");
            if(ExternalPlayerInventoryCompiler.applies(state,board))return CompletableFuture.completedFuture(publish(actor,state,board));
            var mixed=(ExternalPlayerObjects.applies(state,board)||ExternalPlayerViewCompiler.applies(state,board)||ExternalPlayerBehaviorCompiler.applies(state,board))?ExternalPlayerRuleCompiler.compile(state,board):null;
            if(mixed!=null&&mixed.rule()==null)return CompletableFuture.completedFuture(publish(actor,state,board));
            var view=mixed==null?null:mixed.view();
            var compiled=mixed==null?RulePublicationValidation.compileRule(state,board):RulePublicationValidation.validateRule(new ExternalRuleCompiler.Result(mixed.rule(),mixed.definitions()));
            var scripts=RulePublicationValidation.scripts(compiled.rule());
            if(scripts.isEmpty()){
                RuleAssetPublication.commit(actor,server,store,mixed==null?null:mixed.assets(),compiled.rule().id());
                return CompletableFuture.completedFuture(commitRule(actor,compiled,view,mixed==null?null:mixed.behavior()));
            }
            var acceptedServer=server;
            var acceptedStore=store;
            long acceptedRevision=store.catalog().revision();
            var completion=new CompletableFuture<JsonObject>();
            publications.add(completion);
            completion.whenComplete((value,error)->publications.remove(completion));
            CompletableFuture<Void> validation;
            try{
                validation=ExternalJavaScriptRuntime.validate(scripts);
            }
            catch(Exception error){
                completion.completeExceptionally(error);
                return completion;
            }
            validation.whenComplete((ignored,failure)->{
                    if(completion.isDone())return;
                    if(failure!=null){
                        completion.completeExceptionally(failure);return;
                    }
                    try{
                        acceptedServer.execute(()->{
                            try{
                                if(completion.isDone())return;
                                if(server!=acceptedServer||store!=acceptedStore||store.catalog().revision()!=acceptedRevision||acceptedServer.getPlayerList().getPlayer(actor.getUUID())!=actor||!draftStillCurrent.getAsBoolean())throw new IllegalStateException("检查期间草稿、规则或登录会话已变化；保留原规则，请检查后重新发布");
                                RuleAssetPublication.commit(actor,server,store,mixed==null?null:mixed.assets(),compiled.rule().id());completion.complete(commitRule(actor,compiled,view,mixed==null?null:mixed.behavior()));
                            }
                            catch(Exception error){
                                completion.completeExceptionally(error);
                            }
                        }
                        );
                    }
                    catch(Exception error){
                        completion.completeExceptionally(error);
                    }
                }
                );
            return completion;
        }
        catch(Exception error){
            return CompletableFuture.failedFuture(error);
        }
    }
    public static long revision(){
        return store==null?0:store.catalog().revision();
    }
    public static List<CanvasPlayerView> playerViews(){
        return store==null?List.of():views;
    }
    public static JsonArray rows(){
        return com.reality.common.creator.rule.ExternalRuleCatalog.rows(store==null?null:store.catalog());
    }
    public static boolean owns(String identity){
        return com.reality.common.creator.rule.ExternalRuleCatalog.owns(store==null?null:store.catalog(),identity);
    }
    public static String setEnabled(String identity,boolean enabled)throws Exception{
        if(store==null)throw new IllegalStateException("规则未就绪");
        var selection=com.reality.common.creator.rule.ExternalRuleCatalog.select(store.catalog(),identity);
        var matches=selection.rules();
        var views=selection.views();
        var behaviors=selection.behaviors();
        var inventories=selection.inventories();
        if(!inventories.isEmpty()){
            var inventory=inventories.getFirst();
            if(inventory.enabled()!=enabled){
                store.save(inventory.enabled(enabled));
                reindex();
            }
            return (enabled?"已启用":"已停用")+inventory.name();
        }
        if(matches.isEmpty()){
            var view=views.isEmpty()?null:views.getFirst();
            var behavior=behaviors.isEmpty()?null:behaviors.getFirst();
            if(view!=null&&view.enabled()!=enabled||behavior!=null&&behavior.enabled()!=enabled){
                store.save(null,view==null?null:view.enabled(enabled),behavior==null?null:behavior.enabled(enabled));
                reindex();
            }
            return (enabled?"已启用":"已停用")+(view!=null?view.name():behavior.name());
        }
        var rule=matches.getFirst();
        if(enabled)requireDisplayStore(rule);
        if(enabled&&(rule.budget()!=null||rule.flow()!=null&&!rule.flow().budgets().isEmpty())&&timeBudgets==null)throw new IllegalStateException("规则计时储量存储未就绪，不能启用");
        if(enabled&&ExternalRuleDelayRuntime.supports(rule)&&singleDelays==null)throw new IllegalStateException("普通规则延迟存储未就绪，不能启用；请检查服务端日志");
        if(rule.enabled()!=enabled){
            saveEnabled(rule,enabled);
            reindex();
        }
        return (enabled?"已启用":"已停用")+rule.name();
    }
    /** Board switches retain the same readiness checks as individual switches, but persist only once. */
    public static void setEnabled(Map<UUID,Boolean> changes)throws IOException{
        if(store==null)throw new IllegalStateException("规则未就绪");
        for(var change:changes.entrySet()){
            var selection=com.reality.common.creator.rule.ExternalRuleCatalog.select(store.catalog(),"external:"+change.getKey());
            if(change.getValue())for(var rule:selection.rules()){
                requireDisplayStore(rule);
                if((rule.budget()!=null||rule.flow()!=null&&!rule.flow().budgets().isEmpty())&&timeBudgets==null)throw new IllegalStateException("规则计时储量存储未就绪，不能启用");
                if(ExternalRuleDelayRuntime.supports(rule)&&singleDelays==null)throw new IllegalStateException("普通规则延迟存储未就绪，不能启用");
            }
        }
        long before=store.catalog().revision();store.setEnabled(changes);if(before!=store.catalog().revision())reindex();
    }
    public static void dispatch(String event,ServerPlayer player,String dimension){
        dispatch(event,player,dimension,session+":"+(++serial));
    }
    private static void dispatch(String event,ServerPlayer player,String dimension,String token){
        if(server==null||player!=null&&player.getServer()!=server)return;
        for(var rule:index.getOrDefault(event,List.of()))if(PlayerIdentityLocks.matches(rule,player)&&(rule.dimension().equals("*")||rule.dimension().equals(dimension))){
            if(rule.flow()!=null){
                if(flows!=null)flows.accept(rule,player,event,dimension,token,server.overworld().getGameTime());
            }
            else if(rule.budget()!=null){
                if(timeBudgets!=null)timeBudgets.accept(rule,player,event,token,server.overworld().getGameTime());
            }
            else if(rule.combination()!=null)combine(rule,player,event,token,server.overworld().getGameTime());
            else if(accept(rule,player,true,server.overworld().getGameTime()))execute(rule,player);
        }
    }
    private static void combine(ExternalRule rule,ServerPlayer player,String event,String token,long now){
        if(player==null||progress==null||!PlayerIdentityLocks.matches(rule,player))return;
        if(rule.mounts()!=null&&!rule.mounts().acceptsTime(player.level().getDayTime()))return;
        try{
            var previous=progress.entry(rule,player.getUUID());
            if(previous!=null&&previous.status().equals("WAITING"))return;
            var program=rule.program().events().getFirst();
            var input=new BlueprintContext(ItemStack.EMPTY,player.level(),player,program.references());
            Integer priority=program.triggerPriority(input);
            if(priority==null)return;
            var range=rule.mounts()==null?null:rule.mounts().range();
            Boolean inside=range!=null&&range.enabled()?range.region().contains(input):null;
            if(range!=null&&range.enabled()&&range.mode().equals("inside")&&!Boolean.TRUE.equals(inside))return;
            progress.accept(rule,player.getUUID(),ExternalRule.eventType(event),now,token,priority,range!=null&&range.mode().equals("events")?inside:null,()->{
                    var mod=RealityMod.getInstance();var holders=new EnumMap<VariableDomain,VariableHolder>(VariableDomain.class);
                    holders.put(VariableDomain.PLAYER,mod.getHolderBridge().ofPlayer(player));holders.put(VariableDomain.WORLD,mod.getHolderBridge().ofLevel(server.overworld()));
                    ENGINE.apply(ExternalRuleEffects.plan(rule,program.evaluate(input),holders,mod.getPlayerStateManager().getVariableRegistry()::find));
                }
                );
            if(rule.mounts()!=null&&rule.mounts().delayed())syncWaits(player.getUUID());
        }
        catch(Exception error){
            warn(rule,error);
        }
    }
    private static void syncWaits(UUID player){
        if(progress==null)return;
        try{
            waits.sync(progress.read(player),rulesById,server.overworld().getGameTime());
            loadedPlayers.add(player);
        }
        catch(Exception error){
            waits.forget(player);
            loadedPlayers.add(player);
            RealityMod.LOGGER.warn("Rule waits for player {} unavailable; original file retained: {}",player,error.getMessage());
        }
    }
    private static void tickWaits(long now){
        var online=new HashSet<UUID>();
        for(var player:server.getPlayerList().getPlayers()){
            online.add(player.getUUID());
            if(!loadedPlayers.contains(player.getUUID()))syncWaits(player.getUUID());
        }
        for(var player:List.copyOf(loadedPlayers))if(!online.contains(player)){
            waits.forget(player);
            loadedPlayers.remove(player);
            progress.forgetPlayer(player);
        }
        if(now<waits.nextWake())return;
        for(var task:waits.poll(now,32)){
            var key=task.key();
            var rule=rulesById.get(key.rule());
            var saved=task.progress();
            if(rule==null||!rule.enabled()||rule.generation()!=saved.generation()){
                waits.discard(key);
                continue;
            }
            var player=server.getPlayerList().getPlayer(key.player());
            if(player==null){
                waits.forget(key.player());
                continue;
            }
            if(!PlayerIdentityLocks.matches(rule,player)){
                waits.discard(key);
                continue;
            }
            try{
                if(!saved.equals(progress.entry(rule,key.player()))){
                    syncWaits(key.player());
                    continue;
                }
                var program=rule.program().events().getFirst();
                var input=new BlueprintContext(ItemStack.EMPTY,player.level(),player,now>=saved.pending().due()?program.references():List.of());
                if(task.watchRange()){
                    Boolean inside=rule.mounts().range().region().contains(input);
                    if(inside==null){
                        waits.retry(key,now+20);
                        continue;
                    }
                    if(inside!=(saved.pending().rangeInside()==null?true:saved.pending().rangeInside())){
                        progress.cancel(rule,key.player(),saved);
                        syncWaits(key.player());
                        continue;
                    }
                }
                if(now<saved.pending().due())continue;
                var mod=RealityMod.getInstance();
                var holders=new EnumMap<VariableDomain,VariableHolder>(VariableDomain.class);
                holders.put(VariableDomain.PLAYER,mod.getHolderBridge().ofPlayer(player));
                holders.put(VariableDomain.WORLD,mod.getHolderBridge().ofLevel(server.overworld()));
                // Do not recheck accepted prefix at maturity. Only checks AFTER the trigger
                // use current values; the original player and incoming priority are retained.
                var plan=ExternalRuleEffects.plan(rule,program.evaluateFromTrigger(input,saved.pending().priority()),holders,mod.getPlayerStateManager().getVariableRegistry()::find);
                progress.finish(rule,key.player(),saved,()->ENGINE.apply(plan));
                syncWaits(key.player());
            }
            catch(Exception error){
                warn(rule,error);
                syncWaits(key.player());
                waits.retry(key,now+20);
            }
        }
    }
    private static void warn(ExternalRule rule,Exception error){
        if(error instanceof ExternalRuleProgressStore.UncertainFlowException){
            RealityMod.LOGGER.error("Global flow {} ({}) stopped: {}",rule.name(),rule.id(),error.getMessage(),error);
            return;
        }
        if(error instanceof ExternalRuleTimeBudgets.UncertainWaitException){
            RealityMod.LOGGER.error("Paid rule wait {} ({}) stopped: {}",rule.name(),rule.id(),error.getMessage(),error);
            return;
        }
        if(error instanceof ExternalRuleDelayRuntime.UncertainWaitException){
            RealityMod.LOGGER.error("Ordinary rule delay {} ({}) stopped: {}",rule.name(),rule.id(),error.getMessage(),error);
            return;
        }
        if(error instanceof ExternalRuleProgressStore.UncertainClockException){
            // This one-shot diagnostic may be the ONLY durable warning when saving its
            // stop marker failed; never suppress it behind a recent ordinary rejection.
            RealityMod.LOGGER.error("External clock rule {} ({}) stopped: {}",rule.name(),rule.id(),error.getMessage(),error);
            return;
        }
        long now=server.getTickCount();
        if(now-warned.getOrDefault(rule.id(),Long.MIN_VALUE/2)>=100){
            warned.put(rule.id(),now);
            RealityMod.LOGGER.warn("External rule {} rejected ({}): {}",rule.name(),error.getClass().getSimpleName(),error.getMessage());
        }
    }
    private static void haltChanges(Exception error){
        changeHalted=true;
        changes.clear();
        refreshChangeListener();
        RealityMod.LOGGER.error("数值改变监听在本次会话已停止；已提交数值保留，未重播剩余任务。请核对规则与日志，修正后重启。",error);
    }
    /** Holder callbacks capture required inputs and enqueue; no graph or recursive mutation inside a setter. */
    private static void changed(List<VariableChangeJournal.Change> batch){
        if(server==null)return;
        if(flows!=null)flows.conditionsChanged(batch);
        if(changeHalted)return;
        try{
            var tasks=new LinkedHashMap<CanvasChangeQueue.Key,CanvasChangeQueue.Task>();
            var changedFlows=new LinkedHashSet<ExternalRule>();
            for(var change:batch){
                var key=change.key();
                var rules=new LinkedHashSet<>(changeIndex.getOrDefault(new WatchKey(key.type(),null),List.of()));
                rules.addAll(changeIndex.getOrDefault(new WatchKey(key.type(),key.variable()),List.of()));
                for(var rule:rules){
                    if(rule.flow()!=null){
                        changedFlows.add(rule);
                        continue;
                    }
                    if(rule.scope().equals("world")){
                        enqueueChange(tasks,rule,null);
                        continue;
                    }
                    if(key.type()==HolderType.PLAYER){
                        var player=server.getPlayerList().getPlayer(UUID.fromString(key.holder()));
                        if(player!=null)enqueueChange(tasks,rule,player.getUUID());
                    }
                    else if(key.type()==HolderType.WORLD)for(var player:server.getPlayerList().getPlayers())enqueueChange(tasks,rule,player.getUUID());
                }
            }
            if(flows!=null)for(var rule:changedFlows)flows.append(rule,batch,tasks);
            BlueprintChangeRuntime.append(batch,tasks);
            BlueprintPotionChanges.append(batch,tasks);
            BlueprintBlockRuntime.append(batch,tasks);
            com.reality.neoforge.entity.BlueprintEntityChanges.append(batch,tasks);
            // A JS output can enqueue a change, whose later native effect raises another JS
            // event. Keep its original bounded lineage across this tick/queue boundary.
            changes.submit(tasks.values().stream().map(task->new CanvasChangeQueue.Task(task.key(),ExternalJavaScriptRuntime.preserveCausalStep(task.action()))).toList());
        }
        catch(RuntimeException error){
            haltChanges(error);
        }
    }
    private static void enqueueChange(Map<CanvasChangeQueue.Key,CanvasChangeQueue.Task> tasks,ExternalRule rule,UUID player){
        var key=new CanvasChangeQueue.Key(rule.id(),player==null?"world":player.toString());
        if(tasks.containsKey(key)||changes.suppresses(key))return;
        var actor=player==null?null:server.getPlayerList().getPlayer(player);
        if(!PlayerIdentityLocks.matches(rule,actor))return;
        var level=actor==null?server.overworld():actor.level();
        // Capture the actual change's clock. Queue drain must not replay a closed-window
        // change on opening or reject an accepted change merely because the clock advanced.
        if(rule.mounts()!=null&&!rule.mounts().acceptsTime(level.getDayTime()))return;
        var input=new BlueprintContext(ItemStack.EMPTY,level,actor,rule.program().events().getFirst().references());
        if(actor!=null)input.withPosition("actor",actor);
        String dimension=level.dimension().location().toString();
        tasks.put(key,new CanvasChangeQueue.Task(key,()->executeChange(rule,player,input,dimension)));
    }
    private static boolean executeChange(ExternalRule accepted,UUID playerId,BlueprintContext input,String dimension){
        var rule=rulesById.get(accepted.id());
        if(changeHalted||rule==null||!rule.enabled()||rule.generation()!=accepted.generation())return false;
        var player=playerId==null?null:server.getPlayerList().getPlayer(playerId);
        if(playerId!=null&&player==null||!PlayerIdentityLocks.matches(rule,player))return false;
        if(!rule.dimension().equals("*")&&!rule.dimension().equals(dimension))return false;
        try{
            var program=rule.program().events().getFirst();
            var range=rule.mounts()==null?null:rule.mounts().range();
            if(range!=null&&range.enabled()&&!Boolean.TRUE.equals(range.region().contains(input)))return false;
            if(ExternalRuleDelayRuntime.supports(rule)){
                if(singleDelays==null)throw new IllegalStateException("数值变化延迟存储不可用");
                if(singleDelays.pending(rule,playerId))return false;
                Integer priority=program.triggerPriority(input);
                if(priority==null)return false;
                long now=server.overworld().getGameTime(),day=(player==null?server.overworld():player.level()).getDayTime();
                singleDelays.accept(rule,playerId,true,now,day,()->true,()->range!=null&&range.enabled()?range.region().contains(input):null,()->priority);
                return singleDelays.pending(rule,playerId);
            }
            var effects=program.evaluate(input);
            if(effects.isEmpty())return false;
            var mod=RealityMod.getInstance();
            var holders=new EnumMap<VariableDomain,VariableHolder>(VariableDomain.class);
            holders.put(VariableDomain.WORLD,mod.getHolderBridge().ofLevel(server.overworld()));
            if(player!=null)holders.put(VariableDomain.PLAYER,mod.getHolderBridge().ofPlayer(player));
            ENGINE.apply(ExternalRuleEffects.plan(rule,effects,holders,mod.getPlayerStateManager().getVariableRegistry()::find));
            return true;
        }
        catch(Exception error){
            if(error.getSuppressed().length>0)haltChanges(error);
            else warn(rule,error);
            return true;
        }
    }
    private static void tickChanges(){
        BlueprintChangeRuntime.prune(server.overworld().getGameTime(),false);
        if(server.overworld().getGameTime()%20==0)BlueprintPotionChanges.prune();
        if(changeIndex.isEmpty()&&!BlueprintChangeRuntime.active()&&!BlueprintPotionChanges.active()&&!BlueprintBlockRuntime.active()&&!com.reality.neoforge.entity.BlueprintEntityChanges.active()||changeHalted)return;
        var world=RealityMod.getInstance().getHolderBridge().getHolderService().getWorldHolder();
        if(world instanceof com.reality.core.holder.SimpleVariableHolder simple)simple.expireModifiers();
        try{
            changes.drain(256);
        }
        catch(RuntimeException error){
            haltChanges(error);
        }
    }
    private static boolean accept(ExternalRule rule,ServerPlayer player,boolean source,long now){
        if(!PlayerIdentityLocks.matches(rule,player))return false;
        if(ExternalRuleDelayRuntime.supports(rule)){
            if(singleDelays==null||!currentSingleDelay(rule))return false;
            try{
                var level=player==null?server.overworld():player.level();
                var program=rule.program().events().getFirst();
                var range=rule.mounts().range();
                return singleDelays.accept(rule,player==null?null:player.getUUID(),source,now,level.getDayTime(),
                    ()->program.reachesTrigger(new BlueprintContext(ItemStack.EMPTY,level,player,program.references())),
                    ()->range!=null&&range.enabled()?range.region().contains(new BlueprintContext(ItemStack.EMPTY,level,player,List.of())):null);
            }
            catch(Exception error){
                warn(rule,error);
                return false;
            }
        }
        if(rule.mounts()==null)return source;
        var key=new TriggerKey(rule.id(),player==null?null:player.getUUID());
        var previous=triggerStates.get(key);
        long worldDayTime=(player==null?server.overworld():player.level()).getDayTime();
        boolean periodicWindow=rule.singlePeriodicWindow();
        // Window and duplicate clock pulses need no holder capture, range read or graph traversal.
        if(periodicWindow&&(!source||!rule.singlePeriodicWindowDue(now)||!rule.mounts().acceptsTime(worldDayTime)
            ||previous!=null&&previous.time()<=now&&Long.valueOf(now).equals(previous.last())))return false;
        // Event-only delayed rules without a waiting effect need no per-tick snapshots.
        if(!source&&!rule.mounts().spatialTransition()&&(previous==null||previous.due()==null))return false;
        // Always sample movement, even while a numerical prefix is false. Changing a value
        // while already inside must not manufacture a new entry from an obsolete baseline.
        boolean prefix=previous!=null&&previous.due()!=null||rule.program().events().getFirst().reachesTrigger(new BlueprintContext(ItemStack.EMPTY,player==null?server.overworld():player.level(),player,rule.program().events().getFirst().references()));
        var range=rule.mounts().range();
        Boolean inside=range!=null&&range.enabled()?range.region().contains(new BlueprintContext(ItemStack.EMPTY,player==null?server.overworld():player.level(),player,List.of())):null;
        var step=periodicWindow?rule.mounts().stepPeriodic(source&&prefix,inside,now,worldDayTime,rule.ticks(),previous)
        :rule.mounts().step(source&&prefix,inside,now,worldDayTime,previous);
        triggerStates.put(key,step.next());
        return step.fire();
    }
    private static void execute(ExternalRule rule,ServerPlayer player){
        if(!PlayerIdentityLocks.matches(rule,player))return;
        if(rule.scheduledJavaScript()){
            executeMany(rule,Collections.singletonList(player));
            return;
        }
        if(scriptedRules.contains(rule.id())){
            try{
                if(player==null||!rule.scope().equals("event"))throw new IllegalArgumentException("代码事件缺少真实发起者");
                // Script permissions are snapshotted separately by the JS runtime. Conditions
                // need only their declared references, not copies of every player/world value.
                var input=new BlueprintContext(ItemStack.EMPTY,player.level(),player,rule.program().events().getFirst().references());
                var effects=new ArrayList<CanvasEventProgram.Effect>();
                var calls=new ArrayList<CanvasEventProgram.ScriptCall>();
                var random=new com.reality.core.creator.graph.CanvasRandomContext.Batch().wrap(input);
                for(var program:rule.program().events()){
                    var plan=program.evaluatePlan(random);
                    effects.addAll(plan.effects());
                    calls.addAll(plan.scripts());
                }
                var acceptedServer=server;
                var acceptedStore=store;
                ExternalJavaScriptRuntime.execute(rule,player,new CanvasEventProgram.Evaluation(effects,calls),input,()->server==acceptedServer&&store==acceptedStore&&Objects.equals(rulesById.get(rule.id()),rule)&&rule.enabled());
            }
            catch(RuntimeException error){
                warn(rule,error);
            }
            return;
        }
        executeMany(rule,java.util.Collections.singletonList(player));
    }
    private static void executeMany(ExternalRule rule,List<ServerPlayer> players){
        try{
            if(rule.scheduledJavaScript()){
                var acceptedServer=server;
                var acceptedStore=store;
                ExternalJavaScriptRuntime.executeScheduled(rule,players,()->server==acceptedServer&&store==acceptedStore&&Objects.equals(rulesById.get(rule.id()),rule)&&rule.enabled());
                return;
            }
            if(ExternalRuleDelayRuntime.supports(rule)){
                if(singleDelays==null||!currentSingleDelay(rule))return;
                var identities=new ArrayList<UUID>();
                for(var player:players)identities.add(player==null?null:player.getUUID());
                // One durable marker for the whole original batch; do not split world writes per player.
                singleDelays.finish(rule,identities,server.overworld().getGameTime(),()->applyMany(rule,players));
            }
            else applyMany(rule,players);
        }
        catch(Exception error){
            warn(rule,error);
        }
    }
    private static boolean currentSingleDelay(ExternalRule rule){
        var current=rulesById.get(rule.id());
        return current!=null&&current.enabled()&&current.generation()==rule.generation()&&ExternalRuleDelayRuntime.supports(current);
    }
    /** Failures must reach the durable wrapper; swallowing them here would mark uncertain effects complete. */
    private static void applyMany(ExternalRule rule,List<ServerPlayer> players){
        var batches=new ArrayList<List<CanvasEffectEngine.Write>>();
        for(var player:players){
            if(!PlayerIdentityLocks.matches(rule,player))continue;
            var mod=RealityMod.getInstance();
            var bridge=mod.getHolderBridge();
            var holders=new EnumMap<VariableDomain,VariableHolder>(VariableDomain.class);
            holders.put(VariableDomain.WORLD,bridge.ofLevel(server.overworld()));
            if(player!=null)holders.put(VariableDomain.PLAYER,bridge.ofPlayer(player));
            var context=new BlueprintContext(ItemStack.EMPTY,player==null?server.overworld():player.level(),player);
            var priority=singleDelays!=null&&ExternalRuleDelayRuntime.supports(rule)?singleDelays.priority(rule,player==null?null:player.getUUID()):null;
            var planned=priority==null?ENGINE.planForSubjects(rule.program(),rule.program().canvas().nodes().getFirst().id(),EventType.ON_EAT_COMPLETE,context,ExternalRuleEffects.holders(rule,CanvasEffectEngine.legacy(holders)),mod.getPlayerStateManager().getVariableRegistry()::find,p->p.delay()==null&&p.transition()==null&&p.timeWindow()==null&&p.actionInterval()==null&&(p.combination()==null||!p.combination().persistent())):ExternalRuleEffects.plan(rule,rule.program().events().getFirst().evaluateFromTrigger(context,priority),holders,mod.getPlayerStateManager().getVariableRegistry()::find);
            batches.add(planned);
        }
        ENGINE.apply(CanvasEffectBatch.merge(batches));
    }
    private static void sustain(long now){
        if(sustainedRules.isEmpty())return;
        for(var rule:sustainedRules)for(var player:server.getPlayerList().getPlayers()){
            if(sustainedBlocked.containsKey(rule.id())||!PlayerIdentityLocks.matches(rule,player))continue;
            var key=new TriggerKey(rule.id(),player.getUUID());
            var runtime=sustained.computeIfAbsent(key,k->new Sustained(rule.generation(),new CanvasSustainedState(rule.program().events().getFirst()))).state();
            try{
                if(rule.mounts()!=null&&!rule.mounts().acceptsTime(player.level().getDayTime())){
                    runtime.sample(null,false,now);
                    continue;
                }
                var input=new BlueprintContext(ItemStack.EMPTY,player.level(),player,runtime.references());
                var range=rule.mounts()==null?null:rule.mounts().range();
                boolean allowed=(rule.dimension().equals("*")||rule.dimension().equals(player.level().dimension().location().toString()))&&(range==null||!range.enabled()||Boolean.TRUE.equals(range.region().contains(input)));
                var effects=runtime.sample(input,allowed,now);
                if(effects.isEmpty())continue;
                for(var e:effects)if(e.nativeStatus()!=null&&com.reality.neoforge.holder.NativeStatusEffects.validate(e.nativeStatus()).value().isInstantenous())throw new IllegalArgumentException("瞬时效果不能自动续期，请使用明确事件或间隔 tick");
                var mod=RealityMod.getInstance();
                ENGINE.apply(ExternalRuleEffects.plan(rule,effects,Map.of(VariableDomain.PLAYER,mod.getHolderBridge().ofPlayer(player),VariableDomain.WORLD,mod.getHolderBridge().ofLevel(server.overworld())),mod.getPlayerStateManager().getVariableRegistry()::find));
            }
            catch(RuntimeException error){
                if(error.getSuppressed().length>0){
                    // A native/mod callback had uncertain side effects. Stop the rule durably, not a retry loop.
                    sustainedBlocked.put(rule.id(),rule.generation());
                    try{
                        saveEnabled(rule,false);
                        reindex();
                    }
                    catch(Exception save){
                        error.addSuppressed(save);
                    }
                    RealityMod.LOGGER.error("持续规则 {} 因回滚不确定已停止；请核对日志，修正后重新发布。停用保存若失败，重启前须人工检查原规则文件。",rule.name(),error);
                    return;
                }
                runtime.retry(now);
                warn(rule,error);
            }
        }
        var online=new HashSet<UUID>();
        server.getPlayerList().getPlayers().forEach(p->online.add(p.getUUID()));
        sustained.keySet().removeIf(k->!online.contains(k.player()));
    }
    private static void sampleCombinationRange(ExternalRule rule,long now){
        if(rule.mounts()==null||rule.mounts().range()==null||!rule.mounts().range().enabled()||!rule.mounts().range().mode().equals("events"))return;
        var online=new HashSet<UUID>();
        for(var player:server.getPlayerList().getPlayers()){
            var key=new TriggerKey(rule.id(),player.getUUID());
            online.add(player.getUUID());
            var input=new BlueprintContext(ItemStack.EMPTY,player.level(),player,List.of());
            boolean active=rule.dimension().equals("*")||rule.dimension().equals(player.level().dimension().location().toString());
            var step=CanvasRangeTransition.sample(active?rule.id():null,player.getUUID(),rule.mounts().range().region().contains(input),now,combinationRanges.get(key));
            combinationRanges.put(key,step.next());
            var event=step.enter()?EventType.ON_ENTER_RANGE:step.leave()?EventType.ON_LEAVE_RANGE:null;
            if(event!=null&&rule.combination().events().contains(event))combine(rule,player,ExternalRule.eventName(event),session+":range:"+now,now);
        }
        combinationRanges.keySet().removeIf(k->k.rule().equals(rule.id())&&!online.contains(k.player()));
    }
    @SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event){
        if(event.getServer()!=server||store==null||server.overworld()==null)return;
        long now=server.overworld().getGameTime(),day=Math.floorDiv(server.overworld().getDayTime(),24000);
        boolean changed=lastDay!=Long.MIN_VALUE&&day!=lastDay;
        lastDay=day;
        PlayerRuleRuntime.tick(now);
        tickWaits(now);
        sustain(now);
        if(timeBudgets!=null)timeBudgets.tick(now);
        if(flows!=null)flows.tick(now,changed);
        for(var rule:scheduled){
            if(rule.scheduledJavaScript()&&!rule.javaScriptClockDue(now,changed))continue;
            if(rule.combination()!=null){
                sampleCombinationRange(rule,now);
                // Filter the clock before walking players, reading progress or sampling values.
                // Do not route through executeMany: each personal completion owns its world outputs.
                for(String input:rule.scheduledInputs(now,changed)){
                    String token=session+":"+input+":"+now;
                    for(var player:server.getPlayerList().getPlayers())
                        if(rule.dimension().equals("*")||rule.dimension().equals(player.level().dimension().location().toString()))combine(rule,player,input,token,now);
                }
                continue;
            }
            // Only the new single-periodic window path is changed; ordinary action intervals and waits retain their contract.
            if(rule.singlePeriodicWindow()){
                if(rule.mounts().delayed()){
                    if(singleDelays==null||!singleDelays.needsSample(rule,now))continue;
                }
                else if(!rule.singlePeriodicWindowDue(now))continue;
            }
            boolean base=rule.singlePeriodicWindow()?rule.singlePeriodicWindowDue(now)
            :rule.mounts()!=null&&rule.mounts().spatialTransition()|| (rule.event().equals("day")?changed:rule.event().equals("tick")&&(rule.mounts()!=null&&rule.mounts().timer()!=null&&rule.mounts().timer().enabled()||Math.floorMod(now,rule.ticks())==0));
            if(rule.scope().equals("world")){
                if((rule.dimension().equals("*")||rule.dimension().equals(server.overworld().dimension().location().toString()))&&accept(rule,null,base,now))execute(rule,null);
            }
            else {
                var selected=new ArrayList<ServerPlayer>();
                for(var player:server.getPlayerList().getPlayers()){
                    boolean allowed=rule.dimension().equals("*")||rule.dimension().equals(player.level().dimension().location().toString());
                    if(allowed&&accept(rule,player,base,now))selected.add(player);
                    else if(!allowed){
                        triggerStates.remove(new TriggerKey(rule.id(),player.getUUID()));
                        if(singleDelays!=null&&ExternalRuleDelayRuntime.supports(rule))try{
                            singleDelays.cancel(rule,player.getUUID(),now);
                        }
                        catch(Exception error){
                            warn(rule,error);
                        }
                    }
                }
                if(!selected.isEmpty())executeMany(rule,selected);
            }
        }
        tickChanges();
    }
    public static void worldEvent(String event,String dimension,String token){
        if(server==null||store==null||!ExternalRule.worldEvent(ExternalRule.eventType(event)))return;
        for(var rule:index.getOrDefault(event,List.of()))if(flows!=null&&rule.flow()!=null)flows.worldEvent(rule,event,dimension,token,server.overworld().getGameTime());
    }
    private static String gameEventName(EventType type){
        return switch(type){
            case ON_EAT_COMPLETE->"eat";
            case ON_DAMAGE->"attack";
            case ON_DAMAGED->"hurt";
            case ON_PICKUP->"pickup";
            case ON_BREAK_COMPLETE->"break";
            case ON_PLACE_COMPLETE->"place";
            case ON_KEY_PRESS->"key_press";
            case ON_KEY_RELEASE->"key_release";
            case ON_JUMP->"jump";
            case ON_SNEAK_START->"sneak_start";
            case ON_SNEAK_END->"sneak_end";
            case ON_SPRINT_START->"sprint_start";
            case ON_SPRINT_END->"sprint_end";
            case ON_USE_COMPLETE->"use";
            case ON_USE_AIR->"use_air";
            case ON_SNEAK_USE->"sneak_use";
            case ON_ATTACK_AIR->"attack_air";
            case ON_SNEAK_ATTACK_AIR->"sneak_attack_air";
            case ON_DROP->"drop";
            case ON_INTERACT->"interact";
            case ON_EQUIP->"equip";
            case ON_UNEQUIP->"unequip";
            case PLAYER_DEATH_INTERCEPTED->"death_intercepted";
            case ON_DEATH->"die";
            case ON_EQUIPMENT_TICK->"equipment_tick";
            case ON_BLOCK->"block_hit";
            case ON_POTION_DRINK->"potion_drink";
            case ON_POTION_HIT->"potion_hit";
            case ON_POTION_PULSE->"potion_pulse";
            default->null;
        }
        ;
    }
    /** Already accepted native input. Does not require a blueprint or allocate item identity. */
    public static boolean listensTo(EventType type){
        String event=gameEventName(type);
        return server!=null&&event!=null&&index.containsKey(event);
    }
    public static void nativePlayerEvent(EventType type,ServerPlayer player,String key){
        String event=gameEventName(type);
        if(event==null||server==null||player==null||player.getServer()!=server||!index.containsKey(event))return;
        try(var scope=PlayerObjectRuntime.event(player,key)){
            dispatch(event,player,player.level().dimension().location().toString(),key==null?session+":"+(++serial):type+":"+key);
        }
    }
    public static void gameEvent(EventContext context){
        String event=gameEventName(context.eventType());
        if(event==null||server==null||!index.containsKey(event))return;
        context.executorHolder().or(context::observerHolder).ifPresent(holder->{
                try{
                    var player=server.getPlayerList().getPlayer(UUID.fromString(holder.holderId()));if(player!=null)try(var scope=PlayerObjectRuntime.event(player,context.deduplicationKey().orElse(null))){
                        dispatch(event,player,player.level().dimension().location().toString(),context.deduplicationKey().map(k->context.eventType()+":"+k).orElseGet(()->session+":"+(++serial)));
                    }
                }
                catch(IllegalArgumentException ignored){
                }
            }
            );
    }
    @SubscribeEvent public static void join(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event){
        if(event.getEntity() instanceof ServerPlayer player)dispatch("join",player,player.level().dimension().location().toString());
    }
    @SubscribeEvent public static void leave(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event){
        if(event.getEntity() instanceof ServerPlayer player){
            dispatch("leave_server",player,player.level().dimension().location().toString());
            triggerStates.keySet().removeIf(k->player.getUUID().equals(k.player()));
            waits.forget(player.getUUID());
            loadedPlayers.remove(player.getUUID());
            if(progress!=null)progress.forgetPlayer(player.getUUID());
            if(singleDelays!=null)singleDelays.forgetPlayer(player.getUUID());
            if(flows!=null)flows.forget(player.getUUID());
        }
    }
    @SubscribeEvent public static void dimension(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event){
        if(event.getEntity() instanceof ServerPlayer player){
            dispatch("leave",player,event.getFrom().location().toString());
            dispatch("enter",player,event.getTo().location().toString());
        }
    }
}
