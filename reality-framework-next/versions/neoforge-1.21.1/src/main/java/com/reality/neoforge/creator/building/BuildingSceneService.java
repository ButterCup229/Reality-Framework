package com.reality.neoforge.creator.building;
import com.reality.common.diagnostics.BuildingFlowTrace;
import com.reality.neoforge.compat.ae2.BuildingMultipartCompat;
import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.google.gson.*;
import com.mojang.brigadier.StringReader;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintBlock;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.*;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;

/** Sparse per-observer building projection. Vanilla chunk packets carry only visible states.
 * Recording intercepts creator edits; it never swaps real chunks, inventories or ticking machines. */
@EventBusSubscriber(modid="reality")
public final class BuildingSceneService {
    private static final Gson JSON=new Gson();
    private static MinecraftServer server;private static BuildingSceneStore store;
    private static BuildingDarkSkyPresets darkSky;
    private static BuildingImportPresets importPresets;
    static byte[] importedBlockLight(String structuralHash){
        return importPresets==null?null:importPresets.frame(structuralHash);
    }
    private static com.reality.common.creator.building.BuildingSceneStorage.Factory buildingStorage() {
        var presets = new BuildingImportPresets();
        importPresets = presets;
        darkSky = presets.sky;
        return root -> new com.reality.common.creator.building.BuildingHybridStorage(root, BuildingMcaDeltas::new, presets);
    }
    private static BuildingSceneStore.Loading loading;
    private static Path loadingData;
    private static long loadingStarted;
    private static String loadFailure="";
    private static final Map<UUID,String> recording=new HashMap<>();
    private static final Map<UUID,String> recordingCards=new HashMap<>();
    private static Set<String> nativeEditors=Set.of();
    /** Personal authoring mode; never changes published rules or another player's view. */
    private static final Set<UUID> originalEditors=new HashSet<>();
    private record Preview(String scene,String card){}
    private static final Map<UUID,Preview> previews=new HashMap<>();
    private static final Map<UUID,View> views=new HashMap<>();
    private static final Map<UUID,Set<Long>> watching=new HashMap<>();
    /** Watch bursts are reconciled once per viewer at the server tick boundary. */
    private static final Map<UUID,Set<Long>> pendingWatchedColumns=new HashMap<>();
    private record LoadedSection(ServerLevel level,long chunk){}
    private static final Set<LoadedSection> loadedBackings=new LinkedHashSet<>();
    private static final Map<String,BlockState> states=new HashMap<>();
    private static final Map<UUID,Interaction> interactions=new HashMap<>();
    private static final Map<UUID,MenuAccess> menus=new HashMap<>();
    private record Interaction(String dimension,BlockPos pos,long tick){}
    private record MenuAccess(String dimension,net.minecraft.world.inventory.AbstractContainerMenu menu,Set<BlockPos> positions){}
    private static final ThreadLocal<ServerPlayer> READ_VIEW=new ThreadLocal<>();
    private static boolean saveFailed;
    private static final Map<UUID,BuildingCaptureTask> captures=new LinkedHashMap<>();
    // All importing players share one staging allowance; dense captures cannot
    // multiply an independent per-player quota until the integrated server dies.
    private static final long CAPTURE_STAGING_BYTES=Math.max(8L<<20,Math.min(512L<<20,Runtime.getRuntime().maxMemory()/12));
    private static final Map<UUID,String> captureMessages=new HashMap<>();
    private static final TicketType<String> PUBLICATION_TICKET=TicketType.create("reality_building_publication",Comparator.<String>naturalOrder());
    private record Upload(UUID player,BuildingScene.Recording data,ServerLevel level,Set<ChunkPos> chunks){
        void release(){for(var chunk:chunks)level.getChunkSource().removeRegionTicket(PUBLICATION_TICKET,chunk,0,data.config().id());}
    }
    private static final Map<String,Upload> uploads=new LinkedHashMap<>();
    private record Restore(UUID player,String card){}
    private static final Map<String,Restore> restores=new LinkedHashMap<>();
    private static final Map<String,String> restoreErrors=new HashMap<>();
    private record Deletion(ServerPlayer player,String id,BuildingSceneStore.Entry old,boolean all,Set<String> cards,java.util.concurrent.CompletableFuture<JsonObject> result){}
    private static final Map<String,Deletion> deletions=new LinkedHashMap<>();
    private record Rendered(BuildingProjectionMap blocks,Set<BlockPos> legacy,Map<Long,BuildingPendingSet> chunks){}
    private static final class Transition {
        // Difference masks must not keep entire evicted building snapshots alive.
        final java.lang.ref.WeakReference<Rendered> before,after;final boolean emptyBefore;final int hash;
        Transition(Rendered before,Rendered after){this.before=new java.lang.ref.WeakReference<>(before);this.after=new java.lang.ref.WeakReference<>(after);emptyBefore=before==null;hash=31*System.identityHashCode(before)+System.identityHashCode(after);}
        boolean stale(){return after.get()==null||!emptyBefore&&before.get()==null;}
        @Override public boolean equals(Object o){return o==this||o instanceof Transition t&&!stale()&&!t.stale()&&emptyBefore==t.emptyBefore&&before.get()==t.before.get()&&after.get()==t.after.get();}
        @Override public int hashCode(){return hash;}
    }
    private static final Map<Transition,BuildingPendingSet> transitions=new LinkedHashMap<>(16,.75f,true);
    // Cache compositions, not viewers. Both entry and cell budgets prevent unbounded retention.
    private record RenderKey(List<BuildingCardSelection> selections,Set<Long> columns){}
    private static final Map<RenderKey,Rendered> rendered=new LinkedHashMap<>(16,.75f,true);
    private static final long RENDER_CACHE_CELLS=Math.max(131072,Math.min(4_000_000,Runtime.getRuntime().maxMemory()/1024));
    private static long renderedCells;
    private static boolean advanceCapture(BuildingCaptureTask task, ServerPlayer player, int budget, long deadline) throws Exception {
        ready(player);
        if (!player.level().dimension().location().toString().equals(task.dimension)
                || task.creativeRequired && !editingMode(player)) throw new IllegalStateException("建筑扫描已取消：所在维度或编辑模式已改变；原卡片未改变");
        var current = store.get(task.scene);
        if ((current == null ? 0 : current.revision()) != task.expected) throw new IllegalStateException("建筑记录已变化，扫描未提交，请重新操作");
        long start = System.nanoTime();
        boolean done = task.advance(player, budget, deadline, captures.values(), CAPTURE_STAGING_BYTES);
        task.scanNanos += System.nanoTime() - start;
        if (done && task.visited >= 65536) RealityMod.LOGGER.info(
                "Building world capture: cells={} activeScanUs={} totalSections={} indexedSections={} copiedPackedSections={}",
                task.visited,task.scanNanos/1000,task.completedSections(),task.packedSections,task.copiedPackedSections);
        return done;
    }

    private static final class View {
        long renderRevision, sentRenderRevision, renderSequence;
        boolean renderOpen;
        String dimension="";List<BuildingCardSelection> selections=List.of();Map<BlockPos,BlockState> blocks=Map.of();
        Set<Long> columns=Set.of();
        Map<Long,BuildingPendingSet> chunks=Map.of();String lastError="";int retryTick;
        Set<BlockPos> legacy=Set.of();int fullBuilds;Rendered snapshot;
        final Set<Long> ownedChunks=new HashSet<>();
        final BuildingPendingSet pending=new BuildingPendingSet();
        BuildingUpdateOrder order;
        long scheduleSource=-1,scheduleVersion,nextOrderPoll;
        boolean scheduleDirty;
        final BuildingScheduleMotion scheduleMotion=new BuildingScheduleMotion();
        final Map<SectionPos,Integer> announcedRanks=new LinkedHashMap<>();
        long skyGeneration=-1,skyVersion=-1;
        int skyLayer,skyCursor;
        BuildingDarkSkyPresets.Index[] skyIndices={};
        boolean anySky;
    }
    private BuildingSceneService(){}
    private static long nextRenderSequence;
    /** Blocking restart for isolated native regression fixtures; game startup uses startAsync. */
    public static void start(MinecraftServer current,Path data){stop();server=current;com.reality.common.creator.building.BuildingDecodedCache.budget(BuildingMemoryConfig.bytes());try{store=BuildingSceneStore.open(data,buildingStorage());reconcileBackings();BuildingCacheServer.start(current,data);}catch(Exception e){loadFailed(e);}}
    /** Server-thread entry: filesystem parsing stays on the store's single IO lane.
     * World access, permissions, cache negotiation and projection remain on this thread. */
    public static void startAsync(MinecraftServer current,Path data){
        stop();server=current;loadingData=data;loadingStarted=System.nanoTime();
        com.reality.common.creator.building.BuildingDecodedCache.budget(BuildingMemoryConfig.bytes());
        
        loading=BuildingSceneStore.loadAsync(data,buildingStorage());
        RealityMod.LOGGER.info("Building scenes loading in background; original world remains available");
    }
    /** Server-thread readiness; no partial catalog is visible while loading or after failure. */
    public static boolean isReady(){return store!=null;}
    private static void loadFailed(Exception error){
        loadFailure=Objects.toString(error.getMessage(),error.getClass().getSimpleName());
        RealityMod.LOGGER.error("Building scenes unavailable; original files preserved",error);
    }
    private static void pollLoading(){
        if(loading==null)return;
        try{
            var completed=loading.poll();if(completed==null)return;
            loading=null;store=completed;
            // Chunk watches and loads collected during the read must survive adoption.
            // Reconcile only loaded columns through the existing tick-sliced lane;
            // never walk every building cell or force-load distant chunks here.
            for(var level:server.getAllLevels())for(var pos:BuildingNativeBackings.of(level).positions())
                if(level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)!=null)
                    loadedBackings.add(new LoadedSection(level,ChunkPos.asLong(pos)));
            BuildingCacheServer.start(server,loadingData);loadingData=null;
            RealityMod.LOGGER.info("Building scenes background ready: {} scenes in {} ms; applying current player selections",store.all().size(),(System.nanoTime()-loadingStarted)/1_000_000);
        }catch(Exception error){
            if(loading!=null){loading.close();loading=null;}
            loadingData=null;loadFailed(error);
        }
    }
    public static void stop(){
        darkSky=null;importPresets=null;
        BuildingCardInventories.clearSessions();
        // Drop this lifecycle's handle before a new world can start. A cancelled
        // worker never posts a callback into a later server or saves partial data.
        if(loading!=null){loading.close();loading=null;}loadingData=null;
        BuildingScheduling.clear();
        BuildingCacheServer.stop();
        // Keep publication leases until the durable snapshot and its native backing agree.
        if(store!=null)try{
            BuildingExternalEdits.finishCommittedBeforeStop();
            store.flush();pollDeletions();pollRestores();
            for(var player:List.copyOf(recording.keySet()))endRecording(player);reconcileBackings();
            store.close();
            for(var upload:uploads.values()){var entry=store.get(upload.data().config().id());if(entry!=null&&entry.published()==upload.data())syncBackings(upload.data(),null);}
        }catch(Exception e){RealityMod.LOGGER.error("Building shutdown could not finish persistence/backings; inspect saved records before reapplying",e);}
        finally{if(store!=null)try{store.close();}catch(Exception error){RealityMod.LOGGER.error("Building storage shutdown failed; last durable records retained",error);}for(var upload:uploads.values())upload.release();}
        for(var deletion:deletions.values())deletion.result.completeExceptionally(new IllegalStateException("世界正在关闭，请重新读取建筑记录确认结果"));deletions.clear();
        restores.clear();restoreErrors.clear();nativeEditors=Set.of();loadedBackings.clear();captures.clear();captureMessages.clear();uploads.clear();rendered.clear();transitions.clear();renderedCells=0;
        com.reality.common.creator.building.BuildingDecodedCache.clear();
        server=null;store=null;loadFailure="";recording.clear();recordingCards.clear();originalEditors.clear();previews.clear();views.clear();watching.clear();pendingWatchedColumns.clear();interactions.clear();menus.clear();states.clear();READ_VIEW.remove();saveFailed=false;BuildingExternalEdits.clear();
    }
    private static void connected(ServerPlayer p){if(!p.hasPermissions(2))throw new IllegalStateException("需要创作权限");if(server==null||p.getServer()!=server)throw new IllegalStateException("建筑世界连接已失效");}
    private static void ready(ServerPlayer p){connected(p);if(store==null)throw new IllegalStateException(loading!=null?"建筑正在后台加载；当前显示原始世界，完成后自动应用。建筑编辑暂不可用":"建筑记录未就绪；"+(loadFailure.isEmpty()?"检查服务端日志":loadFailure));}
    // Axiom switches its editor to spectator. Retain the explicitly selected card
    // while that player still has Axiom's editor/build permissions. Native block
    // interactions continue to use their separate creative-mode checks.
    private static boolean editingMode(ServerPlayer player) {
        return player.isCreative() || com.reality.neoforge.compat.AxiomBuildingCompat.spectatorEditor(player);
    }
    private static void pollSaving()throws java.io.IOException{
        try{store.pollSaves();pollDeletions();pollRestores();for(var entry:new ArrayList<>(uploads.entrySet())){
            String id=entry.getKey();var upload=entry.getValue();
            try{if(!store.finishPublication(id))continue;uploads.remove(id);var p=server.getPlayerList().getPlayer(upload.player());syncBackings(upload.data(),null);
                if(id.equals(recording.get(upload.player()))){endRecording(upload.player());}var preview=previews.get(upload.player());if(preview!=null&&id.equals(preview.scene()))previews.remove(upload.player());
                invalidateNativeBaseline(id);captureMessages.put(upload.player(),"建筑已应用并启用；多卡内容按分片保存完成");if(p!=null)refresh(p);
            }catch(java.io.IOException e){uploads.remove(id);captureMessages.put(upload.player(),"建筑上传失败，旧版本仍保留；请读取记录后重试："+e.getMessage());throw e;}
            catch(RuntimeException e){uploads.remove(id);captureMessages.put(upload.player(),"建筑记录已提交，但功能方块同步失败；请读取记录核对后重试："+e.getMessage());RealityMod.LOGGER.error("Building publication backing reconciliation failed: "+id,e);}
            finally{if(!uploads.containsKey(id))upload.release();}
        }if(!store.hasPendingWrites())saveFailed=false;}catch(java.io.IOException e){saveFailed=true;throw e;}
    }
    static void flushPendingSaves()throws java.io.IOException{store.flush();pollRestores();saveFailed=false;}
    private static boolean restoring(String id){
        if(restores.containsKey(id))return true;
        if(server!=null)for(var level:server.getAllLevels())if(BuildingPlaySnapshots.of(level).pending(id))return true;
        return false;
    }
    /** Publication freezes the scene; deferred native restoration freezes only
     * its own columns. An unloaded remote column must not lock all gameplay. */
    private static boolean restoring(String id,ServerLevel level,long column){
        return restores.containsKey(id)||BuildingPlaySnapshots.of(level).pending(id,column);
    }
    private static String restoreError(String id){
        if(restoreErrors.containsKey(id))return restoreErrors.get(id);
        for(var level:server.getAllLevels()){String error=BuildingPlaySnapshots.of(level).error(id);if(!error.isEmpty())return error;}
        return "";
    }
    private static void requireNotRestoring(String id){if(restoring(id))throw new IllegalStateException("建筑正在恢复，请等待完成；失败时可重试恢复，或停用建筑取消");}
    private static void pollRestores(){
        for(var row:List.copyOf(restores.entrySet())){
            String id=row.getKey();var task=row.getValue();
            try{
                if(!store.finishPublication(id))continue;
                var entry=store.get(id);syncBackings(entry.active(),null);
                BuildingPlaySnapshots.of(buildingLevel(entry.published())).request(id,task.card());
                restoreErrors.remove(id);restores.remove(id);
                for(var viewer:server.getPlayerList().getPlayers())refresh(viewer);
                captureMessages.put(task.player(),"建筑结构已恢复，容器和装饰按已加载列恢复；未加载列等待自然加载，玩家背包不回滚");
            }catch(Exception error){restores.remove(id);restoreErrors.put(id,Objects.toString(error.getMessage(),"建筑恢复失败"));RealityMod.LOGGER.error("Building reset incomplete; inspect restore status: "+id,error);}
        }
    }
    private static JsonObject restore(ServerPlayer player,String id,long expected,String card)throws Exception{
        var entry=Objects.requireNonNull(store.get(id),"建筑不存在");
        if(entry.published()==null||!entry.enabled())throw new IllegalStateException("请先应用并启用建筑");
        if(!cardIds(entry.published().config()).contains(card))throw new IllegalArgumentException("已应用建筑中没有这张卡");
        if(restores.containsKey(id)||restoring(id)&&restoreError(id).isEmpty())throw new IllegalStateException("建筑正在恢复，请等待完成");
        if(recording.containsValue(id)||BuildingExternalEdits.busy(id)||store.publicationPending(id)||captures.values().stream().anyMatch(c->c.scene.equals(id)))throw new IllegalStateException("请先结束此建筑的制作、扫描或提交，再恢复游玩改动");
        validateBackings(entry.published(),null);
        var box=entry.published().config().boxFor(card);var baselineLookup=entry.published().cardLookup(card);var playLookup=entry.active().cardLookup(card);
        requireRestoreMenusClosed(buildingLevel(entry.published()),pos->box.contains(point(pos))&&(baselineLookup.apply(point(pos))!=null||playLookup.apply(point(pos))!=null));
        restoreErrors.remove(id);store.restorePlayAsync(id,expected,card);restores.put(id,new Restore(player.getUUID(),card));
        return response(player,"恢复请求已受理；基准不变，玩家背包不回滚，保存成功后开始恢复");
    }
    /** Native reset refuses affected open menus instead of moving cursor items. */
    static void requireRestoreMenusClosed(ServerLevel level,Set<BlockPos> positions){requireRestoreMenusClosed(level,positions::contains);}
    private static void requireRestoreMenusClosed(ServerLevel level,java.util.function.Predicate<BlockPos> affectedPosition){
        for(var player:server.getPlayerList().getPlayers()){
            if(player.serverLevel()!=level||player.containerMenu==player.inventoryMenu)continue;
            var access=menus.get(player.getUUID());
            boolean affected=BuildingCardInventories.affected(player,affectedPosition)||access!=null&&access.menu()==player.containerMenu&&access.positions().stream().anyMatch(affectedPosition);
            if(!affected)for(var slot:player.containerMenu.slots)if(slot.container instanceof net.minecraft.world.level.block.entity.BlockEntity entity&&affectedPosition.test(entity.getBlockPos())){affected=true;break;}
            if(affected)throw new IllegalStateException("请先关闭受影响的建筑容器，再重试恢复；玩家背包和鼠标物品未改动");
        }
    }
    private static void capturePlayColumn(ServerPlayer player,long column){
        var view=views.get(player.getUUID());if(view==null)return;
        var seen=new HashSet<String>();
        for(var selection:view.selections){
            String id=selection.data.config().id();if(selection.personalOverride||recording.containsValue(id)||restoring(id,player.serverLevel(),column))continue;
            var entry=store.get(id);if(entry==null||entry.published()==null||!entry.enabled())continue;
            var baseline=entry.published();var snapshots=BuildingPlaySnapshots.of(player.serverLevel());
            for(String card:List.of(selection.phase,baseline.config().entryCard()))if(!card.isEmpty()&&seen.add(id+":"+card))snapshots.capture(player.serverLevel(),baseline,card,column);
        }
    }
    private static void reconcileNativeBaselineConfig(BuildingScene.Config before,BuildingScene.Config after){
        if(!before.dimension().equals(after.dimension())){invalidateNativeBaseline(before.id());return;}
        var remaining=new HashSet<>(cardIds(after));
        for(String card:cardIds(before))if(!remaining.contains(card)||!before.boxFor(card).equals(after.boxFor(card)))for(var level:server.getAllLevels())BuildingPlaySnapshots.of(level).authoring(before.id(),card);
    }
    private static void invalidateNativeBaseline(String id){
        if(server!=null)for(var level:server.getAllLevels())BuildingPlaySnapshots.of(level).forget(id);
    }
    private static void pollDeletions(){
        for(var deletion:List.copyOf(deletions.values()))try{if(!store.finishPublication(deletion.id))continue;deletions.remove(deletion.id);deletion.result.complete(finishDelete(deletion));}
        catch(Exception error){deletions.remove(deletion.id);deletion.result.completeExceptionally(error);}
    }
    /** The network request waits for the receipt, never the Minecraft server thread. */
    public static java.util.concurrent.CompletableFuture<JsonObject> executeAsync(ServerPlayer p,JsonObject request,JsonObject draft)throws Exception{
        if(!textOperation(request).equals("delete"))return java.util.concurrent.CompletableFuture.completedFuture(execute(p,request,draft));
        ready(p);pollSaving();String id=request.get("sceneId").getAsString();if(BuildingExternalEdits.busy(id))throw new IllegalStateException("Axiom 正在分片修改此建筑，请完成后再操作");
        var deletion=prepareDelete(p,request,id);if(deletion.old==null)return java.util.concurrent.CompletableFuture.completedFuture(finishDelete(deletion));
        if(deletion.all)store.removeAsync(id,deletion.old.revision());else{var old=deletion.old;var draftNext=old.draft().removeCards(deletion.cards);var published=old.published()==null?null:old.published().removeCards(deletion.cards);boolean enabled=old.enabled()&&published!=null&&!deletion.cards.contains(old.published().config().entryCard())&&!published.config().entryCard().isEmpty();store.replaceAsync(id,old.revision(),draftNext,published,enabled);}
        deletions.put(id,deletion);return deletion.result;
    }
    private static String textOperation(JsonObject request){return request.has("operation")?request.get("operation").getAsString():"";}
    static int fullBuilds(ServerPlayer p){var view=views.get(p.getUUID());return view==null?0:view.fullBuilds;}
    private static BuildingScene.Pos point(BlockPos p){return new BuildingScene.Pos(p.getX(),p.getY(),p.getZ());}
    private static BlockPos position(String key){var p=BuildingScene.Pos.parse(key);return new BlockPos(p.x(),p.y(),p.z());}
    private static OptionalDouble value(ServerPlayer p,String domain,String key){if(domain.equals("identity"))return OptionalDouble.of(com.reality.core.creator.player.PlayerIdentity.matches(key,p.getUUID(),p.getGameProfile().getName())?1:0);var bridge=RealityMod.getInstance().getHolderBridge();return (domain.equals("world")?bridge.ofLevel(p.level()):bridge.ofPlayer(p)).effectiveRaw(VariableId.parse(key));}
    private static String phase(ServerPlayer p,BuildingScene.Config c){return c.select((domain,key)->value(p,domain,key));}
    static String cacheOwners(ServerPlayer p){var v=views.get(p.getUUID());if(store==null||v==null||v.selections.isEmpty())return "";var owners=new TreeSet<String>();for(var selected:v.selections){var entry=store.get(selected.data.config().id());if(entry==null)return "";owners.add(selected.data.config().id()+"@"+entry.revision());}return String.join(",",owners);}
    static void cacheReady(ServerPlayer p){var v=views.get(p.getUUID());if(v!=null){for(var chunk:watching.getOrDefault(p.getUUID(),Set.of())){var positions=v.chunks.get(chunk);if(positions!=null)v.pending.addAll(positions);}v.scheduleDirty=true;}}
    static void cacheFallback(ServerPlayer p,ResourceLocation dimension,long section){var v=views.get(p.getUUID());var pos=SectionPos.of(section);if(v!=null&&p.level().dimension().location().equals(dimension)&&watching.getOrDefault(p.getUUID(),Set.of()).contains(ChunkPos.asLong(pos.x(),pos.z()))){v.pending.addSection(pos);v.scheduleDirty=true;}}
    static List<BuildingScene.ProjectionSlice> cacheLayers(ServerPlayer p,SectionPos section){
        var v=views.get(p.getUUID());if(v==null||v.snapshot==null||!v.dimension.equals(p.level().dimension().location().toString())||v.blocks instanceof BuildingViewOverlay overlay&&overlay.hasEdits(section))return List.of();
        return v.snapshot.blocks().cacheLayers(section);
    }
    static boolean cachePaletteSafe(ServerPlayer p,Set<String> palette){try{for(String name:palette)if(protectedBlock(parse(p.serverLevel(),name)))return false;return true;}catch(RuntimeException invalid){return false;}}
    static long cacheRevision(ServerPlayer p){var v=views.get(p.getUUID());return v==null?-1:v.renderRevision;}
    static boolean cachePending(ServerPlayer p,SectionPos section){var v=views.get(p.getUUID());return v!=null&&v.pending.sectionSize(section)>0;}
    static List<BuildingScene.ProjectionSlice> bulkLayers(ServerPlayer p,SectionPos section){
        var v=views.get(p.getUUID());
        if(v==null||v.snapshot==null||!v.dimension.equals(p.level().dimension().location().toString())||v.blocks instanceof BuildingViewOverlay overlay&&overlay.hasEdits(section))return null;
        return v.snapshot.blocks().bulkLayers(section);
    }
    static boolean cacheSectionSafe(ServerPlayer p,SectionPos section){
        var level=p.serverLevel();if(level.isOutsideBuildHeight(section.minBlockY()))return false;
        var chunk=level.getChunkSource().getChunk(section.x(),section.z(),false);if(chunk==null)return false;
        // Palette-level conservative check. Never inspect 4096 real cells to decide on the fast path.
        if(chunk.getSection(level.getSectionIndex(section.minBlockY())).maybeHas(BuildingSceneService::protectedBlock))return false;
        var lifecycle=RealityMod.getInstance().getRuleLifecycleManager();var published=lifecycle==null?null:lifecycle.getPublishService().map(s->s.getPublishedRuleSet()).orElse(null);
        return published==null||published.rules().stream().noneMatch(r->r.enabled()&&r.propertyOverrides().containsKey("visual_block"));
    }
    static boolean cacheOwnersObsolete(String tokens){
        if(store==null||tokens.isBlank()||tokens.length()>8192||tokens.equals("*"))return false;
        try{for(var clause:tokens.split(";",-1)){boolean valid=true;var parts=clause.split(",",-1);if(parts.length>64)return false;for(var token:parts){var pair=token.split("@",-1);if(pair.length!=2)return false;UUID.fromString(pair[0]);long version=Long.parseLong(pair[1]);if(version<1)return false;var entry=store.get(pair[0]);if(entry==null||entry.revision()!=version)valid=false;}if(valid)return false;}return true;}catch(RuntimeException malformed){return false;}
    }
    private static String editingCard(ServerPlayer p,BuildingScene.Config c){String card=recordingCards.get(p.getUUID());if(card==null)return phase(p,c);c.boxFor(card);return card;}
    static BlockState parse(ServerLevel level,String text){return states.computeIfAbsent(text,key->{try{return BlockStateParser.parseForBlock(level.holderLookup(Registries.BLOCK),new StringReader(key),false).blockState();}catch(Exception e){throw new IllegalArgumentException("建筑引用的方块不存在或属性无效："+key,e);}});}
    private static BlockState actual(ServerLevel level,BlockPos p){var chunk=level.getChunkSource().getChunk(p.getX()>>4,p.getZ()>>4,false);return chunk==null?null:chunk.getBlockState(p);}
    static boolean protectedBlock(BlockState state){return BuildingSceneBlocks.shared(state)||state.getBlock() instanceof BlueprintBlock;}
    // Explicit existing rules retain their original block identity; the building layer is a fallback.
    private static boolean reserved(ServerPlayer p,BlockPos pos,BlockState state){
        var view=views.get(p.getUUID());
        if(state==null||state.is(BuildingSceneBlocks.PRESERVED))return true;
        if(state.getBlock() instanceof BlueprintBlock){
            int own=-1;
            if(p.serverLevel().getBlockEntity(pos) instanceof com.reality.neoforge.item.blueprint.BlueprintBlockEntity block){var definition=block.definition().orElse(null);if(definition!=null)own=definition.canvas().select("","",block.context(p,definition)).priority();}
            return own>=buildingPriority(p,pos);
        }
        var lifecycle=RealityMod.getInstance().getRuleLifecycleManager();
        var published=lifecycle==null?null:lifecycle.getPublishService().map(s->s.getPublishedRuleSet()).orElse(null);
        if(published!=null&&!published.rules().isEmpty()){
            var target=new com.reality.neoforge.target.NeoForgeTargetAdapter().fromBlock(p.level(),pos,state);
            int priority=buildingPriority(p,pos);
            if(published.rules().stream().anyMatch(r->r.enabled()&&r.priority()>=priority&&r.propertyOverrides().containsKey("visual_block")&&r.target().matches(target)))return true;
        }
        if(view==null||!protectedBlock(state))return false;
        if(view.legacy.contains(pos))return true;
        if(view.blocks.get(pos)!=null)return false;
        // A legacy blank range can be queried before its watch notification too.
        // Keep its native-machine protection identical to the indexed projection.
        for(var selected:view.selections){var cell=selected.lookup.apply(point(pos));if(cell!=null){var value=parse(p.serverLevel(),cell.block());if(selected.data.config().flow()!=null)return false;if(!protectedBlock(value))return true;}}
        return false;
    }
    private static int buildingPriority(ServerPlayer p,BlockPos pos){var view=views.get(p.getUUID());var at=point(pos);if(view!=null)for(var selection:view.selections)if(selection.lookup.apply(at)!=null)return selection.priorityAt(at);return BuildingScene.LOWEST_PRIORITY;}
    static com.reality.core.rule.model.RuleSet publishedBuildingRules(){
        var lifecycle=RealityMod.getInstance().getRuleLifecycleManager();
        return lifecycle==null?null:lifecycle.getPublishService().map(s->s.getPublishedRuleSet()).orElse(null);
    }
    private static boolean explicitlyReserved(ServerPlayer p,BlockPos pos,BlockState state){
        return explicitlyReserved(p,pos,state,publishedBuildingRules());
    }
    static boolean explicitlyReserved(ServerPlayer p,BlockPos pos,BlockState state,com.reality.core.rule.model.RuleSet published){
        if(state==null||state.getBlock() instanceof BlueprintBlock||state.is(BuildingSceneBlocks.PRESERVED))return true;
        if(published==null||published.rules().isEmpty())return false;
        var target=new com.reality.neoforge.target.NeoForgeTargetAdapter().fromBlock(p.level(),pos,state);
        return published.rules().stream().anyMatch(r->r.enabled()&&r.propertyOverrides().containsKey("visual_block")&&r.target().matches(target));
    }
    private static void validate(ServerPlayer p,BuildingScene.Config config,boolean publishing){
        var dim=net.minecraft.resources.ResourceLocation.tryParse(config.dimension());var level=server.getLevel(net.minecraft.resources.ResourceKey.create(Registries.DIMENSION,dim));if(level==null)throw new IllegalArgumentException("建筑维度不存在");
        if(config.box().min().y()<level.getMinBuildHeight()||config.box().max().y()>=level.getMaxBuildHeight())throw new IllegalArgumentException("建筑范围超出该维度高度");
        var registry=RealityMod.getInstance().getPlayerStateManager().getVariableRegistry();
        for(var phase:config.phases()){var box=config.boxFor(phase.id());if(box.min().y()<level.getMinBuildHeight()||box.max().y()>=level.getMaxBuildHeight())throw new IllegalArgumentException("建筑卡范围超出该维度高度："+phase.name());}
        if(publishing){
            if(config.entryCard().isEmpty())throw new IllegalArgumentException("请先连接一张起始建筑卡；不会自动把未连接的卡片当作原始世界");
            if(config.flow()!=null&&config.flow().starts(config.phases()).size()>1)throw new IllegalArgumentException("上传前请把流程连接为一张起始建筑卡；未连接的卡片不参与流程");
            for(var c:config.allConditions()){if(c.variable().isEmpty())continue;var d=registry.find(VariableId.parse(c.variable())).orElseThrow(()->new IllegalArgumentException("请先发布关联数值的定义："+c.variable()));if(!d.domain().name().equalsIgnoreCase(c.source()))throw new IllegalArgumentException("建筑条件的数值分区不符："+c.variable());}
        }
    }
    public static JsonObject execute(ServerPlayer p,JsonObject request,JsonObject draft)throws Exception{
        connected(p);String op=request.get("operation").getAsString();String id=request.has("sceneId")?request.get("sceneId").getAsString():"";
        if(op.equals("locate")){var hit=p.pick(Math.min(16,p.blockInteractionRange()),1,false);var pos=hit instanceof BlockHitResult h&&h.getType()==HitResult.Type.BLOCK?h.getBlockPos():p.blockPosition();var out=new JsonObject();out.addProperty("dimension",p.level().dimension().location().toString());out.add("position",JSON.toJsonTree(point(pos)));out.addProperty("message",hit.getType()==HitResult.Type.BLOCK?"已读取准星方块坐标":"准星未命中，已读取玩家脚下坐标");return out;}
        ready(p);pollSaving();
        if(Set.of("stop","preview_stop","original","resume").contains(op))BuildingExternalEdits.cancelUncommitted(p);
        if(op.equals("stop")){captures.remove(p.getUUID());captureMessages.remove(p.getUUID());endRecording(p.getUUID());store.flushAsync();refresh(p);return response(p,"建筑卡编辑已结束；改动已记录，正在后台自动保存；已应用建筑实时更新，未完成扫描已取消");}
        if(op.equals("preview_stop")){previews.remove(p.getUUID());refresh(p);return response(p,"已恢复按本人条件显示建筑；其他玩家未受影响");}
        if(op.equals("original")||op.equals("resume")){
            if(op.equals("original")&&!p.isCreative())throw new IllegalStateException("编辑原始建筑需要创造模式");
            captures.remove(p.getUUID());captureMessages.remove(p.getUUID());endRecording(p.getUUID());previews.remove(p.getUUID());
            if(op.equals("original"))originalEditors.add(p.getUUID());else originalEditors.remove(p.getUUID());
            store.flushAsync();refresh(p);return response(p,op.equals("original")?"已退出建筑覆盖，可直接修改原始世界；仅对你生效，建筑卡草稿保留":"已恢复按本人条件显示建筑");
        }
        if(op.equals("read")){store.flushAsync();return response(p,captureMessages.getOrDefault(p.getUUID(),"已读取建筑录制状态"));}
        if(BuildingExternalEdits.busy(id))throw new IllegalStateException("Axiom 正在分片修改此建筑，请完成后再操作");
        if(uploads.containsKey(id))throw new IllegalStateException("此建筑正在上传，请等待完成后再操作");
        if(!Set.of("restore","withdraw","enable","delete").contains(op))requireNotRestoring(id);if(op.equals("delete"))return deleteCards(p,request,id);
        if(captures.containsKey(p.getUUID())||captures.values().stream().anyMatch(task->task.scene.equals(id)))throw new IllegalStateException("建筑范围正在分批处理；请等待完成或结束编辑以取消");
        UUID.fromString(id);var old=store.get(id);
        if(op.equals("clone")&&old!=null&&request.has("copyId")&&request.get("copyId").getAsString().equals(old.lastCopyId()))return response(p,"此份建筑内容已复制，未重复覆盖");
        long expected=request.get("expectedRevision").getAsLong();if((old==null?0:old.revision())!=expected)throw new IllegalStateException("建筑记录已变化；先刷新记录，再操作");
        if(!Set.of("record","publish","reload","enable","withdraw").contains(op)&&recording.entrySet().stream().anyMatch(e->e.getValue().equals(id)&&!e.getKey().equals(p.getUUID())))throw new IllegalStateException("其他创作者正在共同建造；导入或替换整卡前请先结束编辑");
        if(op.equals("restore"))return restore(p,id,expected,request.has("cardId")?request.get("cardId").getAsString():old==null?"":old.draft().config().entryCard());
        if(op.equals("reload")&&(old==null||old.published()==null))throw new IllegalStateException("请先应用建筑，再使用 Reload");
        if(op.equals("withdraw")){
            store.withdraw(id,expected);for(var level:server.getAllLevels())BuildingPlaySnapshots.of(level).cancel(id);restoreErrors.remove(id);releaseEditors(id);for(var level:server.getAllLevels())BuildingNativeBackings.of(level).forget(level,id,BuildingSceneService::buildingEnabled);backingsChanged();for(var viewer:server.getPlayerList().getPlayers())refresh(viewer);
            return response(p,"已撤销建筑应用，恢复原世界；建筑草稿和原有功能数据保留");
        }
        if(Set.of("record","publish","reload","capture","clone","preview").contains(op)){
            BuildingScene.Config config=null;if(draft!=null){var studio=draft.getAsJsonObject("privateContent").getAsJsonObject("studio");if(studio.has("buildingScenes"))for(var raw:studio.getAsJsonArray("buildingScenes"))if(id.equals(raw.getAsJsonObject().get("id").getAsString()))config=JSON.fromJson(raw,BuildingScene.Config.class);}
            if(config==null)throw new IllegalArgumentException("请先保存这份建筑设置草稿");validate(p,config,op.equals("publish")||op.equals("reload"));
            if(!op.equals("clone"))for(var raw:draft.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes"))if(id.equals(raw.getAsJsonObject().get("id").getAsString())&&raw.getAsJsonObject().has("pendingCopy"))throw new IllegalStateException("建筑内容复制未确认，不能把未完成的副本当空白卡上传或编辑");
            if(!Set.of("publish","reload").contains(op)&&(!editingMode(p)||!p.level().dimension().location().toString().equals(config.dimension())))throw new IllegalStateException("请在目标维度使用创造模式或 Axiom 编辑模式录制");
            var data=old==null?BuildingScene.Recording.empty(config):old.draft().configure(config);
            if(recording.getOrDefault(p.getUUID(),"").equals(id)&&!op.equals("record")&&recordingCards.containsKey(p.getUUID()))config.boxFor(recordingCards.get(p.getUUID()));
            String card=request.has("cardId")?request.get("cardId").getAsString():config.entryCard();config.boxFor(card);
            if(op.equals("clone")){
                if(!request.has("copyId")||!request.has("copies")||request.getAsJsonArray("copies").isEmpty()||request.getAsJsonArray("copies").size()>33)throw new IllegalArgumentException("建筑复制请求无效");
                for(var raw:request.getAsJsonArray("copies")){var copy=raw.getAsJsonObject();var source=store.get(copy.get("sceneId").getAsString());if(source==null||source.revision()!=copy.get("revision").getAsLong())throw new IllegalStateException("来源建筑内容已变化，请重新复制");data=data.copyCard(copy.get("to").getAsString(),source.draft(),copy.get("from").getAsString());}
                store.saveCopy(data,expected,request.get("copyId").getAsString());refresh(p);return response(p,"建筑卡及已保存内容已独立复制；未上传到游戏");
            }
            // Blank ranges are declarative air coverage. Only explicit import reads
            // the original world; applying or selecting a card never scans remote chunks.
            if(!op.equals("capture"))data=initializeBlankRanges(data);
            var scans=new ArrayList<BuildingCaptureTask.Scan>();
            if(op.equals("capture"))scans.add(new BuildingCaptureTask.Scan(card,false,request.has("cardId"),!request.has("cardId")));
            boolean explicit=request.has("cardId");captureMessages.remove(p.getUUID());
            BuildingCaptureTask.Finish finish=completed->finishOperation(p,op,id,card,explicit,expected,completed);
            if(scans.isEmpty())return response(p,finish.finish(data));
            var task=new BuildingCaptureTask(p,data,expected,scans,finish,!Set.of("publish","reload").contains(op));
            if(advanceCapture(task,p,4096,System.nanoTime()+4_000_000L))return response(p,task.commit());
            captures.put(p.getUUID(),task);return response(p,"建筑范围正在分批处理，完成后自动切换；原卡片暂时保留");
        }else if(op.equals("enable")){boolean enabled=request.get("enabled").getAsBoolean();store.enable(id,expected,enabled);if(!enabled){releaseEditors(id);for(var level:server.getAllLevels())BuildingPlaySnapshots.of(level).cancel(id);restoreErrors.remove(id);}reconcileBackings();backingsChanged();for(var viewer:server.getPlayerList().getPlayers())refresh(viewer);}
        else throw new IllegalArgumentException("未知建筑操作");
        refresh(p);return response(p,op.equals("record")?"已启用此建筑卡编辑：修改自动保存到这张卡，切换数值不会切换编辑目标；未上传前只改草稿":op.equals("publish")?"建筑已上传并启用；显示按卡变化，功能数据按坐标共享":"建筑启停状态已更新");
    }
    private static String finishOperation(ServerPlayer p,String op,String id,String card,boolean explicit,long expected,BuildingScene.Recording data)throws Exception{
        long started=System.nanoTime();ready(p);var current=store.get(id);
        if(op.equals("reload")&&(current==null||current.published()==null))throw new IllegalStateException("建筑应用状态已改变，请重新读取");
        validate(p,data.config(),op.equals("publish")||current!=null&&current.published()!=null);boolean unchanged=current!=null&&current.draft()==data;if(!unchanged)requireRuntimeReady(p,data);long validated=System.nanoTime();
        // Withdrawal releases native ownership but keeps archived inventory. Entering
        // the same unpublished draft must acquire its loaded functional cells again.
        var editingBackings=op.equals("record")&&(current==null||current.published()==null)?wantedBackings(data,null):null;
        if(editingBackings!=null)BuildingNativeBackings.of(buildingLevel(data)).validate(buildingLevel(data),editingBackings);
        if(op.equals("publish")){if(publishWithBackings(p,data,expected))return "建筑正在后台应用；完成后建造改动自动热更新";}else if(!unchanged){validateBackings(data,null);var savedEntry=store.recordLive(data,expected);if(op.equals("capture"))store.prepareAfterImport(savedEntry);if(current!=null&&current.published()!=null)syncBackings(data,null);store.flushAsync();}
        long saved=System.nanoTime();
        // Buildings already hot-update via recordLive. Explicit Reload follows that
        // same application path and keeps each editor's card and the board run switch.
        if(op.equals("reload")){
            for(var viewer:server.getPlayerList().getPlayers())refresh(viewer);
            return "已刷新建筑设置，保留启停状态和当前编辑／查看卡片";
        }
        // Immutable prior edits remain queued; recording/import never wait for disk IO.
        endRecording(p.getUUID());previews.remove(p.getUUID());
        if(op.equals("record")){invalidateNativeBaseline(id);originalEditors.remove(p.getUUID());recording.put(p.getUUID(),id);if(explicit)recordingCards.put(p.getUUID(),card);if(editingBackings!=null)syncBackings(data,null,editingBackings);}
        if(op.equals("preview")){originalEditors.remove(p.getUUID());previews.put(p.getUUID(),new Preview(id,card));}
        refresh(p);
        long finished=System.nanoTime();if(finished-started>100_000_000L)RealityMod.LOGGER.info("Building commit {}: validation={}ms storage={}ms view={}ms positions={}",op,(validated-started)/1_000_000,(saved-validated)/1_000_000,(finished-saved)/1_000_000,data.original().size());
        return switch(op){case "preview"->"已保存上一张卡并切换到此建筑，仅你本人可见；未开始录制或上传";case "capture"->"真实范围已导入此卡；上一张卡已保存并结束编辑，功能数据仍按坐标共享，未上传";case "record"->"已启用此卡编辑；修改自动保存到这张卡，未上传前只改草稿";default->"建筑已上传并启用；显示按卡变化，功能数据按坐标共享";};
    }
    private static void releaseEditors(String id){
        for(var user:new ArrayList<>(recording.keySet()))if(id.equals(recording.get(user))){endRecording(user);}
        previews.entrySet().removeIf(e->e.getValue().scene().equals(id));
    }
    private static JsonObject deleteCards(ServerPlayer p,JsonObject request,String id)throws Exception{
        var deletion=prepareDelete(p,request,id);var old=deletion.old;boolean all=deletion.all;var ids=deletion.cards;long expected=old==null?0:old.revision();
        if(old!=null){
            if(all)store.remove(id,expected);
            else{var draft=old.draft().removeCards(ids);var published=old.published()==null?null:old.published().removeCards(ids);boolean enabled=old.enabled()&&published!=null&&!ids.contains(old.published().config().entryCard())&&!published.config().entryCard().isEmpty();store.replace(id,expected,draft,published,enabled);}
        }
        return finishDelete(deletion);
    }
    private static Deletion prepareDelete(ServerPlayer p,JsonObject request,String id){
        UUID.fromString(id);long expected=request.get("expectedRevision").getAsLong();var old=store.get(id);
        if((old==null?0:old.revision())!=expected)throw new IllegalStateException("建筑记录已变化；先读取记录，再删除");
        if(recording.entrySet().stream().anyMatch(e->e.getValue().equals(id)&&!e.getKey().equals(p.getUUID()))||captures.values().stream().anyMatch(t->t.scene.equals(id)&&!t.player.equals(p.getUUID())))throw new IllegalStateException("其他创作者正在编辑这套建筑，请等其结束再删除");
        boolean all=request.has("all")&&request.get("all").getAsBoolean();var ids=new HashSet<String>();
        if(!all){if(!request.has("cardIds")||request.getAsJsonArray("cardIds").isEmpty()||request.getAsJsonArray("cardIds").size()>97)throw new IllegalArgumentException("请选择要删除的建筑卡");for(var raw:request.getAsJsonArray("cardIds")){String card=raw.getAsString();if(!card.equals("base"))UUID.fromString(card);ids.add(card);}}
        return new Deletion(p,id,old,all,Set.copyOf(ids),new java.util.concurrent.CompletableFuture<>());
    }
    private static JsonObject finishDelete(Deletion deletion){
        var p=deletion.player;String id=deletion.id;var old=deletion.old;boolean all=deletion.all;var ids=deletion.cards;
        if(all && importPresets!=null)importPresets.forget(id);
        var remaining=store.get(id);if(remaining==null||remaining.published()==null){for(var level:server.getAllLevels())BuildingNativeBackings.of(level).forget(level,id,BuildingSceneService::buildingEnabled);}else syncBackings(remaining.published(),null);backingsChanged();
        // Invalidate in-flight scans only after successful deletion; a failed disk write keeps the card intact.
        invalidateNativeBaseline(id);restoreErrors.remove(id);captures.entrySet().removeIf(e->e.getValue().scene.equals(id));
        for(var user:new ArrayList<>(recording.keySet()))if(id.equals(recording.get(user))&&(all||ids.contains(recordingCards.getOrDefault(user,""))||old!=null&&ids.contains(old.draft().config().entryCard()))){endRecording(user);captureMessages.remove(user);}
        previews.entrySet().removeIf(e->e.getValue().scene.equals(id)&&(all||ids.contains(e.getValue().card)));
        var players=new LinkedHashSet<ServerPlayer>(server.getPlayerList().getPlayers());players.add(p);for(var viewer:players)refresh(viewer);
        return response(p,"建筑卡已删除并停止已上传作用；真实世界和原有功能方块数据未修改，其余未上传修改没有发布");
    }
    private static void requireRuntimeReady(ServerPlayer p,BuildingScene.Recording data){
        for(var cell:data.cellKinds()){var state=parse(p.serverLevel(),cell.block());if(data.config().flow()==null)checkRecordable(state);}
    }
    /** Only already-applied buildings opt into live configuration; ordinary draft saves stay inert. */
    public static JsonArray draftSaved(ServerPlayer actor,JsonObject document){
        var notices=new JsonArray();if(store==null||document==null)return notices;
        var privateContent=document.getAsJsonObject("privateContent");var studio=privateContent==null?null:privateContent.getAsJsonObject("studio");
        if(studio==null||!studio.has("buildingScenes"))return notices;
        for(var raw:studio.getAsJsonArray("buildingScenes"))try{
            var object=raw.getAsJsonObject();var entry=store.get(object.get("id").getAsString());if(entry==null||entry.published()==null)continue;
            var config=JSON.fromJson(raw,BuildingScene.Config.class);if(config.equals(entry.draft().config()))continue;
            requireNotRestoring(config.id());if(object.has("pendingCopy"))throw new IllegalStateException("建筑复制尚未完成");
            validate(actor,config,true);var next=initializeBlankRanges(entry.draft().configure(config));
            // Blank ranges declare air immediately; imported ranges retain their capture requirement.
            for(String card:config.flow()==null?List.of(config.entryCard()):cardIds(config))if(!next.initialized(card))throw new IllegalStateException("范围已保存；请切换并编辑新范围完成初始化，当前运行建筑仍保留");
            validateBackings(next,null);store.recordLive(next,entry.revision());syncBackings(next,null);reconcileNativeBaselineConfig(entry.published().config(),config);
        }catch(Exception error){notices.add("建筑设置已保存草稿，未热更新："+error.getMessage());}
        return notices;
    }
    private static List<String> cardIds(BuildingScene.Config config){var ids=new ArrayList<String>();if(!config.rootRemoved())ids.add("base");for(var card:config.phases())ids.add(card.id());return ids;}
    private static BuildingScene.Recording initializeBlankRanges(BuildingScene.Recording data){
        for(String card:cardIds(data.config()))if(data.config().emptyCard(card))data=data.markInitialized(card);
        return data;
    }
    private static JsonObject response(ServerPlayer p,String message){
        var out=new JsonObject();out.addProperty("savePending",store.hasPendingWrites());out.addProperty("saveError",saveFailed);out.addProperty("message",message);out.addProperty("recording",recording.getOrDefault(p.getUUID(),""));out.addProperty("recordingCard",recordingCards.getOrDefault(p.getUUID(),""));var preview=previews.get(p.getUUID());out.addProperty("previewScene",preview==null?"":preview.scene);out.addProperty("previewCard",preview==null?"":preview.card);var rows=new JsonArray();
        out.addProperty("editingOriginal",originalEditors.contains(p.getUUID()));
        var external=BuildingExternalEdits.status(p);if(external!=null){out.add("externalEdit",external);out.addProperty("message",external.get("blocking").getAsBoolean()?"Axiom 正在分片处理："+external.get("pending").getAsInt()+" 批；准备完成后提交，随后自动保存":"Axiom 修改已取消，正在校正显示；可以切换或退出建筑卡");}
        var collaborators=new JsonArray();for(var entry:recording.entrySet()){var peer=server.getPlayerList().getPlayer(entry.getKey());if(peer==null)continue;var row=new JsonObject();row.addProperty("player",peer.getGameProfile().getName());row.addProperty("sceneId",entry.getValue());row.addProperty("cardId",recordingCards.getOrDefault(entry.getKey(),""));collaborators.add(row);}out.add("editors",collaborators);
        var task=captures.get(p.getUUID());
        if(task!=null){
            var progress=new JsonObject();
            progress.addProperty("visited",task.visited);
            progress.addProperty("total",task.total);
            long completed=task.completedSections();
            progress.addProperty("completedSections",completed);
            progress.addProperty("totalSections",task.totalSections);
            out.add("scan",progress);
            out.addProperty("message","正在导入建筑："+completed+" / "+task.totalSections+" 切片");
        }
        for(var entry:uploads.entrySet())if(entry.getValue().player().equals(p.getUUID())){var progress=new JsonObject();progress.addProperty("sceneId",entry.getKey());progress.addProperty("phase","saving");out.add("upload",progress);out.addProperty("message","建筑正在后台上传；完成前继续使用旧版本");break;}
        // Status reads never enumerate cells or count blocks; construction only needs save state.
        for(var entry:store.all()){
            var row=new JsonObject();var c=entry.draft().config();row.addProperty("id",c.id());if(entry.lastCopyId()!=null)row.addProperty("lastCopyId",entry.lastCopyId());row.addProperty("revision",entry.revision());row.addProperty("published",entry.published()!=null);row.addProperty("enabled",entry.enabled());
            List<String> active=recording.getOrDefault(p.getUUID(),"").equals(c.id())?List.of(editingCard(p,c)):preview!=null&&preview.scene.equals(c.id())?List.of(preview.card):entry.enabled()&&entry.published()!=null&&!originalEditors.contains(p.getUUID())&&entry.published().config().dimension().equals(p.level().dimension().location().toString())?entry.published().config().selectAll((domain,key)->value(p,domain,key)):List.of();
            row.add("recordedRanges",JSON.toJsonTree(entry.draft().initialized()));
            row.addProperty("dimension",c.dimension());
            row.addProperty("hasPlayChanges",entry.playing()!=null);row.addProperty("restoreError",restoreError(c.id()));row.addProperty("restorePending",restoring(c.id())&&restoreError(c.id()).isEmpty());row.add("activePhases",JSON.toJsonTree(active));row.addProperty("activePhase",active.isEmpty()?"":active.getFirst());row.addProperty("hasUnpublishedChanges",entry.draft()!=entry.published());rows.add(row);
        }out.add("entries",rows);return out;
    }
    private static List<BuildingCardSelection> selections(ServerPlayer p){
        return selections(p,(domain,key)->value(p,domain,key));
    }
    private static List<BuildingCardSelection> selections(ServerPlayer p,java.util.function.BiFunction<String,String,OptionalDouble> values){
        if(originalEditors.contains(p.getUUID())){if(p.hasPermissions(2)&&p.isCreative())return List.of();originalEditors.remove(p.getUUID());}
        var result=new ArrayList<BuildingCardSelection>();String edit=recording.get(p.getUUID()),dim=p.level().dimension().location().toString();
        if(!p.hasPermissions(2))previews.remove(p.getUUID());var preview=previews.get(p.getUUID());
        if(preview!=null){var entry=store.get(preview.scene);String card=preview.card;if(entry==null||!entry.draft().config().dimension().equals(dim)||!card.equals("base")&&entry.draft().config().phases().stream().noneMatch(phase->phase.id().equals(card))){previews.remove(p.getUUID());preview=null;}}
        for(var entry:store.all()){
            boolean personal=entry.draft().config().id().equals(edit),viewing=preview!=null&&preview.scene.equals(entry.draft().config().id());var data=personal||viewing?entry.draft():entry.enabled()?entry.active():null;
            if(data==null||!data.config().dimension().equals(dim))continue;
            if(personal||viewing){String card=personal?editingCard(p,data.config()):preview.card;if(!card.isEmpty()){data.config().boxFor(card);result.add(new BuildingCardSelection(data,card,true));}continue;}
            var cards=data.config().selectAll(values);
            // Keep the established single-result fast path. Multiple siblings own
            // only their own ranges, with exactly one shared entry backdrop below.
            if(cards.size()==1)result.add(new BuildingCardSelection(data,cards.getFirst(),false));
            else if(!cards.isEmpty()){
                for(String card:cards)result.add(new BuildingCardSelection(data,card,false,true));
                String first=data.config().entryCard();if(!first.isEmpty()&&!cards.contains(first))result.add(new BuildingCardSelection(data,first,false));
            }
        }
        // A single board already has ordered results and one entry backdrop. Split
        // inherited cells only when distinct boards compete for the same world.
        if(result.isEmpty()||result.stream().allMatch(s->s.data==result.getFirst().data))return result;
        var layers=new ArrayList<BuildingCardSelection>();
        for(var s:result){
            var first=s.data.config().entryCard();
            if(s.personalOverride||s.cardOnly||first.isEmpty()){layers.add(s);continue;}
            if(!first.equals(s.phase))layers.add(new BuildingCardSelection(s.data,s.phase,false,true));
            // A board's entry only fills holes left by its active branches. If
            // its authored priority is higher, exclude their coverage before
            // interleaving it with unrelated boards.
            int basePriority=s.data.config().priorityFor(first);
            var excluded=result.stream().filter(a->a.data==s.data&&!a.phase.equals(first)&&a.priority<basePriority)
                    .map(a->a.phase).toList();
            layers.add(new BuildingCardSelection(s.data,first,false,false,excluded));
        }
        layers.sort(Comparator.<BuildingCardSelection,Boolean>comparing(s->s.personalOverride).reversed()
                .thenComparing(Comparator.<BuildingCardSelection>comparingInt(s->s.priority).reversed())
                .thenComparing(s->s.data.config().id()));
        return layers;
    }
    /** Replace only edited coordinates. Unapplied drafts only update collaborators; applied snapshots update all affected viewers. */
    private static void refreshEditedCells(ServerPlayer editor,BuildingScene.Recording before,BuildingScene.Recording after,Set<BlockPos> positions){
        var players=new LinkedHashSet<ServerPlayer>(server.getPlayerList().getPlayers());players.add(editor);
        var edited=new BuildingPendingSet();edited.addAll(positions);
        for(var p:players){
            var v=views.get(p.getUUID());if(v==null){if(p==editor)refresh(p);continue;}
            if(v.selections.stream().noneMatch(s->s.data==before))continue;
            var selected=selections(p);boolean compatible=selected.size()==v.selections.size();
            for(int i=0;compatible&&i<selected.size();i++){var old=v.selections.get(i);var next=selected.get(i);compatible=(next.data==old.data||old.data==before&&next.data==after)&&next.phase.equals(old.phase)&&next.personalOverride==old.personalOverride&&next.cardOnly==old.cardOnly&&next.excluded.equals(old.excluded);}
            if(!compatible){refresh(p);continue;}
            for(var pos:positions){
                BlockState next=null;boolean legacy=false;String key=point(pos).key();
                for(var s:selected){var cell=s.lookup.apply(point(pos));if(cell==null)continue;
                    var state=parse(p.serverLevel(),cell.block());if(s.data.config().flow()==null&&protectedBlock(state))continue;next=state;legacy=s.data.config().flow()==null;break;}
                var old=v.blocks.get(pos);if(Objects.equals(old,next))continue;
                if(next==null){v.blocks.remove(pos);editableChunk(v,ChunkPos.asLong(pos)).remove(pos);}else{v.blocks.put(pos.immutable(),next);if(old==null)editableChunk(v,ChunkPos.asLong(pos)).add(pos.immutable());}
                if(legacy)v.legacy.add(pos.immutable());else v.legacy.remove(pos);v.pending.add(pos.immutable());
            }
            v.pending.prioritizeChanges(edited,p.blockPosition());v.scheduleDirty=true;
            v.renderRevision++;v.selections=List.copyOf(selected);enforceMenu(p,false);
        }
    }
    private static BuildingPendingSet editableChunk(View v,long chunk){if(v.ownedChunks.add(chunk)){var copy=new BuildingPendingSet();var old=v.chunks.get(chunk);if(old!=null)copy.addAll(old);v.chunks.put(chunk,copy);}return v.chunks.get(chunk);}
    public static void refresh(ServerPlayer p){
        syncNativeEditors();
        if(store==null||p.getServer()!=server)return;var v=views.computeIfAbsent(p.getUUID(),k->new View());String dim=p.level().dimension().location().toString();if(!v.dimension.equals(dim)){v.blocks=Map.of();v.snapshot=null;v.pending.clear();v.selections=List.of();v.chunks=Map.of();v.legacy=Set.of();v.dimension=dim;}
        var selected=selections(p);var columns=observedColumns(p,selected);if(selected.equals(v.selections)&&columns.equals(v.columns))return;
        boolean sameProjection=selected.size()==v.selections.size()&&columns.equals(v.columns);for(int i=0;sameProjection&&i<selected.size();i++)sameProjection=selected.get(i).data==v.selections.get(i).data&&selected.get(i).phase.equals(v.selections.get(i).phase)&&selected.get(i).cardOnly==v.selections.get(i).cardOnly&&selected.get(i).excluded.equals(v.selections.get(i).excluded);
        if(sameProjection){v.selections=List.copyOf(selected);return;}
        v.renderRevision++;
        var shared=rendered(p,selected,columns);var next=shared.blocks();
        v.legacy=new BuildingSetOverlay(shared.legacy());v.fullBuilds++;
        transitions.keySet().removeIf(Transition::stale);var transition=new Transition(v.snapshot,shared);var changes=transitions.get(transition);
        if(changes==null){changes=next.difference(v.snapshot==null?null:v.snapshot.blocks());transitions.put(transition,changes);while(transitions.size()>8)transitions.remove(transitions.keySet().iterator().next());}
        v.pending.addChunks(changes,watching.getOrDefault(p.getUUID(),Set.of()));if(v.blocks instanceof BuildingViewOverlay overlay)for(var pos:overlay.changedPositions())if(watching.getOrDefault(p.getUUID(),Set.of()).contains(ChunkPos.asLong(pos)))v.pending.add(pos);if(v.snapshot!=null)v.pending.inheritRanks(v.snapshot.blocks::rank);v.snapshot=shared;v.blocks=new BuildingViewOverlay(next);v.selections=List.copyOf(selected);v.columns=columns;
        v.chunks=new HashMap<>(shared.chunks());v.ownedChunks.clear();var backings=BuildingNativeBackings.of(p.serverLevel());for(var pos:backings.positions())if(backings.installed(pos))v.pending.add(pos);v.scheduleDirty=true;enforceMenu(p,false);
    }
    private static void sortPending(ServerPlayer player,View view){
        view.scheduleDirty=false;
        if(view.order==null)view.pending.prioritize(player.blockPosition(),view.pending.size()>=1_000_000?BuildingTransferTuning.pendingOrder():BuildingPendingSet.Order.DISTANCE);
        else view.pending.prioritize(player.blockPosition(),view.order,s->view.snapshot==null?com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST:view.snapshot.blocks.rank(s));
        view.scheduleMotion.sorted(player.blockPosition(),server.getTickCount());
    }
    /** Send hints before the associated USE/native packets. A missing hint never changes
     * contents; old peers continue the existing protocol. Each generation announces each rank once. */
    private static boolean announceOrder(ServerPlayer player,View view,List<SectionPos> sections){
        if(view.order==null||!player.connection.hasChannel(com.reality.neoforge.network.creator.BuildingPriorityPayload.TYPE))return true;
        orderVersion(view);
        var rows=new ArrayList<com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.Entry>();
        for(var section:sections){int rank=view.pending.rank(section);if(!Objects.equals(view.announcedRanks.get(section),rank))rows.add(new com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.Entry(section.asLong(),rank));}
        if(rows.isEmpty())return true;
        var message=new com.reality.neoforge.network.creator.BuildingLayerPriorityPayload(player.level().dimension().location(),view.scheduleVersion,rows);
        net.minecraft.network.protocol.common.custom.CustomPacketPayload packet =
                player.connection.hasChannel(com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.TYPE)?message:message.legacy();
        int budget=message.budgetBytes();
        if(view.anySky && view.skyVersion==view.scheduleVersion && player.connection.hasChannel(com.reality.neoforge.network.creator.BuildingSkyOrderPayload.TYPE)){
            byte[] proofs=new byte[(rows.size()+3)/4]; boolean any=false;
            for(int i=0;i<rows.size();i++){
                var row=rows.get(i);
                int owner=view.snapshot==null?-1:view.snapshot.blocks.rank(SectionPos.of(row.section()));
                if(owner<0 || owner>=view.skyIndices.length || view.skyIndices[owner]==null)continue;
                int flags=view.skyIndices[owner].get(row.section());
                proofs[i>>>2]|=(byte)(flags<<((i&3)*2));
                any|=flags!=0;
            }
            if(any){packet=new com.reality.neoforge.network.creator.BuildingSkyOrderPayload(message,proofs);budget+=proofs.length;}
        }
        if(!BuildingCacheServer.reserveScheduling(player,budget))return false;
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,packet);
        for(var row:rows)view.announcedRanks.put(SectionPos.of(row.section()),row.rank());
        while(view.announcedRanks.size()>65536)view.announcedRanks.remove(view.announcedRanks.keySet().iterator().next());
        return true;
    }
    private static void orderVersion(View view){
        if(view.scheduleSource!=view.renderRevision){
            view.scheduleSource=view.renderRevision;view.scheduleVersion=++nextRenderSequence;
            view.announcedRanks.clear();
        }
    }
    /** A migrated PAK can finish after the final structural packet. Announce its
     * sparse certificates even for unchanged, already-visible geometry. A slow
     * receiver resumes at its cursor, without delaying structure placement. */
    private static void publishDarkSky(ServerPlayer player,View view){
        if(darkSky==null||view.snapshot==null||view.order==null
                ||!player.connection.hasChannel(com.reality.neoforge.network.creator.BuildingSkyOrderPayload.TYPE))return;
        orderVersion(view);
        long generation=darkSky.generation();
        if(view.skyGeneration!=generation||view.skyVersion!=view.scheduleVersion){
            view.skyGeneration=generation;view.skyVersion=view.scheduleVersion;view.skyLayer=view.skyCursor=0;
            view.skyIndices=new BuildingDarkSkyPresets.Index[view.selections.size()];view.anySky=false;
            for(int i=0;i<view.selections.size();i++){
                var selected=view.selections.get(i);
                if(selected.excluded.isEmpty())view.skyIndices[i]=darkSky.index(selected.data,selected.phase);
                view.anySky|=view.skyIndices[i]!=null;
            }
        }
        if(!view.anySky || view.skyLayer>=view.skyIndices.length)return;
        int layer=view.skyLayer,cursor=view.skyCursor,entries=0,examined=0;
        var watched=watching.getOrDefault(player.getUUID(),Set.of());
        var rows=new ArrayList<com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.Entry>();
        byte[] proofs=new byte[256];
        while(layer<view.selections.size() && examined<1024){
            var index=view.skyIndices[layer];
            if(index==null||cursor>=index.keys.length){layer++;cursor=0;continue;}
            long key=index.keys[cursor];int flags=index.flags[cursor++];examined++;
            var section=SectionPos.of(key);
            if(!watched.contains(ChunkPos.asLong(section.x(),section.z()))||view.snapshot.blocks.rank(section)!=layer)continue;
            int rank=view.announcedRanks.getOrDefault(section,layer);
            rows.add(new com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.Entry(key,rank));
            proofs[entries>>>2]|=(byte)(flags<<((entries&3)*2));entries++;
        }
        if(entries>0){
            var message=new com.reality.neoforge.network.creator.BuildingLayerPriorityPayload(player.level().dimension().location(),view.scheduleVersion,rows);
            int bytes=(entries+3)/4;
            if(!BuildingCacheServer.reserveScheduling(player,message.budgetBytes()+bytes))return;
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                    new com.reality.neoforge.network.creator.BuildingSkyOrderPayload(message,Arrays.copyOf(proofs,bytes)));
        }
        view.skyLayer=layer;view.skyCursor=cursor;
    }
    private static Set<Long> observedColumns(ServerPlayer player,List<BuildingCardSelection> selected){
        if(selected.stream().noneMatch(s->s.data.config().emptyCard(s.phase)||s.data.config().emptyCard(s.data.config().entryCard().isEmpty()?s.phase:s.data.config().entryCard())))return Set.of();
        var columns=new HashSet<>(watching.getOrDefault(player.getUUID(),Set.of()));
        var here=player.chunkPosition();if(player.serverLevel().getChunkSource().getChunkNow(here.x,here.z)!=null)columns.add(here.toLong());
        var level=player.serverLevel();
        columns.removeIf(column->{var chunk=new ChunkPos(column);return selected.stream().noneMatch(s->s.data.needsObservedColumn(s.phase,chunk.x,chunk.z,level.getMinSection(),level.getMaxSection()));});
        // This method exclusively owns the set. Keep its hash buckets: copying
        // packed chunk longs into SetN creates long collision chains on grids.
        // Callers receive a stable, read-only snapshot, never the watching set.
        return Collections.unmodifiableSet(columns);
    }
    private static Rendered rendered(ServerPlayer p,List<BuildingCardSelection> selected,Set<Long> columns){
        // Ordering already includes personal priority; the boolean itself does not change pixels.
        var key=new RenderKey(selected.stream().map(s->new BuildingCardSelection(s.data,s.phase,false,s.cardOnly,s.excluded)).toList(),columns);var cached=rendered.get(key);if(cached!=null)return cached;
        var level=p.serverLevel();
        var sections=new HashSet<BuildingScene.Pos>();
        // Already stored layers can overlap an unobserved blank layer. Include their
        // section descriptors so a lower indexed card never bypasses higher implicit air.
        for(var selection:selected)for(String section:selection.data.storedSections())sections.add(BuildingScene.Pos.parse(section));
        for(long column:columns){var chunk=new ChunkPos(column);for(int y=level.getMinSection();y<level.getMaxSection();y++)sections.add(new BuildingScene.Pos(chunk.x,y,chunk.z));}
        var next=new BuildingProjectionMap(selected.stream().map(s->s.cardOnly?s.data.cardProjectionSlices(s.phase,sections):s.data.entryBackdrop(s.phase,sections,s.excluded)).toList(),selected.stream().map(s->s.data.config().flow()==null).toList(),text->parse(level,text),BuildingSceneService::protectedBlock);
        var result=new Rendered(next,next.legacy(),Collections.unmodifiableMap(next.chunks()));
        if(next.estimatedCells()<=RENDER_CACHE_CELLS){rendered.put(key,result);renderedCells+=next.estimatedCells();while(rendered.size()>8||renderedCells>RENDER_CACHE_CELLS){var it=rendered.entrySet().iterator();renderedCells-=it.next().getValue().blocks().estimatedCells();it.remove();}}
        return result;
    }
    /** Server collision/selection uses the same per-player view as the vanilla network projection. */
    private static BlockState projected(ServerPlayer p,View view,BlockPos pos){
        var state=view.blocks.get(pos);if(state!=null)return state;
        // Interactions may precede the watch notification. Resolve the declared
        // card at this coordinate without loading or expanding its entire range.
        for(var selected:view.selections){var cell=selected.lookup.apply(point(pos));if(cell!=null){var value=parse(p.serverLevel(),cell.block());if(selected.data.config().flow()!=null||!protectedBlock(value))return value;}}
        return null;
    }
    public static BlockState visual(ServerPlayer p,BlockPos pos,BlockState actual){if(store==null||p.getServer()!=server)return actual;var original=BuildingNativeBackings.of(p.serverLevel()).original(pos,actual);var v=views.get(p.getUUID());if(v==null||!v.dimension.equals(p.level().dimension().location().toString()))return original;var target=projected(p,v,pos);if(target==null)return original;if(reserved(p,pos,actual))return actual;return target.getBlock()==actual.getBlock()&&BuildingSceneBlocks.shared(actual)?actual:target;}
    public static boolean managed(ServerPlayer p,BlockPos pos){var v=views.get(p.getUUID());return v!=null&&v.dimension.equals(p.level().dimension().location().toString())&&projected(p,v,pos)!=null&&!reserved(p,pos,actual(p.serverLevel(),pos));}
    /** Read-only alternate card selection. Only a published lens supplies overrides;
     * the ordinary player's section data, collisions and interactions stay separate. */
    public static final class PeekView {
        private final ServerPlayer player;
        private final List<BuildingCardSelection> ordinary, alternate;
        private final com.reality.core.creator.media.CanvasPeek profile;
        private PeekView(ServerPlayer player,com.reality.core.creator.media.CanvasPeek profile){
            this.player=player;this.profile=profile;
            if(store==null||player.getServer()!=server||profile.values().isEmpty()){ordinary=alternate=List.of();return;}
            ordinary=selections(player);
            alternate=selections(player,(domain,key)->{
                if(domain.equals("world")||domain.equals("player")){
                    String id=VariableId.parse(key).toString();
                    for(var v:profile.values())if(v.domain().name().equalsIgnoreCase(domain)&&v.variable().equals(id))return OptionalDouble.of(v.value());
                }
                return value(player,domain,key);
            });
        }
        public Object signature(){return List.of(ordinary,alternate);}
        public boolean differs(){return !ordinary.equals(alternate);}
        private static boolean intersects(BuildingScene.Box b,SectionPos s){
            return b.min().x()<=s.maxBlockX()&&b.max().x()>=s.minBlockX()&&b.min().y()<=s.maxBlockY()&&b.max().y()>=s.minBlockY()&&b.min().z()<=s.maxBlockZ()&&b.max().z()>=s.minBlockZ();
        }
        private static List<BuildingCardSelection> local(List<BuildingCardSelection> all,SectionPos section){
            return all.stream().filter(s->{var c=s.data.config();String first=c.entryCard();
                return intersects(c.boxFor(s.phase),section)||!s.cardOnly&&!first.isEmpty()&&intersects(c.boxFor(first),section);
            }).toList();
        }
        private static BlockState selected(ServerPlayer p,List<BuildingCardSelection> list,BlockPos pos,BlockState actual,
                BlockState original,com.reality.core.creator.media.CanvasPeek peek){
            var point=point(pos);
            for(var s:list){
                var cell=s.lookup.apply(point);if(cell==null)continue;
                var target=parse(p.serverLevel(),cell.block());
                if(s.data.config().flow()==null&&protectedBlock(target))continue;
                if(actual.is(BuildingSceneBlocks.PRESERVED)||s.data.config().flow()==null&&protectedBlock(actual))return actual;
                if(actual.getBlock() instanceof BlueprintBlock&&p.serverLevel().getBlockEntity(pos) instanceof com.reality.neoforge.item.blueprint.BlueprintBlockEntity block){
                    var d=block.definition().orElse(null);
                    if(d!=null){var ctx=block.context(p,d);if(d.canvas().select("","",peek==null?ctx:peek.view(ctx)).priority()>=s.priorityAt(point))return actual;}
                }else{
                    var lifecycle=RealityMod.getInstance().getRuleLifecycleManager();
                    var rules=lifecycle==null?null:lifecycle.getPublishService().map(ps->ps.getPublishedRuleSet()).orElse(null);
                    if(rules!=null&&!rules.rules().isEmpty()){
                        var t=new com.reality.neoforge.target.NeoForgeTargetAdapter().fromBlock(p.level(),pos,actual);
                        if(rules.rules().stream().anyMatch(r->r.enabled()&&r.priority()>=s.priorityAt(point)&&r.propertyOverrides().containsKey("visual_block")&&r.target().matches(t)))return actual;
                    }
                }
                return target.getBlock()==actual.getBlock()&&BuildingSceneBlocks.shared(actual)?actual:target;
            }
            return original;
        }
        public BlockState at(BlockPos pos,BlockState actual){
            return selected(player,alternate,pos,actual,BuildingNativeBackings.of(player.serverLevel()).original(pos,actual),profile);
        }
        /** 0 follows the ordinary client terrain. A positive ID includes explicit air. */
        public int[] difference(SectionPos section){
            var level=player.serverLevel();
            if(!differs()||section.y()<level.getMinSection()||section.y()>=level.getMaxSection())return new int[0];
            var before=local(ordinary,section);var after=local(alternate,section);if(before.equals(after))return new int[0];
            var column=new ChunkPos(section.x(),section.z());
            // After reopening the scene store, vanilla may already have sent this column.
            if(!watching.getOrDefault(player.getUUID(),Set.of()).contains(column.toLong())
                    &&!level.getChunkSource().chunkMap.getPlayers(column,false).contains(player))return new int[0];
            var chunk=level.getChunkSource().getChunkNow(section.x(),section.z());if(chunk==null)return new int[0];
            var backings=BuildingNativeBackings.of(level);var pos=new BlockPos.MutableBlockPos();int[] result=null;
            for(int i=0;i<4096;i++){
                pos.set(section.minBlockX()+(i&15),section.minBlockY()+(i>>>8),section.minBlockZ()+((i>>>4)&15));
                var actual=chunk.getBlockState(pos);var original=backings.original(pos,actual);
                var b=selected(player,after,pos,actual,original,profile);
                if(b==selected(player,before,pos,actual,original,null))continue;
                if(result==null)result=new int[4096];
                result[i]=Block.getId(b)+1;
            }
            return result==null?new int[0]:result;
        }
    }
    public static PeekView peekView(ServerPlayer player,com.reality.core.creator.media.CanvasPeek profile){return new PeekView(player,profile);}
    // 只在当前调用栈临时提供观察者视图；嵌套调用恢复前一层，异常也必须清理，不能泄漏到其他玩家。
    // READ_VIEW 不会自动传播到异步线程；后台计算应显式传不可变视图快照。
    public static <T> T reading(ServerPlayer p,Supplier<T> call){var previous=READ_VIEW.get();READ_VIEW.set(p);try{return call.get();}finally{if(previous==null)READ_VIEW.remove();else READ_VIEW.set(previous);}}
    public static BlockState scoped(Level level,BlockPos pos,BlockState original){var p=READ_VIEW.get();return p!=null&&p.level()==level?visual(p,pos,original):original;}
    /** Do not mutate shared broadcast packets: each recipient receives a separate immutable copy. */
    // 按接收者投影，禁止直接改共享广播包；同一坐标在不同玩家视图中可能是不同状态。
    public static Packet<?> project(ServerPlayer p,Packet<?> packet){
        if(packet instanceof ClientboundLevelChunkWithLightPacket chunk)BuildingCacheServer.invalidateColumn(p,chunk.getX(),chunk.getZ());
        if(packet instanceof ClientboundBlockUpdatePacket update)BuildingCacheServer.invalidate(p,SectionPos.of(update.getPos()));
        if(packet instanceof ClientboundSectionBlocksUpdatePacket update){var notified=new HashSet<SectionPos>();update.runUpdates((pos,state)->{var section=SectionPos.of(pos);if(notified.add(section))BuildingCacheServer.invalidate(p,section);});}
        var v=views.get(p.getUUID());if(v==null||v.selections.isEmpty()&&BuildingNativeBackings.of(p.serverLevel()).positions().isEmpty()||!v.dimension.equals(p.level().dimension().location().toString()))return packet;
        if(packet instanceof ClientboundBlockUpdatePacket update){var pos=update.getPos();var real=v.blocks.containsKey(pos)||BuildingNativeBackings.of(p.serverLevel()).installed(pos)?actual(p.serverLevel(),pos):null;var state=real==null?update.getBlockState():visual(p,pos,real);return state==update.getBlockState()?packet:new ClientboundBlockUpdatePacket(pos,state);}
        if(packet instanceof ClientboundSectionBlocksUpdatePacket update){var changes=new LinkedHashMap<BlockPos,BlockState>();boolean[] changed={false};update.runUpdates((pos,state)->{var real=v.blocks.containsKey(pos)||BuildingNativeBackings.of(p.serverLevel()).installed(pos)?actual(p.serverLevel(),pos):null;var projected=real==null?state:visual(p,pos,real);changed[0]|=projected!=state;changes.put(pos.immutable(),projected);});return changed[0]?packet(changes):packet;}
        // Hidden native data/events are cancelled by the packet mixin.
        return packet;
    }
    private static Packet<?> entityPacket(ServerPlayer p,BlockPos pos)throws Exception{
        var entity=p.serverLevel().getBlockEntity(pos);
        return entity==null?null:ClientboundBlockEntityDataPacket.create(entity); // Native public updateTag only, NEVER full inventory NBT.
    }
    private static ClientboundSectionBlocksUpdatePacket packet(Map<BlockPos,BlockState> changes){
        var buffer=new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());try{var section=SectionPos.of(changes.keySet().iterator().next());buffer.writeLong(section.asLong());buffer.writeVarInt(changes.size());changes.forEach((pos,state)->buffer.writeVarLong(((long)Block.getId(state)<<12)|(SectionPos.sectionRelativePos(pos)&4095L)));return ClientboundSectionBlocksUpdatePacket.STREAM_CODEC.decode(buffer);}finally{buffer.release();}
    }
    /** Per-viewer counters survive all protocol batches in the same server tick. */
    private static final class DispatchTurn {
        final ServerPlayer player;
        // Receipts and completed encoder jobs are consumed on the server thread.
        // Retrying a blocked section before yielding this tick just repeats its lookup.
        final Set<SectionPos> deferred=new HashSet<>();
        int bulkSent;
        int nativeLeft=com.reality.neoforge.network.creator.BuildingSceneLightPayload.MAX_BATCH;
        DispatchTurn(ServerPlayer player){this.player=player;}
    }
    private static boolean sendPending(DispatchTurn turn){
        var p=turn.player;
        var v=views.get(p.getUUID());if(v==null||p.connection==null)return false;var watched=watching.getOrDefault(p.getUUID(),Set.of());var sections=new LinkedHashMap<SectionPos,Map<BlockPos,BlockState>>();var light=new LinkedHashMap<BlockPos,Boolean>();
        var traceFlow=BuildingFlowTrace.active()?BuildingCacheServer.flowDiagnostics(p):null;
        var traceBefore=BuildingFlowTrace.active()?BuildingCacheServer.bulkDiagnostics(p):null;
        var trace=traceFlow==null?null:BuildingFlowTrace.tick("SERVER",v.pending.size(),traceFlow.ready(),traceFlow.workerQueued());
        boolean renderFence=p.connection.hasChannel(com.reality.neoforge.network.creator.BuildingRenderBoundary.TYPE);
        if(renderFence&&!v.pending.isEmpty()&&(!v.renderOpen||v.sentRenderRevision!=v.renderRevision)){
            v.renderOpen=true;v.sentRenderRevision=v.renderRevision;v.renderSequence=++nextRenderSequence;
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,new com.reality.neoforge.network.creator.BuildingRenderBoundary(p.level().dimension().location(),v.renderSequence,true));
        }
        int before=v.pending.size(),nativeCells=0,visited=0;
        // Large sparse structures should not become thousands of synchronous
        // per-cell plans just because their occupied cells straddle many sections.
        boolean largeBatch=v.pending.size()>=BuildingBulkSection.LARGE_BATCH_CELLS;
        int bulkMinimum=largeBatch?BuildingBulkSection.LARGE_BATCH_SECTION_CELLS:BuildingBulkSection.MIN_CELLS;
        var layerPreparing=new HashSet<SectionPos>();
        // Group disconnected sections in one bounded window. Preparing work retains its
        // priority without blocking ready sections or expanding millions of coordinates.
        var schedulingWindow=v.pending.leadingSections(BuildingBulkSection.WINDOW,p.blockPosition(),v.order);
        if(!announceOrder(p,v,schedulingWindow)){
            if(trace!=null){trace.serverTick=server.getTickCount();trace.bytes=1;trace.pendingAfter=before;trace.finish();}
            return false;
        }
        try { for(var next:schedulingWindow){
            if(turn.deferred.contains(next))continue;
            visited++;
            if(!watched.contains(ChunkPos.asLong(next.x(),next.z()))){v.pending.removeSection(next);continue;}
            if(v.pending.sectionSize(next)>=bulkMinimum){
                var result=BuildingCacheServer.useBulk(p,next,v.pending.sectionMask(next),BuildingBulkSection.SEND_PER_TICK==0||turn.bulkSent<BuildingBulkSection.SEND_PER_TICK,largeBatch);
                if(result==BuildingCacheServer.ComposeResult.APPLIED||result==BuildingCacheServer.ComposeResult.APPLIED_AIR){v.pending.removeSection(next);if(result==BuildingCacheServer.ComposeResult.APPLIED)turn.bulkSent++;continue;}
                if(result==BuildingCacheServer.ComposeResult.PREPARING){turn.deferred.add(next);continue;}
            }
            if(v.pending.sectionSize(next)>=BuildingCacheServer.MIN_CACHE_CELLS){
                var result=BuildingCacheServer.useOrCompose(p,next,v.pending.sectionMask(next));
                if(result==BuildingCacheServer.ComposeResult.APPLIED){v.pending.removeSection(next);continue;}
                if(result==BuildingCacheServer.ComposeResult.PREPARING)layerPreparing.add(next);
            }
            while(v.pending.sectionSize(next)>0&&nativeCells<turn.nativeLeft){
                var pos=v.pending.pollSection(next);nativeCells++;
                var state=actual(p.serverLevel(),pos);if(state!=null){var shown=visual(p,pos,state);sections.computeIfAbsent(next,k->new LinkedHashMap<>()).put(pos,shown);light.put(pos,shown!=state||managed(p,pos));}
            }
            if(nativeCells>=turn.nativeLeft)break;
        }
        } finally { BuildingCacheServer.flushAirBatch(p); }
        for(var entry:sections.entrySet())if(!layerPreparing.contains(entry.getKey())&&BuildingCacheServer.useOrOffer(p,entry.getKey(),entry.getValue(),light))entry.getValue().keySet().forEach(light::remove);else p.connection.send(packet(entry.getValue()));
        for(var map:sections.values())for(var e:map.entrySet())if(e.getValue().hasBlockEntity())try{var data=entityPacket(p,e.getKey());if(data!=null)p.connection.send(data);}catch(Exception error){RealityMod.LOGGER.warn("Native block data refresh failed at {}",e.getKey(),error);}
        if(!light.isEmpty())net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,new com.reality.neoforge.network.creator.BuildingSceneLightPayload(p.level().dimension().location(),light));
        if(renderFence&&v.renderOpen&&v.pending.isEmpty()){
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,new com.reality.neoforge.network.creator.BuildingRenderBoundary(p.level().dimension().location(),v.renderSequence,false));
            v.renderOpen=false;
        }
        turn.nativeLeft-=nativeCells;
        // Another viewer gets a turn between batches. A blocked frontier must yield
        // until the next tick can accept completions, credits or transport tokens.
        boolean advance=!v.pending.isEmpty()&&v.pending.size()<before&&turn.nativeLeft>0;
        if(trace!=null){
            var after=BuildingCacheServer.bulkDiagnostics(p);
            trace.serverTick=server.getTickCount();trace.repeatInTick=advance;
            trace.pendingAfter=v.pending.size();trace.inspected=visited;trace.completed=(int)(after.sent()-traceBefore.sent());
            trace.slots=after.waitSlots()-traceBefore.waitSlots();trace.window=after.waitWindow()-traceBefore.waitWindow();
            trace.bytes=after.waitBytes()-traceBefore.waitBytes();trace.limit=after.sendLimit()-traceBefore.sendLimit();
            trace.compute=after.waitCompute()-traceBefore.waitCompute();
            trace.readyAfter=BuildingCacheServer.flowDiagnostics(p).ready();trace.finish();
        }
        return advance;
    }
    private static void dispatchFailed(ServerPlayer player,Exception error){
        var view=views.computeIfAbsent(player.getUUID(),key->new View());
        view.retryTick=server.getTickCount()+100;
        String message=error.toString();
        if(!message.equals(view.lastError))RealityMod.LOGGER.error("Building scene update failed for {}; original world unchanged",player.getUUID(),error);
        view.lastError=message;
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        if(server!=event.getServer())return;
        com.reality.common.creator.building.BuildingDecodedCache.budget(BuildingMemoryConfig.bytes());
        pollLoading();if(store==null)return;
        BuildingCacheServer.tick();
        syncNativeEditors();
        // ChunkEvent.Load can precede registration in ServerChunkCache. Reconcile next tick,
        // never load another chunk and never scan its structural cells.
        long backingDeadline=System.nanoTime()+2_000_000L;
        for(int n=0;n<32&&!loadedBackings.isEmpty()&&(n==0||System.nanoTime()<backingDeadline);n++){
            var loaded=loadedBackings.iterator();var chunk=loaded.next();loaded.remove();
            try{refreshLoadedBackings(chunk);}catch(RuntimeException error){RealityMod.LOGGER.error("Building loaded-column reconciliation failed; existing functional data retained: "+new ChunkPos(chunk.chunk()),error);}
        }
        long deadline=System.nanoTime()+4_000_000L;
        for(var task:List.copyOf(captures.values())){
            if(System.nanoTime()>=deadline)break;var p=server.getPlayerList().getPlayer(task.player);
            if(p==null){captures.remove(task.player);continue;}
            try{if(advanceCapture(task,p,4096,deadline)){captures.remove(task.player);captureMessages.put(task.player,task.commit());}}
            catch(Exception e){captures.remove(task.player);String message="建筑操作未完成，原卡片保留："+e.getMessage();captureMessages.put(task.player,message);p.sendSystemMessage(Component.literal(message));RealityMod.LOGGER.warn("Building capture cancelled without committing partial snapshot",e);}
        }
        for(var level:server.getAllLevels())BuildingPlaySnapshots.of(level).tick(level,id->{var entry=store.get(id);return entry!=null&&entry.enabled()&&entry.published()!=null&&entry.published().config().dimension().equals(level.dimension().location().toString())&&!restores.containsKey(id)&&!recording.containsValue(id)?entry.published():null;});
        BuildingExternalEdits.tick(server);
        try{pollSaving();if(server.getTickCount()%40==0&&!saveFailed)store.flushAsync();}catch(Exception e){RealityMod.LOGGER.error("Building autosave failed; dirty snapshots retained for retry",e);for(var id:recording.keySet()){var p=server.getPlayerList().getPlayer(id);if(p!=null)p.sendSystemMessage(Component.literal("建筑录制保存失败，已暂停新增改动；请勿关闭服务器，在编辑器读取记录以重试。"));}}
        var online=server.getPlayerList().getPlayers();
        var turns=new ArrayDeque<DispatchTurn>();
        for(int index=0;index<online.size();index++){var p=online.get((index+Math.floorMod(server.getTickCount(),online.size()))%online.size());
            if(recording.containsKey(p.getUUID())&&(!p.hasPermissions(2)||!editingMode(p))){endRecording(p.getUUID());}
            var v=views.get(p.getUUID());if(v!=null&&server.getTickCount()<v.retryTick)continue;
            try{
                if(v==null||v.order==null||server.getTickCount()>=v.nextOrderPoll){var order=BuildingScheduling.poll(p);if(order!=null){
                    var current=views.computeIfAbsent(p.getUUID(),k->new View());
                    current.nextOrderPoll=server.getTickCount()+20;
                    if(current.order!=order){current.order=order;current.scheduleSource=-1;current.scheduleDirty=true;}
                }}
                if(server.getTickCount()%5==0||pendingWatchedColumns.containsKey(p.getUUID()))refresh(p);
                queueWatchedColumns(p);
                var currentView=views.get(p.getUUID());
                if(currentView!=null){
                    if(!currentView.pending.isEmpty()&&currentView.scheduleMotion.shouldReorder(currentView.order,p.blockPosition(),server.getTickCount()))currentView.scheduleDirty=true;
                    if(currentView.scheduleDirty)sortPending(p,currentView);
                    publishDarkSky(p,currentView);
                }
                enforceMenu(p,false);
                if(currentView!=null&&(!currentView.pending.isEmpty()||currentView.renderOpen))turns.addLast(new DispatchTurn(p));
                else if(currentView!=null)currentView.lastError="";
            }catch(Exception e){dispatchFailed(p,e);}
        }
        while(!turns.isEmpty()){
            var turn=turns.removeFirst();
            try{
                if(sendPending(turn))turns.addLast(turn);
                else {var view=views.get(turn.player.getUUID());if(view!=null)view.lastError="";}
            }
            catch(Exception e){dispatchFailed(turn.player,e);}
        }
    }
    @SubscribeEvent public static void sent(ChunkWatchEvent.Sent e){
        if(server==null||e.getPlayer().getServer()!=server||e.getPlayer().level()!=e.getLevel())return;
        var player=e.getPlayer().getUUID();long column=e.getPos().toLong();
        watching.computeIfAbsent(player,k->new HashSet<>()).add(column);
        pendingWatchedColumns.computeIfAbsent(player,k->new HashSet<>()).add(column);loadedBackings.add(new LoadedSection(e.getPlayer().serverLevel(),column));
    }
    private static void queueWatchedColumns(ServerPlayer player){
        var columns=pendingWatchedColumns.get(player.getUUID());var view=views.get(player.getUUID());
        if(columns==null||view==null)return;
        var watched=watching.getOrDefault(player.getUUID(),Set.of());
        var backings=BuildingNativeBackings.of(player.serverLevel());
        for(long column:columns){
            if(!watched.contains(column))continue;
            var positions=view.chunks.get(column);
            if(positions!=null)view.pending.addAll(positions);
            view.pending.addAll(backings.positions(column));
        }
        pendingWatchedColumns.remove(player.getUUID());
        view.scheduleDirty=true;
    }
    @SubscribeEvent public static void loaded(net.neoforged.neoforge.event.level.ChunkEvent.Load e){if(server==null||!(e.getLevel() instanceof ServerLevel level)||level.getServer()!=server)return;loadedBackings.add(new LoadedSection(level,e.getChunk().getPos().toLong()));}
    @SubscribeEvent public static void unloaded(net.neoforged.neoforge.event.level.ChunkEvent.Unload e){if(e.getLevel() instanceof ServerLevel level)loadedBackings.remove(new LoadedSection(level,e.getChunk().getPos().toLong()));}
    @SubscribeEvent public static void unwatch(ChunkWatchEvent.UnWatch e){var chunks=watching.get(e.getPlayer().getUUID());if(chunks!=null){chunks.remove(e.getPos().toLong());pendingWatchedColumns.computeIfAbsent(e.getPlayer().getUUID(),k->new HashSet<>()).remove(e.getPos().toLong());}var view=views.get(e.getPlayer().getUUID());if(view!=null)view.pending.removeChunk(e.getPos().x,e.getPos().z);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){BuildingCardInventories.logout(e.getEntity().getUUID());BuildingScheduling.remove(e.getEntity().getUUID());originalEditors.remove(e.getEntity().getUUID());captures.remove(e.getEntity().getUUID());captureMessages.remove(e.getEntity().getUUID());endRecording(e.getEntity().getUUID());previews.remove(e.getEntity().getUUID());views.remove(e.getEntity().getUUID());watching.remove(e.getEntity().getUUID());pendingWatchedColumns.remove(e.getEntity().getUUID());interactions.remove(e.getEntity().getUUID());menus.remove(e.getEntity().getUUID());}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e){originalEditors.remove(e.getEntity().getUUID());captures.remove(e.getEntity().getUUID());captureMessages.remove(e.getEntity().getUUID());previews.remove(e.getEntity().getUUID());views.remove(e.getEntity().getUUID());watching.remove(e.getEntity().getUUID());pendingWatchedColumns.remove(e.getEntity().getUUID());endRecording(e.getEntity().getUUID());interactions.remove(e.getEntity().getUUID());menus.remove(e.getEntity().getUUID());}
    static BuildingSceneStore.Entry recording(ServerPlayer p,BlockPos pos){if(!p.hasPermissions(2)||!p.isCreative()||store==null)return null;var id=recording.get(p.getUUID());var e=id==null?null:store.get(id);return e!=null&&e.draft().config().dimension().equals(p.level().dimension().location().toString())&&e.draft().config().boxFor(editingCard(p,e.draft().config())).contains(point(pos))?e:null;}
    private static void checkRecordable(BlockState state){if(protectedBlock(state))throw new IllegalArgumentException("功能方块不参与建筑状态；保留原物、原内容和运行逻辑，需要修改请结束录制后单独编辑");}
    public static boolean externalRecording(ServerPlayer p){return server==p.getServer()&&recording.containsKey(p.getUUID());}
    public static boolean externalLocked(ServerPlayer p){return server==p.getServer()&&(recording.containsKey(p.getUUID())||previews.containsKey(p.getUUID()));}
    public static void externalCorrect(ServerPlayer p,Collection<BlockPos> positions){var view=views.get(p.getUUID());if(view!=null){view.pending.addAll(positions);view.scheduleDirty=true;}}
    public static void externalCorrectSection(ServerPlayer p,BlockPos section){var view=views.get(p.getUUID());if(view!=null){view.pending.addSection(SectionPos.of(section.getX(),section.getY(),section.getZ()));view.scheduleDirty=true;}}
    static BuildingExternalEdits.Target externalTarget(ServerPlayer p){
        if(!externalRecording(p)||store==null)return null;var entry=store.get(recording.get(p.getUUID()));if(entry==null)return null;
        return new BuildingExternalEdits.Target(entry.draft().config().id(),editingCard(p,entry.draft().config()),entry.draft().config().dimension());
    }
    static BuildingSceneStore.Entry externalEntry(ServerPlayer p,BuildingExternalEdits.Target target){
        ready(p);if(saveFailed)throw new IllegalStateException("自动保存失败，请先恢复保存");
        if(!editingMode(p)||!target.equals(externalTarget(p))||!p.level().dimension().location().toString().equals(target.dimension()))throw new IllegalStateException("编辑卡片、维度或权限已改变");
        if(uploads.containsKey(target.scene())||captures.values().stream().anyMatch(t->t.scene.equals(target.scene())))throw new IllegalStateException("建筑正在导入或应用，请稍后重试");
        return store.get(target.scene());
    }
    /** Check request bounds before allowing a temporary chunk ticket. Called again
     * after loading so a revoked editor or stale revision cannot commit. */
    static void externalValidate(ServerPlayer p,BuildingExternalEdits.Target target,BuildingScene.Recording data,long revision,Collection<BlockPos> positions){
        if(externalEntry(p,target).revision()!=revision)throw new IllegalStateException("建筑被其他编辑修改，请重新执行此操作");
        var box=data.config().boxFor(target.card());var level=p.serverLevel();
        for(var pos:positions){
            if(!box.contains(point(pos)))throw new IllegalArgumentException("修改超出当前建筑卡范围："+pos.toShortString());
            if(level.isOutsideBuildHeight(pos)||!level.getWorldBorder().isWithinBounds(pos)||!level.mayInteract(p,pos))throw new IllegalArgumentException("目标超出世界边界或没有建造权限："+pos.toShortString());
        }
    }
    record ExternalPrepared(BuildingScene.Recording data,Set<BlockPos> nativePositions){}
    static ExternalPrepared externalPrepare(ServerPlayer p,BuildingExternalEdits.Target target,BuildingScene.Recording data,long revision,Map<BlockPos,BlockState> changes){
        externalValidate(p,target,data,revision,changes.keySet());
        var originals=new HashMap<String,BuildingScene.Cell>();var next=new HashMap<String,BuildingScene.Cell>();
        // Block states are immutable registry values. Serialize and validate each
        // distinct state once per slice, even when thousands of cells share it.
        var palette=new IdentityHashMap<BlockState,BuildingScene.Cell>();
        var backings=BuildingNativeBackings.of(p.serverLevel());
        for(var e:changes.entrySet()){
            var pos=e.getKey();var chunk=p.serverLevel().getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            if(chunk==null)throw new IllegalStateException("目标区块尚未准备完成");
            var real=chunk.getBlockState(pos);
            if(!p.serverLevel().mayInteract(p,pos)||explicitlyReserved(p,pos,real))throw new IllegalArgumentException("目标被保护或有独立方块规则："+pos.toShortString());
            if(data.config().flow()==null){checkRecordable(real);checkRecordable(e.getValue());}
            var original=backings.original(pos,real);
            String key=point(pos).key();
            originals.put(key,palette.computeIfAbsent(original,state->new BuildingScene.Cell(BlockStateParser.serialize(state))));
            next.put(key,palette.computeIfAbsent(e.getValue(),state->new BuildingScene.Cell(BlockStateParser.serialize(state))));
        }
        var result=data.capture(target.card(),originals,next);
        var wanted=wantedBackings(result,changes.keySet());
        backings.validate(p.serverLevel(),wanted);
        // Include installed/archived backings whose last card reference is removed,
        // as well as newly requested functional cells in any reachable card.
        var nativePositions=new HashSet<>(wanted.keySet());
        for(var pos:changes.keySet())if(backings.positions().contains(pos))nativePositions.add(pos);
        return new ExternalPrepared(result,Set.copyOf(nativePositions));
    }
    static void externalCommit(ServerPlayer p,BuildingExternalEdits.Target target,BuildingScene.Recording before,BuildingScene.Recording after,long revision)throws java.io.IOException{
        if(externalEntry(p,target).revision()!=revision)throw new IllegalStateException("建筑已变化，此批修改未覆盖其他人的改动");
        if(after!=before)store.recordLive(after,revision);
    }
    static void externalCommitted(ServerPlayer editor,BuildingScene.Recording before,BuildingScene.Recording after,boolean bulk,BuildingPendingSet changed){
        if(!bulk){refreshEditedCells(editor,before,after,Set.of());return;}
        // A bulk edit is a new immutable snapshot. Reuse normal section diffs and
        // cached composition, avoiding a per-cell overlay over the old snapshot.
        var players=new LinkedHashSet<ServerPlayer>(server.getPlayerList().getPlayers());players.add(editor);
        for(var player:players){
            var view=views.get(player.getUUID());
            if(player!=editor&&(view==null||view.selections.stream().noneMatch(selection->selection.data==before)))continue;
            try{
                refresh(player);
                var updated=views.get(player.getUUID());
                if(updated!=null)updated.pending.prioritizeChanges(changed,player.blockPosition());
            }
            catch(RuntimeException error){
                var failed=views.get(player.getUUID());if(failed!=null)failed.selections=List.of();
                RealityMod.LOGGER.error("Axiom edit saved; building view will retry for {}",player.getUUID(),error);
            }
        }
    }
    static void externalRefresh(ServerPlayer p,BuildingScene.Recording data,Set<BlockPos> positions,boolean committed,boolean bulk){
        if(committed){var current=store.get(data.config().id());if(current!=null&&(current.published()!=null||buildingEnabled(data.config().id())))syncBackings(data,positions);if(!bulk)refreshEditedCells(p,data,data,positions);}
        if(!committed||!bulk){var view=views.get(p.getUUID());if(view!=null){view.pending.addAll(positions);view.scheduleDirty=true;}}
    }
    static void externalFinishNative(BuildingScene.Recording data,Set<BlockPos> positions){var current=store.get(data.config().id());if(current!=null&&(current.published()!=null||buildingEnabled(data.config().id())))syncBackings(data,positions);}
    static void externalInvalidate(BuildingScene.Recording data){for(var view:views.values())if(view.selections.stream().anyMatch(s->s.data==data))view.selections=List.of();}
    /** Axiom uses section coordinates encoded as BlockPos, not SectionPos longs. */
    public static boolean externalProtected(ServerPlayer p,ServerLevel level,BlockPos min,BlockPos max){
        if(store==null||p.getServer()!=server||p.serverLevel()!=level)return false;
        var view=views.get(p.getUUID());if(view!=null&&!originalEditors.contains(p.getUUID()))for(var selection:view.selections){
            for(String card:List.of(selection.phase,selection.data.config().entryCard())){
                if(card.isEmpty())continue;var b=selection.data.config().boxFor(card);
                if(min.getX()<=b.max().x()&&max.getX()>=b.min().x()&&min.getY()<=b.max().y()&&max.getY()>=b.min().y()&&min.getZ()<=b.max().z()&&max.getZ()>=b.min().z())return true;
            }
        }
        // Even original-world mode must not overwrite an installed shared native backing.
        for(var pos:BuildingNativeBackings.of(level).positions())if(pos.getX()>=min.getX()&&pos.getX()<=max.getX()&&pos.getY()>=min.getY()&&pos.getY()<=max.getY()&&pos.getZ()>=min.getZ()&&pos.getZ()<=max.getZ())return true;
        return false;
    }
    public static net.minecraft.world.level.chunk.LevelChunkSection externalSection(ServerPlayer p,net.minecraft.world.level.chunk.LevelChunk chunk,int index){
        var original=chunk.getSection(index);if(p.level()!=chunk.getLevel()||store==null)return original;
        int x=chunk.getPos().getMinBlockX(),y=chunk.getSectionYFromSectionIndex(index)<<4,z=chunk.getPos().getMinBlockZ();
        if(!externalProtected(p,p.serverLevel(),new BlockPos(x,y,z),new BlockPos(x+15,y+15,z+15)))return original;
        net.minecraft.world.level.chunk.PalettedContainer<BlockState> states=null;var pos=new BlockPos.MutableBlockPos();
        for(int dx=0;dx<16;dx++)for(int dy=0;dy<16;dy++)for(int dz=0;dz<16;dz++){
            var actual=original.getBlockState(dx,dy,dz);var shown=visual(p,pos.set(x+dx,y+dy,z+dz),actual);
            if(actual!=shown){if(states==null)states=original.getStates().copy();states.set(dx,dy,dz,shown);}
        }
        return states==null?original:new net.minecraft.world.level.chunk.LevelChunkSection(states,original.getBiomes());
    }
    public static void record(ServerPlayer p,BlockPos pos,BlockState next)throws Exception{
        recordCells(p,Map.of(pos,new BuildingScene.Cell(BlockStateParser.serialize(next))));
    }
    public static void recordCells(ServerPlayer p,Map<BlockPos,BuildingScene.Cell> changes)throws Exception{
        if(changes.isEmpty())return;
        if(recording(p,changes.keySet().iterator().next())==null){recordPlayCells(p,changes);return;}
        ready(p);if(saveFailed)throw new IllegalStateException("自动保存失败，录制暂停；请从编辑器读取记录重试保存");var e=recording(p,changes.keySet().iterator().next());if(e==null)throw new IllegalStateException("未开启此范围的创造录制");
        if(BuildingExternalEdits.busy(e.draft().config().id()))throw new IllegalStateException("Axiom 正在分片修改此建筑，请稍后继续建造");
        var originals=new LinkedHashMap<String,BuildingScene.Cell>();var next=new LinkedHashMap<String,BuildingScene.Cell>();String card=editingCard(p,e.draft().config());var box=e.draft().config().boxFor(card);
        for(var change:changes.entrySet()){var pos=change.getKey();if(!box.contains(point(pos)))throw new IllegalArgumentException("关联方块超出此建筑的录制范围");var original=actual(p.serverLevel(),pos);if(original==null||!p.serverLevel().mayInteract(p,pos))throw new IllegalArgumentException("关联方块未加载或没有建造权限");var target=parse(p.serverLevel(),change.getValue().block());if(e.draft().config().flow()==null){checkRecordable(original);checkRecordable(target);}if(explicitlyReserved(p,pos,original))throw new IllegalArgumentException("此位置有独立方块配置，请在原配置中编辑");original=BuildingNativeBackings.of(p.serverLevel()).original(pos,original);originals.put(point(pos).key(),new BuildingScene.Cell(BlockStateParser.serialize(original)));next.put(point(pos).key(),change.getValue());}
        if(captures.containsKey(p.getUUID())||captures.values().stream().anyMatch(task->task.scene.equals(e.draft().config().id())))throw new IllegalStateException("建筑正在读取范围，暂缓编辑；完成后继续");
        var changed=e.draft().capture(card,originals,next);if(changed==e.draft())return;var wanted=wantedBackings(changed,changes.keySet());BuildingNativeBackings.of(p.serverLevel()).validate(p.serverLevel(),wanted);store.recordLive(changed,e.revision());if(e.published()!=null||buildingEnabled(changed.config().id()))syncBackings(changed,changes.keySet(),wanted);refreshEditedCells(p,e.draft(),changed,changes.keySet());
    }
    record PlayTarget(BuildingSceneStore.Entry entry,String card){}
    /** Inventory identity follows the highest visible card, including a shared
     * overlay. It never falls through to an independent card underneath. */
    static BuildingCardInventories.Key inventoryOwner(ServerPlayer player,BlockPos pos){
        if(store==null||player.getServer()!=server||player.isSpectator()||originalEditors.contains(player.getUUID()))return null;
        var view=views.get(player.getUUID());if(view==null||!view.dimension.equals(player.level().dimension().location().toString()))return null;
        for(var selection:view.selections){
            if(selection.lookup.apply(point(pos))==null)continue;
            String card=selection.phase;
            if(!selection.cardOnly&&selection.data.cardLookup(card).apply(point(pos))==null)card=selection.data.config().entryCard();
            if(card.isEmpty()||!selection.data.config().isolatedInventory(card))return null;
            return new BuildingCardInventories.Key(selection.data.config().id(),card,pos);
        }
        return null;
    }
    static boolean inventoryOwnerMatches(ServerPlayer player,BuildingCardInventories.Key key){
        if(!key.equals(inventoryOwner(player,key.pos()))||restoreBlocked(player,key.pos())||!player.serverLevel().mayInteract(player,key.pos())||!nativeVisible(player,key.pos()))return false;
        // An author may change the reset baseline; observers must not write into
        // that session and accidentally turn gameplay loot into the new baseline.
        return !inventoryAuthoring(key)||key.scene().equals(recording.get(player.getUUID()))&&key.card().equals(recordingCards.getOrDefault(player.getUUID(),store.get(key.scene()).draft().config().entryCard()));
    }
    private static void endRecording(UUID player){
        String scene=recording.get(player);var entry=scene==null||store==null?null:store.get(scene);
        if(entry!=null){var level=buildingLevel(entry.draft());String card=recordingCards.getOrDefault(player,entry.draft().config().entryCard());
            if(!card.isEmpty())BuildingCardInventories.of(level).finishAuthoring(level,scene,card);
        }
        recording.remove(player);recordingCards.remove(player);
    }
    static boolean inventoryAuthoring(BuildingCardInventories.Key key){
        var entry=store==null?null:store.get(key.scene());if(entry==null)return false;
        return recording.entrySet().stream().anyMatch(row->key.scene().equals(row.getValue())&&key.card().equals(recordingCards.getOrDefault(row.getKey(),entry.draft().config().entryCard())));
    }
    /** Resolve the top visible owner, not the first editable card underneath it. */
    static PlayTarget playTarget(ServerPlayer player,BlockPos pos){
        if(store==null||player.getServer()!=server||player.isSpectator()||originalEditors.contains(player.getUUID()))return null;
        var view=views.get(player.getUUID());if(view==null||!view.dimension.equals(player.level().dimension().location().toString()))return null;
        for(var selection:view.selections){
            if(selection.lookup.apply(point(pos))==null)continue;
            String card=selection.phase;if(!selection.cardOnly&&selection.data.cardLookup(card).apply(point(pos))==null){String first=selection.data.config().entryCard();if(!first.isEmpty())card=first;}
            if(selection.personalOverride||!selection.data.config().editable(card))return null;
            var entry=store.get(selection.data.config().id());
            return entry!=null&&entry.enabled()&&entry.active()==selection.data&&!reserved(player,pos,actual(player.serverLevel(),pos))?new PlayTarget(entry,card):null;
        }
        return null;
    }
    public static boolean playEditable(ServerPlayer player,BlockPos pos){var target=playTarget(player,pos);return target!=null&&!restoring(target.entry().draft().config().id(),player.serverLevel(),ChunkPos.asLong(pos));}
    static boolean explosionManaged(ServerLevel level,BlockPos pos){
        if(store==null||level.getServer()!=server)return false;
        for(var entry:store.all()){
            if(!entry.enabled()||entry.published()==null||!entry.active().config().dimension().equals(level.dimension().location().toString()))continue;
            for(String card:cardIds(entry.active().config()))if(entry.active().cardLookup(card).apply(point(pos))!=null)return true;
        }
        return false;
    }
    private static boolean restoreBlocked(ServerPlayer player,BlockPos pos){
        var view=views.get(player.getUUID());if(view==null)return false;
        for(var selection:view.selections)if(selection.lookup.apply(point(pos))!=null)return restoring(selection.data.config().id(),player.serverLevel(),ChunkPos.asLong(pos));
        return false;
    }
    private static boolean decorationDenied(ServerPlayer player,net.minecraft.world.entity.Entity target){
        if(store==null||!(target instanceof net.minecraft.world.entity.decoration.HangingEntity hanging)||!(target instanceof net.minecraft.world.entity.decoration.ItemFrame||target instanceof net.minecraft.world.entity.decoration.Painting))return false;
        refresh(player);var pos=hanging.getPos();capturePlayColumn(player,ChunkPos.asLong(pos));
        return restoreBlocked(player,pos)||recording(player,pos)==null&&managed(player,pos)&&!playEditable(player,pos);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void attackDecoration(AttackEntityEvent event){if(event.getEntity() instanceof ServerPlayer player&&decorationDenied(player,event.getTarget()))event.setCanceled(true);}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void useDecoration(PlayerInteractEvent.EntityInteract event){if(event.getEntity() instanceof ServerPlayer player&&decorationDenied(player,event.getTarget())){event.setCanceled(true);event.setCancellationResult(InteractionResult.FAIL);}}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void useDecorationSpecific(PlayerInteractEvent.EntityInteractSpecific event){if(event.getEntity() instanceof ServerPlayer player&&decorationDenied(player,event.getTarget())){event.setCanceled(true);event.setCancellationResult(InteractionResult.FAIL);}}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void damageDecoration(net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent event){
        if(store==null||event.isInvulnerable()||!(event.getEntity() instanceof net.minecraft.world.entity.decoration.HangingEntity hanging)||!(hanging.level() instanceof ServerLevel level)||!(hanging instanceof net.minecraft.world.entity.decoration.ItemFrame||hanging instanceof net.minecraft.world.entity.decoration.Painting))return;
        if(event.getSource().getEntity() instanceof ServerPlayer player&&player.serverLevel()==level){if(decorationDenied(player,hanging))event.setInvulnerable(true);return;}
        // Environmental damage has no personal view. A shared decoration must not
        // be destroyed through a viewing card; editable owners capture before damage.
        var pos=hanging.getPos();for(var entry:store.all()){
            if(!entry.enabled()||entry.published()==null||!entry.published().config().dimension().equals(level.dimension().location().toString()))continue;
            for(String card:cardIds(entry.active().config()))if(entry.active().cardLookup(card).apply(point(pos))!=null){
                if(restoring(entry.draft().config().id(),level,ChunkPos.asLong(pos))||!entry.active().config().editable(card)){event.setInvulnerable(true);return;}
                if(!recording.containsValue(entry.draft().config().id()))BuildingPlaySnapshots.of(level).capture(level,entry.published(),card,ChunkPos.asLong(pos));
            }
        }
    }
    private static void recordPlayCells(ServerPlayer player,Map<BlockPos,BuildingScene.Cell> changes)throws Exception{
        if(saveFailed)throw new IllegalStateException("建筑保存失败，游玩修改暂缓");
        var target=playTarget(player,changes.keySet().iterator().next());if(target==null)throw new IllegalStateException("此建筑处于查看模式");
        var entry=target.entry;String id=entry.draft().config().id();
        if(restores.containsKey(id)||recording.containsValue(id)||BuildingExternalEdits.busy(id)||store.publicationPending(id))throw new IllegalStateException("建筑正在制作或提交，请稍后操作");
        var actuals=new LinkedHashMap<String,BuildingScene.Cell>();var cells=new LinkedHashMap<String,BuildingScene.Cell>();
        for(var change:changes.entrySet()){
            var owner=playTarget(player,change.getKey());
            if(owner==null||owner.entry!=entry||!owner.card.equals(target.card)||restoring(id,player.serverLevel(),ChunkPos.asLong(change.getKey()))||!player.serverLevel().mayInteract(player,change.getKey()))throw new IllegalStateException("关联修改超出可编辑建筑、仍待恢复或没有交互权限");
            var actual=actual(player.serverLevel(),change.getKey());if(actual==null)throw new IllegalStateException("建筑区块未加载");
            actual=BuildingNativeBackings.of(player.serverLevel()).original(change.getKey(),actual);
            actuals.put(point(change.getKey()).key(),new BuildingScene.Cell(BlockStateParser.serialize(actual)));cells.put(point(change.getKey()).key(),change.getValue());
        }
        for(var pos:changes.keySet())capturePlayColumn(player,ChunkPos.asLong(pos));var before=entry.active();var after=before.capture(target.card,actuals,cells);if(before==after)return;
        var wanted=wantedBackings(after,changes.keySet());BuildingNativeBackings.of(player.serverLevel()).validate(player.serverLevel(),wanted);
        store.recordPlay(id,entry.revision(),after);syncBackings(after,changes.keySet(),wanted);refreshEditedCells(player,before,after,changes.keySet());
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void right(PlayerInteractEvent.RightClickBlock e){
        if(e.getItemStack().getItem() instanceof com.reality.neoforge.item.tool.CreatorToolItem)return;
        if(!(e.getEntity() instanceof ServerPlayer p)||store==null)return;refresh(p);if(restoreBlocked(p,e.getPos())||restoreBlocked(p,e.getPos().relative(e.getFace()))){e.setCanceled(true);e.setCancellationResult(InteractionResult.FAIL);return;}capturePlayColumn(p,ChunkPos.asLong(e.getPos()));long adjacent=ChunkPos.asLong(e.getPos().relative(e.getFace()));if(adjacent!=ChunkPos.asLong(e.getPos()))capturePlayColumn(p,adjacent);var stack=p.getItemInHand(e.getHand());var entry=recording(p,e.getPos());
        // AE multipart items are not BlockItems. Let other protection listeners run,
        // then perform their native placement against the selected card at LOWEST.
        if(BuildingMultipartCompat.accepts(stack)&&(entry!=null||recording(p,e.getPos().relative(e.getFace()))!=null))return;
        var real=actual(p.serverLevel(),e.getPos());if(real==null){e.setCanceled(true);e.setCancellationResult(InteractionResult.FAIL);return;}var shown=visual(p,e.getPos(),real);
        if(originalEditors.contains(p.getUUID())&&stack.getItem() instanceof BlockItem item){
            var context=reading(p,()->new BlockPlaceContext(p,e.getHand(),stack,e.getHitVec()));var pos=context.getClickedPos();var backings=BuildingNativeBackings.of(p.serverLevel());
            if(backings.installed(pos)){e.setCanceled(true);e.setCancellationResult(InteractionResult.SUCCESS);try{var state=reading(p,()->context.canPlace()?item.getBlock().getStateForPlacement(context):null);if(state==null)throw new IllegalStateException("此位置不能放置所选方块");backings.editOriginal(p.serverLevel(),pos,state);backingsChanged();}catch(Exception error){p.displayClientMessage(Component.literal(error.getMessage()),true);}correct(p,pos);return;}
        }
        if(!p.isSecondaryUseActive()&&BuildingSceneBlocks.shared(real)&&shown.getBlock()==real.getBlock()){rememberInteraction(p,e.getPos());return;}
        if(stack.getItem() instanceof BlockItem item&&(entry!=null||recording(p,e.getPos().relative(e.getFace()))!=null)){e.setCanceled(true);e.setCancellationResult(InteractionResult.SUCCESS);try{
            BuildingPlacement.place(p,e.getHand(),e.getHitVec());
        }catch(Exception error){p.displayClientMessage(Component.literal("[建筑录制] "+error.getMessage()),true);correct(p,e.getPos());correct(p,e.getPos().relative(e.getFace()));}return;}
        if(managed(p,e.getPos())||BuildingNativeBackings.of(p.serverLevel()).installed(e.getPos())&&shown.getBlock()!=real.getBlock()){
            e.setUseBlock(net.neoforged.neoforge.common.util.TriState.FALSE);
            if(BuildingSceneBlocks.shared(real)&&shown.getBlock()!=real.getBlock()){e.setCanceled(true);e.setCancellationResult(InteractionResult.FAIL);correct(p,e.getPos());return;}
            if(shown.getBlock()!=real.getBlock()&&BuildingSceneBlocks.shared(shown)){e.setCanceled(true);e.setCancellationResult(InteractionResult.FAIL);p.displayClientMessage(Component.literal("此功能方块尚未上传；当前仅预览结构"),true);return;}
        }
        if(stack.getItem() instanceof BlockItem&&(managed(p,e.getPos())||managed(p,e.getPos().relative(e.getFace())))&&!playEditable(p,e.getPos())&&!playEditable(p,e.getPos().relative(e.getFace()))){e.setCanceled(true);e.setCancellationResult(InteractionResult.FAIL);correct(p,e.getPos());correct(p,e.getPos().relative(e.getFace()));}
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void isolatedContainer(PlayerInteractEvent.RightClickBlock event){
        if(event.getItemStack().getItem() instanceof com.reality.neoforge.item.tool.CreatorToolItem)return;
        if(!(event.getEntity() instanceof ServerPlayer player)||event.isCanceled()||event.getUseBlock()==net.neoforged.neoforge.common.util.TriState.FALSE)return;
        var pos=event.getPos();var key=inventoryOwner(player,pos);if(key==null)return;
        var entity=player.serverLevel().getBlockEntity(pos);
        if(entity==null||!BuildingSceneBlocks.shared(entity.getBlockState()))return;
        // Sneak-use can pick up a backpack or apply upgrades to the physical
        // shared backing. Isolated cards must never pass that action through.
        event.setCanceled(true);event.setCancellationResult(InteractionResult.FAIL);
        try{
            if(!inventoryOwnerMatches(player,key)||!player.canInteractWithBlock(pos,4))throw new IllegalStateException("当前不能访问此卡的独立库存");
            if(player.isSecondaryUseActive())throw new IllegalStateException("独立容器请直接右键打开；不能拾取共享底层背包");
            rememberInteraction(player,pos);
            if(BuildingCardInventories.open(player,key,entity))event.setCancellationResult(InteractionResult.SUCCESS);
        }catch(RuntimeException failure){player.displayClientMessage(Component.literal(failure.getMessage()),true);}
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void multipart(PlayerInteractEvent.RightClickBlock event){
        if(!(event.getEntity() instanceof ServerPlayer p)||store==null||event.getUseItem()==net.neoforged.neoforge.common.util.TriState.FALSE)return;
        var stack=p.getItemInHand(event.getHand());if(!BuildingMultipartCompat.accepts(stack))return;
        if(recording(p,event.getPos())==null&&recording(p,event.getPos().relative(event.getFace()))==null)return;
        event.setCanceled(true);event.setCancellationResult(InteractionResult.FAIL);
        BlockPos touched=event.getPos();
        try{
            ready(p);if(saveFailed)throw new IllegalStateException("建筑保存失败，请先恢复保存再建造");
            var target=reading(p,()->BuildingMultipartCompat.target(p,stack,event.getHitVec()));
            if(target==null)throw new IllegalStateException("此位置不能安装 AE 部件");touched=target.pos();
            var entry=recording(p,touched);if(entry==null)throw new IllegalStateException("部件安装位置在建筑卡范围外");
            if(BuildingExternalEdits.busy(entry.draft().config().id()))throw new IllegalStateException("Axiom 正在修改此建筑，请稍后安装部件");
            if(uploads.containsKey(entry.draft().config().id()))throw new IllegalStateException("请等待建筑上传完成");
            var real=actual(p.serverLevel(),touched);var shown=visual(p,touched,real);
            var host=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("ae2:cable_bus")).defaultBlockState();
            if(host.isAir())throw new IllegalStateException("AE 线缆宿主未注册");
            if(explicitlyReserved(p,touched,real)||BuildingSceneBlocks.shared(real)&&real.getBlock()!=host.getBlock())throw new IllegalStateException("不能覆盖此坐标已有或隐藏的功能方块");
            if(!p.serverLevel().mayInteract(p,touched))throw new IllegalStateException("没有此位置的建造权限");
            var pos=touched;var original=BuildingNativeBackings.of(p.serverLevel()).original(pos,real);
            var next=entry.draft().capture(editingCard(p,entry.draft().config()),Map.of(point(pos).key(),new BuildingScene.Cell(BlockStateParser.serialize(original))),Map.of(point(pos).key(),new BuildingScene.Cell(BlockStateParser.serialize(host))));
            validateBackings(next,Set.of(pos));
            BuildingNativeBackings.of(p.serverLevel()).multipart(p.serverLevel(),next.config().id(),pos,host,()->{
                BuildingMultipartCompat.placeOrRestore(p,stack,target,shown.getBlock()!=host.getBlock());
                store.recordLive(next,entry.revision());
            });
            refreshEditedCells(p,entry.draft(),next,Set.of(pos));
            event.setCancellationResult(InteractionResult.SUCCESS);
        }catch(Exception error){p.displayClientMessage(Component.literal("[建筑录制] "+error.getMessage()),true);RealityMod.LOGGER.warn("Building multipart placement failed",error);}
        correct(p,touched);
        try{var data=entityPacket(p,touched);if(data!=null)p.connection.send(data);}catch(Exception error){RealityMod.LOGGER.warn("Multipart data refresh failed",error);}
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void left(PlayerInteractEvent.LeftClickBlock e){
        if(!(e.getEntity() instanceof ServerPlayer p)||store==null)return;refresh(p);
        var backings=BuildingNativeBackings.of(p.serverLevel());
        if(originalEditors.contains(p.getUUID())&&backings.installed(e.getPos())){e.setCanceled(true);if(e.getAction()==PlayerInteractEvent.LeftClickBlock.Action.START){backings.editOriginal(p.serverLevel(),e.getPos(),Blocks.AIR.defaultBlockState());backingsChanged();}correct(p,e.getPos());return;}
        var real=actual(p.serverLevel(),e.getPos());if(real!=null&&real.getBlock() instanceof BlueprintBlock&&!managed(p,e.getPos()))return;
        var entry=recording(p,e.getPos());if(entry==null&&(!managed(p,e.getPos())||playEditable(p,e.getPos())))return;e.setCanceled(true);
        if(entry!=null&&e.getAction()==PlayerInteractEvent.LeftClickBlock.Action.START)try{BuildingPlacement.destroy(p,e.getPos());}catch(Exception error){p.displayClientMessage(Component.literal("[建筑录制] "+error.getMessage()),true);}correct(p,e.getPos());
    }
    /** One native backing per coordinate. Drafts contain only appearance states, no inventory NBT. */
    /** true means durability is still pending; never report it as uploaded yet. */
    private static boolean publishWithBackings(ServerPlayer p,BuildingScene.Recording data,long expected)throws Exception{
        var wanted=wantedBackings(data,null);BuildingNativeBackings.of(buildingLevel(data)).validate(buildingLevel(data),wanted);boolean pending=publishStructure(p,data,expected,wanted);if(!pending)syncBackings(data,null,wanted);return pending;
    }
    private static ServerLevel buildingLevel(BuildingScene.Recording data){return server.getLevel(net.minecraft.resources.ResourceKey.create(Registries.DIMENSION,net.minecraft.resources.ResourceLocation.parse(data.config().dimension())));}
    private static boolean buildingEnabled(String id){var e=store==null?null:store.get(id);return e!=null&&(e.enabled()&&e.published()!=null||recording.containsValue(id));}
    private static void syncNativeEditors(){if(store==null||server==null)return;var editors=Set.copyOf(recording.values());if(!editors.equals(nativeEditors)){nativeEditors=editors;reconcileBackings();backingsChanged();}}
    private static Map<BlockPos,BlockState> wantedBackings(BuildingScene.Recording data,Set<BlockPos> touched){
        if(data.config().flow()==null)return Map.of();var level=buildingLevel(data);
        var reachable=new HashSet<String>();reachable.add(data.config().flow().entry(data.config().phases(),data.config().rootRemoved()));boolean changed;
        do{changed=false;for(var link:data.config().flow().links())if(reachable.contains(link.from()))changed|=reachable.add(link.to());}while(changed);
        var wanted=new LinkedHashMap<BlockPos,BlockState>();
        var cards=new ArrayList<String>();if(reachable.contains("root"))cards.add("base");for(var phase:data.config().phases())if(reachable.contains(phase.id()))cards.add(phase.id());
        for(String card:cards){
          Map<String,BuildingScene.Cell> cells;
          if(touched==null)cells=data.matchingCardCells(card,c->BuildingSceneBlocks.shared(parse(level,c.block())));
          else{cells=new HashMap<>();var box=data.config().boxFor(card);var lookup=data.selectionLookup(card);for(var pos:touched)if(box.contains(point(pos))){var cell=lookup.apply(point(pos));if(cell!=null)cells.put(point(pos).key(),cell);}}
          for(var cell:cells.entrySet()){
            var state=parse(level,cell.getValue().block());if(!BuildingSceneBlocks.shared(state))continue;var pos=position(cell.getKey());var real=actual(level,pos);
            if(state.getBlock() instanceof BlueprintBlock||state.is(BuildingSceneBlocks.PRESERVED))continue;
            if(real!=null&&protectedBlock(real)&&!BuildingNativeBackings.of(level).installed(pos))continue;
            var previous=wanted.putIfAbsent(pos,state);if(previous!=null&&previous.getBlock()!=state.getBlock())throw new IllegalArgumentException("空坐标有多种功能方块，无法决定真实功能类型；请先在原世界明确放置一个功能方块，再导入："+pos.toShortString());
          }
        }
        var nativeBlocks=BuildingNativeBackings.of(level);nativeBlocks.validateTypes(wanted);
        // An unloaded coordinate is reconciled from the then-current card when its
        // column naturally loads. Never manufacture an original value for a machine.
        wanted.keySet().removeIf(pos->level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null);
        return wanted;
    }
    private static void validateBackings(BuildingScene.Recording data,Set<BlockPos> touched){var level=buildingLevel(data);BuildingNativeBackings.of(level).validate(level,wantedBackings(data,touched));}
    private static void syncBackings(BuildingScene.Recording data,Set<BlockPos> touched){syncBackings(data,touched,wantedBackings(data,touched));}
    private static void syncBackings(BuildingScene.Recording data,Set<BlockPos> touched,Map<BlockPos,BlockState> wanted){
        var level=buildingLevel(data);var backings=BuildingNativeBackings.of(level);
        if(touched==null){touched=new HashSet<>(backings.positions());touched.addAll(wanted.keySet());touched.removeIf(pos->level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null);}
        var changed=backings.update(level,data.config().id(),wanted,touched,BuildingSceneService::buildingEnabled);
        for(var player:server.getPlayerList().getPlayers())if(player.level()==level){var view=views.get(player.getUUID());if(view!=null){view.pending.addAll(changed);view.scheduleDirty=true;}}
    }
    private static void refreshLoadedBackings(LoadedSection column){
        var level=column.level();var pos=new ChunkPos(column.chunk());if(level.getChunkSource().getChunkNow(pos.x,pos.z)==null)return;
        var backings=BuildingNativeBackings.of(level);
        for(var entry:store.all()){
            var data=recording.containsValue(entry.draft().config().id())?entry.draft():entry.active();
            if(data==null||!data.config().dimension().equals(level.dimension().location().toString()))continue;
            var touched=new HashSet<>(backings.positions(column.chunk()));
            for(var candidate:data.functionalCandidatesInColumn(pos.x,pos.z,level.getMinSection(),level.getMaxSection(),c->BuildingSceneBlocks.shared(parse(level,c.block()))))touched.add(new BlockPos(candidate.x(),candidate.y(),candidate.z()));
            if(!touched.isEmpty())syncBackings(data,touched);if(entry.enabled()&&entry.published()!=null&&!recording.containsValue(data.config().id())&&!restoring(data.config().id()))for(String card:cardIds(entry.published().config()))BuildingPlaySnapshots.of(level).capture(level,entry.published(),card,column.chunk());
        }
        for(var block:backings.positions(column.chunk()))backings.reconcile(level,block,BuildingSceneService::buildingEnabled);
    }
    private static void reconcileBackings(){for(var level:server.getAllLevels()){var nativeBlocks=BuildingNativeBackings.of(level);for(var pos:nativeBlocks.positions())nativeBlocks.reconcile(level,pos,BuildingSceneService::buildingEnabled);}}
    private static void backingsChanged(){for(var player:server.getPlayerList().getPlayers()){var v=views.get(player.getUUID());if(v!=null){v.pending.addAll(BuildingNativeBackings.of(player.serverLevel()).positions());v.scheduleDirty=true;}}}
    private static boolean publishStructure(ServerPlayer p,BuildingScene.Recording data,long expected,Map<BlockPos,BlockState> wanted)throws java.io.IOException{
        var old=store.get(data.config().id());if(old!=null&&old.published()==data&&old.enabled())return false;
        if(data.original().size()>4096){
            // Pin only already-validated functional chunks, never force-load the building's whole range.
            // Commit resolves the then-loaded candidates again, including columns
            // that arrived during persistence. Existing leases still protect this set.
            var level=buildingLevel(data);var chunks=new HashSet<ChunkPos>();for(var pos:wanted.keySet())chunks.add(new ChunkPos(pos));
            var upload=new Upload(p.getUUID(),data,level,chunks);
            try{for(var chunk:chunks)level.getChunkSource().addRegionTicket(PUBLICATION_TICKET,chunk,0,data.config().id());if(old==null)expected=store.record(data,expected).revision();store.publishAsync(data,expected);uploads.put(data.config().id(),upload);return true;}
            catch(RuntimeException e){upload.release();throw e;}
        }
        store.publish(data,expected);return false;
    }
    public static boolean nativeVisible(ServerPlayer p,BlockPos pos){
        var real=actual(p.serverLevel(),pos);return real!=null&&visual(p,pos,real).getBlock()==real.getBlock();
    }
    /** Authoritative per-player selection, including that player's personal edit/preview. */
    public static boolean areaSelected(ServerPlayer player,String scene,String card,BlockPos source){
        if(store==null||player.getServer()!=server)return false;
        return selections(player).stream().anyMatch(selection->selection.data.config().id().equals(scene)
                &&(card.isEmpty()||selection.phase.equals(card))&&selection.lookup.apply(point(source))!=null);
    }
    public static boolean suppressNativePacket(ServerPlayer p,Packet<?> packet){
        BlockPos pos=packet instanceof ClientboundBlockEntityDataPacket data?data.getPos():packet instanceof ClientboundBlockEventPacket event?event.getPos():null;
        return pos!=null&&!nativeVisible(p,pos);
    }
    private static void rememberInteraction(ServerPlayer p,BlockPos pos){interactions.put(p.getUUID(),new Interaction(p.level().dimension().location().toString(),pos.immutable(),p.level().getGameTime()));}
    @SubscribeEvent public static void menuOpened(PlayerContainerEvent.Open event){
        if(!(event.getEntity() instanceof ServerPlayer p)||store==null)return;var positions=new HashSet<BlockPos>();
        var click=interactions.get(p.getUUID());if(click!=null&&click.dimension.equals(p.level().dimension().location().toString())&&p.level().getGameTime()-click.tick<=1)positions.add(click.pos);
        for(var slot:event.getContainer().slots)if(slot.container instanceof net.minecraft.world.level.block.entity.BlockEntity block)positions.add(block.getBlockPos());
        for(var pos:List.copyOf(positions)){var state=actual(p.serverLevel(),pos);if(state!=null&&state.getBlock() instanceof ChestBlock&&state.getValue(ChestBlock.TYPE)!=net.minecraft.world.level.block.state.properties.ChestType.SINGLE)positions.add(pos.relative(ChestBlock.getConnectedDirection(state)));}
        if(!positions.isEmpty()){menus.put(p.getUUID(),new MenuAccess(p.level().dimension().location().toString(),event.getContainer(),Set.copyOf(positions)));enforceMenu(p,true);}
    }
    @SubscribeEvent public static void menuClosed(PlayerContainerEvent.Close event){menus.remove(event.getEntity().getUUID());}
    public static boolean enforceMenu(ServerPlayer p,boolean refresh){
        var before=p.containerMenu;if(refresh)refresh(p);if(before!=p.containerMenu)return false;
        if(!BuildingCardInventories.enforce(p))return false;
        var access=menus.get(p.getUUID());if(access==null)return true;
        if(p.containerMenu!=access.menu){menus.remove(p.getUUID());return true;}
        if(!access.dimension.equals(p.level().dimension().location().toString())||access.positions.stream().anyMatch(pos->!nativeVisible(p,pos))){menus.remove(p.getUUID());p.closeContainer();return false;}return true;
    }
    private static void correct(ServerPlayer p,BlockPos pos){var state=actual(p.serverLevel(),pos);if(state!=null&&p.connection!=null)p.connection.send(new ClientboundBlockUpdatePacket(pos,visual(p,pos,state)));}
}
