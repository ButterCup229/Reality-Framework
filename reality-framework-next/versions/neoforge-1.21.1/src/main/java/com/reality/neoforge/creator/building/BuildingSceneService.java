package com.reality.neoforge.creator.building;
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
    private record LoadedSection(ServerLevel level,long chunk){}
    private static final Set<LoadedSection> loadedBackings=new LinkedHashSet<>();
    private static final Map<String,BlockState> states=new HashMap<>();
    private static final Map<UUID,Interaction> interactions=new HashMap<>();
    private static final Map<UUID,MenuAccess> menus=new HashMap<>();
    private record Interaction(String dimension,BlockPos pos,long tick){}
    private record MenuAccess(String dimension,net.minecraft.world.inventory.AbstractContainerMenu menu,Set<BlockPos> positions){}
    private static final ThreadLocal<ServerPlayer> READ_VIEW=new ThreadLocal<>();
    private static boolean saveFailed;
    private static final Map<UUID,CaptureTask> captures=new LinkedHashMap<>();
    private static final Map<UUID,String> captureMessages=new HashMap<>();
    private static final TicketType<String> PUBLICATION_TICKET=TicketType.create("reality_building_publication",Comparator.<String>naturalOrder());
    private record Upload(UUID player,BuildingScene.Recording data,ServerLevel level,Map<BlockPos,BlockState> backings,Set<ChunkPos> chunks){
        void release(){for(var chunk:chunks)level.getChunkSource().removeRegionTicket(PUBLICATION_TICKET,chunk,0,data.config().id());}
    }
    private static final Map<String,Upload> uploads=new LinkedHashMap<>();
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
    private static final Map<List<Selection>,Rendered> rendered=new LinkedHashMap<>(16,.75f,true);
    private static final long RENDER_CACHE_CELLS=Math.max(131072,Math.min(4_000_000,Runtime.getRuntime().maxMemory()/1024));
    private static long renderedCells;
    private record Scan(String card,boolean empty,boolean replace,boolean baseline){}
    @FunctionalInterface private interface CaptureFinish {String finish(BuildingScene.Recording data)throws Exception;}
    /** Only block reads are tick-sliced. Commit is atomic and leaves the previous card intact on failure. */
    private static final class CaptureTask {
        final UUID player;final String scene,dimension;final long expected;final List<Scan> scans;final CaptureFinish finish;final boolean creativeRequired;
        BuildingScene.Recording data;int scanIndex,x,y,z;boolean positioned;long visited,total;
        final Map<String,BuildingScene.Cell> actuals=new LinkedHashMap<>(),cells=new LinkedHashMap<>();
        final Map<BlockState,BuildingScene.Cell> palette=new IdentityHashMap<>();
        final BuildingScene.Cell air=new BuildingScene.Cell("minecraft:air");
        CaptureTask(ServerPlayer p,BuildingScene.Recording data,long expected,List<Scan> scans,CaptureFinish finish,boolean creativeRequired){
            player=p.getUUID();scene=data.config().id();dimension=data.config().dimension();this.data=data;this.expected=expected;this.scans=List.copyOf(scans);this.finish=finish;this.creativeRequired=creativeRequired;
            for(var scan:scans){long n=data.config().boxFor(scan.card()).volume();total=Long.MAX_VALUE-total<n?Long.MAX_VALUE:total+n;}
        }
        boolean advance(ServerPlayer p,int budget,long deadline)throws Exception{
            ready(p);if(!p.level().dimension().location().toString().equals(dimension)||creativeRequired&&!p.isCreative())throw new IllegalStateException("建筑扫描已取消：所在维度或编辑模式已改变；原卡片未改变");
            var current=store.get(scene);if((current==null?0:current.revision())!=expected)throw new IllegalStateException("建筑记录已变化，扫描未提交，请重新操作");
            while(scanIndex<scans.size()&&budget-->0&&(budget%64!=0||System.nanoTime()<deadline)){
                var scan=scans.get(scanIndex);var box=data.config().boxFor(scan.card());if(!positioned){x=box.min().x();y=box.min().y();z=box.min().z();positioned=true;}
                var pos=new BlockPos(x,y,z);String key=point(pos).key();var existing=scan.baseline()?data.original():scan.card().equals("base")?data.base():data.states().getOrDefault(scan.card(),Map.of());
                if(scan.replace()||!existing.containsKey(key)){
                    var actual=actual(p.serverLevel(),pos);if(actual!=null)actual=BuildingNativeBackings.of(p.serverLevel()).original(pos,actual);if(actual==null)throw new IllegalStateException("建筑扫描遇到未加载区块（"+(x>>4)+", "+(z>>4)+"），未提交部分快照；请加载该范围后重试");
                    if(!explicitlyReserved(p,pos,actual)&&!(data.config().flow()==null&&protectedBlock(actual))){var cell=palette.computeIfAbsent(actual,s->new BuildingScene.Cell(BlockStateParser.serialize(s)));actuals.put(key,cell);cells.put(key,scan.empty()?air:cell);}
                }
                visited++;
                if(y<box.max().y())y++;else{y=box.min().y();if(z<box.max().z())z++;else{z=box.min().z();if(x<box.max().x())x++;else{
                    data=data.capture(scan.card(),actuals,cells).markInitialized(scan.card());actuals.clear();cells.clear();scanIndex++;positioned=false;
                }}}
            }
            return scanIndex==scans.size();
        }
    }
    private record Selection(BuildingScene.Recording data,String phase,boolean personalOverride,java.util.function.Function<BuildingScene.Pos,BuildingScene.Cell> lookup){
        Selection(BuildingScene.Recording data,String phase,boolean personalOverride){this(data,phase,personalOverride,data.selectionLookup(phase));}
        @Override public boolean equals(Object other){return other instanceof Selection s&&data==s.data&&phase.equals(s.phase)&&personalOverride==s.personalOverride;}
        @Override public int hashCode(){return Objects.hash(System.identityHashCode(data),phase,personalOverride);}
    }
    private static final class View {
        long renderRevision, sentRenderRevision, renderSequence;
        boolean renderOpen;
        String dimension="";List<Selection> selections=List.of();Map<BlockPos,BlockState> blocks=Map.of();
        Map<Long,BuildingPendingSet> chunks=Map.of();String lastError="";int retryTick;
        Set<BlockPos> legacy=Set.of();int fullBuilds;Rendered snapshot;
        final Set<Long> ownedChunks=new HashSet<>();
        final BuildingPendingSet pending=new BuildingPendingSet();
    }
    private BuildingSceneService(){}
    private static long nextRenderSequence;
    public static void start(MinecraftServer current,Path data){stop();server=current;try{store=new BuildingSceneStore(data);reconcileBackings();BuildingCacheServer.start(current,data);}catch(Exception e){loadFailure=Objects.toString(e.getMessage(),e.getClass().getSimpleName());RealityMod.LOGGER.error("Building scenes unavailable; original files preserved",e);}}
    public static void stop(){
        BuildingCacheServer.stop();
        // Keep publication leases until the durable snapshot and its native backing agree.
        if(store!=null)try{
            BuildingExternalEdits.finishCommittedBeforeStop();
            store.flush();pollDeletions();
            recording.clear();recordingCards.clear();reconcileBackings();
            store.close();
            for(var upload:uploads.values()){var entry=store.get(upload.data().config().id());if(entry!=null&&entry.published()==upload.data())syncBackings(upload.data(),null,upload.backings());}
        }catch(Exception e){RealityMod.LOGGER.error("Building shutdown could not finish persistence/backings; inspect saved records before reapplying",e);}
        finally{if(store!=null)try{store.close();}catch(Exception error){RealityMod.LOGGER.error("Building storage shutdown failed; last durable records retained",error);}for(var upload:uploads.values())upload.release();}
        for(var deletion:deletions.values())deletion.result.completeExceptionally(new IllegalStateException("世界正在关闭，请重新读取建筑记录确认结果"));deletions.clear();
        nativeEditors=Set.of();loadedBackings.clear();captures.clear();captureMessages.clear();uploads.clear();rendered.clear();transitions.clear();renderedCells=0;
        server=null;store=null;loadFailure="";recording.clear();recordingCards.clear();originalEditors.clear();previews.clear();views.clear();watching.clear();interactions.clear();menus.clear();states.clear();READ_VIEW.remove();saveFailed=false;BuildingExternalEdits.clear();
    }
    private static void connected(ServerPlayer p){if(!p.hasPermissions(2))throw new IllegalStateException("需要创作权限");if(server==null||p.getServer()!=server)throw new IllegalStateException("建筑世界连接已失效");}
    private static void ready(ServerPlayer p){connected(p);if(store==null)throw new IllegalStateException("建筑记录未就绪；"+(loadFailure.isEmpty()?"检查服务端日志":loadFailure));}
    private static void pollSaving()throws java.io.IOException{
        try{store.pollSaves();pollDeletions();for(var entry:new ArrayList<>(uploads.entrySet())){
            String id=entry.getKey();var upload=entry.getValue();
            try{if(!store.finishPublication(id))continue;uploads.remove(id);var p=server.getPlayerList().getPlayer(upload.player());syncBackings(upload.data(),null,upload.backings());
                if(id.equals(recording.get(upload.player()))){recording.remove(upload.player());recordingCards.remove(upload.player());}var preview=previews.get(upload.player());if(preview!=null&&id.equals(preview.scene()))previews.remove(upload.player());
                captureMessages.put(upload.player(),"建筑已应用并启用；多卡内容按分片保存完成");if(p!=null)refresh(p);
            }catch(java.io.IOException e){uploads.remove(id);captureMessages.put(upload.player(),"建筑上传失败，旧版本仍保留；请读取记录后重试："+e.getMessage());throw e;}
            catch(RuntimeException e){uploads.remove(id);captureMessages.put(upload.player(),"建筑记录已提交，但功能方块同步失败；请读取记录核对后重试："+e.getMessage());RealityMod.LOGGER.error("Building publication backing reconciliation failed: "+id,e);}
            finally{if(!uploads.containsKey(id))upload.release();}
        }if(!store.hasPendingWrites())saveFailed=false;}catch(java.io.IOException e){saveFailed=true;throw e;}
    }
    static void flushPendingSaves()throws java.io.IOException{store.flush();saveFailed=false;}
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
    static void cacheReady(ServerPlayer p){var v=views.get(p.getUUID());if(v!=null)for(var chunk:watching.getOrDefault(p.getUUID(),Set.of())){var positions=v.chunks.get(chunk);if(positions!=null)v.pending.addAll(positions);}}
    static void cacheFallback(ServerPlayer p,ResourceLocation dimension,long section){var v=views.get(p.getUUID());var pos=SectionPos.of(section);if(v!=null&&p.level().dimension().location().equals(dimension)&&watching.getOrDefault(p.getUUID(),Set.of()).contains(ChunkPos.asLong(pos.x(),pos.z())))v.pending.addSection(pos);}
    static List<BuildingScene.ProjectionSlice> cacheLayers(ServerPlayer p,SectionPos section){
        var v=views.get(p.getUUID());if(v==null||v.snapshot==null||!v.dimension.equals(p.level().dimension().location().toString())||v.blocks instanceof BuildingViewOverlay overlay&&overlay.hasEdits(section))return List.of();
        return v.snapshot.blocks().cacheLayers(section);
    }
    static boolean cachePaletteSafe(ServerPlayer p,Set<String> palette){try{for(String name:palette)if(protectedBlock(parse(p.serverLevel(),name)))return false;return true;}catch(RuntimeException invalid){return false;}}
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
    private static BlockState parse(ServerLevel level,String text){return states.computeIfAbsent(text,key->{try{return BlockStateParser.parseForBlock(level.holderLookup(Registries.BLOCK),new StringReader(key),false).blockState();}catch(Exception e){throw new IllegalArgumentException("建筑引用的方块不存在或属性无效："+key,e);}});}
    private static BlockState actual(ServerLevel level,BlockPos p){var chunk=level.getChunkSource().getChunk(p.getX()>>4,p.getZ()>>4,false);return chunk==null?null:chunk.getBlockState(p);}
    private static boolean protectedBlock(BlockState state){return BuildingSceneBlocks.shared(state)||state.getBlock() instanceof BlueprintBlock;}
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
        return view!=null&&view.legacy.contains(pos)&&protectedBlock(state);
    }
    private static int buildingPriority(ServerPlayer p,BlockPos pos){var view=views.get(p.getUUID());if(view!=null)for(var selection:view.selections)if(selection.lookup.apply(point(pos))!=null)return selection.data.config().priority();return Integer.MIN_VALUE;}
    private static boolean explicitlyReserved(ServerPlayer p,BlockPos pos,BlockState state){
        if(state==null||state.getBlock() instanceof BlueprintBlock||state.is(BuildingSceneBlocks.PRESERVED))return true;
        var lifecycle=RealityMod.getInstance().getRuleLifecycleManager();if(lifecycle==null)return false;
        var published=lifecycle.getPublishService().map(s->s.getPublishedRuleSet()).orElse(null);if(published==null||published.rules().isEmpty())return false;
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
        if(op.equals("stop")){captures.remove(p.getUUID());captureMessages.remove(p.getUUID());recording.remove(p.getUUID());recordingCards.remove(p.getUUID());store.flushAsync();refresh(p);return response(p,"建筑卡编辑已结束；改动已记录，正在后台自动保存；已应用建筑实时更新，未完成扫描已取消");}
        if(op.equals("preview_stop")){previews.remove(p.getUUID());refresh(p);return response(p,"已恢复按本人条件显示建筑；其他玩家未受影响");}
        if(op.equals("original")||op.equals("resume")){
            if(op.equals("original")&&!p.isCreative())throw new IllegalStateException("编辑原始建筑需要创造模式");
            captures.remove(p.getUUID());captureMessages.remove(p.getUUID());recording.remove(p.getUUID());recordingCards.remove(p.getUUID());previews.remove(p.getUUID());
            if(op.equals("original"))originalEditors.add(p.getUUID());else originalEditors.remove(p.getUUID());
            store.flushAsync();refresh(p);return response(p,op.equals("original")?"已退出建筑覆盖，可直接修改原始世界；仅对你生效，建筑卡草稿保留":"已恢复按本人条件显示建筑");
        }
        if(op.equals("read")){store.flushAsync();return response(p,captureMessages.getOrDefault(p.getUUID(),"已读取建筑录制状态"));}
        if(BuildingExternalEdits.busy(id))throw new IllegalStateException("Axiom 正在分片修改此建筑，请完成后再操作");
        if(uploads.containsKey(id))throw new IllegalStateException("此建筑正在上传，请等待完成后再操作");
        if(op.equals("delete"))return deleteCards(p,request,id);
        if(captures.containsKey(p.getUUID())||captures.values().stream().anyMatch(task->task.scene.equals(id)))throw new IllegalStateException("建筑范围正在分批处理；请等待完成或结束编辑以取消");
        UUID.fromString(id);var old=store.get(id);
        if(op.equals("clone")&&old!=null&&request.has("copyId")&&request.get("copyId").getAsString().equals(old.lastCopyId()))return response(p,"此份建筑内容已复制，未重复覆盖");
        long expected=request.get("expectedRevision").getAsLong();if((old==null?0:old.revision())!=expected)throw new IllegalStateException("建筑记录已变化；先刷新记录，再操作");
        if(!Set.of("record","publish","enable","withdraw").contains(op)&&recording.entrySet().stream().anyMatch(e->e.getValue().equals(id)&&!e.getKey().equals(p.getUUID())))throw new IllegalStateException("其他创作者正在共同建造；导入或替换整卡前请先结束编辑");
        if(op.equals("withdraw")){
            store.withdraw(id,expected);releaseEditors(id);for(var level:server.getAllLevels())BuildingNativeBackings.of(level).forget(level,id,BuildingSceneService::buildingEnabled);backingsChanged();for(var viewer:server.getPlayerList().getPlayers())refresh(viewer);
            return response(p,"已撤销建筑应用，恢复原世界；建筑草稿和原有功能数据保留");
        }
        if(Set.of("record","publish","capture","clone","preview").contains(op)){
            BuildingScene.Config config=null;if(draft!=null){var studio=draft.getAsJsonObject("privateContent").getAsJsonObject("studio");if(studio.has("buildingScenes"))for(var raw:studio.getAsJsonArray("buildingScenes"))if(id.equals(raw.getAsJsonObject().get("id").getAsString()))config=JSON.fromJson(raw,BuildingScene.Config.class);}
            if(config==null)throw new IllegalArgumentException("请先保存这份建筑设置草稿");validate(p,config,op.equals("publish"));
            if(!op.equals("clone"))for(var raw:draft.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes"))if(id.equals(raw.getAsJsonObject().get("id").getAsString())&&raw.getAsJsonObject().has("pendingCopy"))throw new IllegalStateException("建筑内容复制未确认，不能把未完成的副本当空白卡上传或编辑");
            if(!op.equals("publish")&&(!p.isCreative()||!p.level().dimension().location().toString().equals(config.dimension())))throw new IllegalStateException("请在目标维度使用创造模式录制");
            var data=old==null?BuildingScene.Recording.empty(config):old.draft().configure(config);
            if(recording.getOrDefault(p.getUUID(),"").equals(id)&&!op.equals("record")&&recordingCards.containsKey(p.getUUID()))config.boxFor(recordingCards.get(p.getUUID()));
            String card=request.has("cardId")?request.get("cardId").getAsString():config.entryCard();config.boxFor(card);
            if(op.equals("clone")){
                if(!request.has("copyId")||!request.has("copies")||request.getAsJsonArray("copies").isEmpty()||request.getAsJsonArray("copies").size()>33)throw new IllegalArgumentException("建筑复制请求无效");
                for(var raw:request.getAsJsonArray("copies")){var copy=raw.getAsJsonObject();var source=store.get(copy.get("sceneId").getAsString());if(source==null||source.revision()!=copy.get("revision").getAsLong())throw new IllegalStateException("来源建筑内容已变化，请重新复制");data=data.copyCard(copy.get("to").getAsString(),source.draft(),copy.get("from").getAsString());}
                store.saveCopy(data,expected,request.get("copyId").getAsString());refresh(p);return response(p,"建筑卡及已保存内容已独立复制；未上传到游戏");
            }
            if(op.equals("publish")){if(!config.rootRemoved())data=data.initializeFromKnownRange("base");for(var phase:config.phases())data=data.initializeFromKnownRange(phase.id());}else if(!op.equals("capture"))data=data.initializeFromKnownRange(card);
            var scans=new ArrayList<Scan>();
            if(op.equals("capture"))scans.add(new Scan(card,false,request.has("cardId"),!request.has("cardId")));
            else if(op.equals("publish")){if(!config.rootRemoved()&&config.empty()&&!data.initialized("base"))scans.add(new Scan("base",true,false,false));for(var c:config.phases())if(c.empty()&&!data.initialized(c.id()))scans.add(new Scan(c.id(),true,false,false));}
            else if(config.emptyCard(card)&&!data.initialized(card))scans.add(new Scan(card,true,false,false));
            boolean explicit=request.has("cardId");captureMessages.remove(p.getUUID());
            CaptureFinish finish=completed->finishOperation(p,op,id,card,explicit,expected,completed);
            if(scans.isEmpty())return response(p,finish.finish(data));
            var task=new CaptureTask(p,data,expected,scans,finish,!op.equals("publish"));
            if(task.advance(p,4096,System.nanoTime()+4_000_000L))return response(p,finish.finish(task.data));
            captures.put(p.getUUID(),task);return response(p,"建筑范围正在分批处理，完成后自动切换；原卡片暂时保留");
        }else if(op.equals("enable")){boolean enabled=request.get("enabled").getAsBoolean();store.enable(id,expected,enabled);if(!enabled)releaseEditors(id);reconcileBackings();backingsChanged();for(var viewer:server.getPlayerList().getPlayers())refresh(viewer);}
        else throw new IllegalArgumentException("未知建筑操作");
        refresh(p);return response(p,op.equals("record")?"已启用此建筑卡编辑：修改自动保存到这张卡，切换数值不会切换编辑目标；未上传前只改草稿":op.equals("publish")?"建筑已上传并启用；显示按卡变化，功能数据按坐标共享":"建筑启停状态已更新");
    }
    private static String finishOperation(ServerPlayer p,String op,String id,String card,boolean explicit,long expected,BuildingScene.Recording data)throws Exception{
        long started=System.nanoTime();ready(p);var current=store.get(id);validate(p,data.config(),op.equals("publish")||current!=null&&current.published()!=null);boolean unchanged=current!=null&&current.draft()==data;if(!unchanged)requireRuntimeReady(p,data);long validated=System.nanoTime();
        if(op.equals("publish")){if(publishWithBackings(p,data,expected))return "建筑正在后台应用；完成后建造改动自动热更新";}else if(!unchanged){validateBackings(data,null);store.recordLive(data,expected);if(current!=null&&current.published()!=null)syncBackings(data,null);store.flushAsync();}
        long saved=System.nanoTime();
        // Immutable prior edits remain queued; recording/import never wait for disk IO.
        recording.remove(p.getUUID());recordingCards.remove(p.getUUID());previews.remove(p.getUUID());
        if(op.equals("record")){originalEditors.remove(p.getUUID());recording.put(p.getUUID(),id);if(explicit)recordingCards.put(p.getUUID(),card);}
        if(op.equals("preview")){originalEditors.remove(p.getUUID());previews.put(p.getUUID(),new Preview(id,card));}
        refresh(p);
        long finished=System.nanoTime();if(finished-started>100_000_000L)RealityMod.LOGGER.info("Building commit {}: validation={}ms storage={}ms view={}ms positions={}",op,(validated-started)/1_000_000,(saved-validated)/1_000_000,(finished-saved)/1_000_000,data.original().size());
        return switch(op){case "preview"->"已保存上一张卡并切换到此建筑，仅你本人可见；未开始录制或上传";case "capture"->"真实范围已导入此卡；上一张卡已保存并结束编辑，功能数据仍按坐标共享，未上传";case "record"->"已启用此卡编辑；修改自动保存到这张卡，未上传前只改草稿";default->"建筑已上传并启用；显示按卡变化，功能数据按坐标共享";};
    }
    private static void releaseEditors(String id){
        for(var user:new ArrayList<>(recording.keySet()))if(id.equals(recording.get(user))){recording.remove(user);recordingCards.remove(user);}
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
        var remaining=store.get(id);if(remaining==null||remaining.published()==null){for(var level:server.getAllLevels())BuildingNativeBackings.of(level).forget(level,id,BuildingSceneService::buildingEnabled);}else syncBackings(remaining.published(),null);backingsChanged();
        // Invalidate in-flight scans only after successful deletion; a failed disk write keeps the card intact.
        captures.entrySet().removeIf(e->e.getValue().scene.equals(id));
        for(var user:new ArrayList<>(recording.keySet()))if(id.equals(recording.get(user))&&(all||ids.contains(recordingCards.getOrDefault(user,""))||old!=null&&ids.contains(old.draft().config().entryCard()))){recording.remove(user);recordingCards.remove(user);captureMessages.remove(user);}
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
            if(object.has("pendingCopy"))throw new IllegalStateException("建筑复制尚未完成");
            validate(actor,config,true);var next=entry.draft().configure(config);
            // An enlarged area needs an explicit, bounded initialization before it can replace a live view.
            for(String card:config.flow()==null?List.of(config.entryCard()):cardIds(config))if(!next.initialized(card))throw new IllegalStateException("范围已保存；请切换并编辑新范围完成初始化，当前运行建筑仍保留");
            validateBackings(next,null);store.recordLive(next,entry.revision());syncBackings(next,null);
        }catch(Exception error){notices.add("建筑设置已保存草稿，未热更新："+error.getMessage());}
        return notices;
    }
    private static List<String> cardIds(BuildingScene.Config config){var ids=new ArrayList<String>();if(!config.rootRemoved())ids.add("base");for(var card:config.phases())ids.add(card.id());return ids;}
    private static JsonObject response(ServerPlayer p,String message){
        var out=new JsonObject();out.addProperty("savePending",store.hasPendingWrites());out.addProperty("saveError",saveFailed);out.addProperty("message",message);out.addProperty("recording",recording.getOrDefault(p.getUUID(),""));out.addProperty("recordingCard",recordingCards.getOrDefault(p.getUUID(),""));var preview=previews.get(p.getUUID());out.addProperty("previewScene",preview==null?"":preview.scene);out.addProperty("previewCard",preview==null?"":preview.card);var rows=new JsonArray();
        out.addProperty("editingOriginal",originalEditors.contains(p.getUUID()));
        var external=BuildingExternalEdits.status(p);if(external!=null){out.add("externalEdit",external);out.addProperty("message","Axiom 正在分片处理："+external.get("pending").getAsInt()+" 批；准备完成后提交，随后自动保存");}
        var collaborators=new JsonArray();for(var entry:recording.entrySet()){var peer=server.getPlayerList().getPlayer(entry.getKey());if(peer==null)continue;var row=new JsonObject();row.addProperty("player",peer.getGameProfile().getName());row.addProperty("sceneId",entry.getValue());row.addProperty("cardId",recordingCards.getOrDefault(entry.getKey(),""));collaborators.add(row);}out.add("editors",collaborators);
        var task=captures.get(p.getUUID());if(task!=null){var progress=new JsonObject();progress.addProperty("visited",task.visited);progress.addProperty("total",task.total);out.add("scan",progress);out.addProperty("message","正在分批读取建筑范围："+task.visited+" / "+task.total+" 格；完成前不改变原卡片");}
        for(var entry:uploads.entrySet())if(entry.getValue().player().equals(p.getUUID())){var progress=new JsonObject();progress.addProperty("sceneId",entry.getKey());progress.addProperty("phase","saving");out.add("upload",progress);out.addProperty("message","建筑正在后台上传；完成前继续使用旧版本");break;}
        // Status reads never enumerate cells or count blocks; construction only needs save state.
        for(var entry:store.all()){var row=new JsonObject();var c=entry.draft().config();row.addProperty("id",c.id());if(entry.lastCopyId()!=null)row.addProperty("lastCopyId",entry.lastCopyId());row.addProperty("revision",entry.revision());row.addProperty("published",entry.published()!=null);row.addProperty("enabled",entry.enabled());row.addProperty("activePhase",recording.getOrDefault(p.getUUID(),"").equals(c.id())?editingCard(p,c):preview!=null&&preview.scene.equals(c.id())?preview.card:phase(p,c));row.addProperty("hasUnpublishedChanges",entry.draft()!=entry.published());rows.add(row);}out.add("entries",rows);return out;
    }
    private static List<Selection> selections(ServerPlayer p){
        if(originalEditors.contains(p.getUUID())){if(p.hasPermissions(2)&&p.isCreative())return List.of();originalEditors.remove(p.getUUID());}
        var result=new ArrayList<Selection>();String edit=recording.get(p.getUUID()),dim=p.level().dimension().location().toString();
        if(!p.hasPermissions(2))previews.remove(p.getUUID());var preview=previews.get(p.getUUID());
        if(preview!=null){var entry=store.get(preview.scene);String card=preview.card;if(entry==null||!entry.draft().config().dimension().equals(dim)||!card.equals("base")&&entry.draft().config().phases().stream().noneMatch(phase->phase.id().equals(card))){previews.remove(p.getUUID());preview=null;}}
        for(var entry:store.all()){boolean personal=entry.draft().config().id().equals(edit),viewing=preview!=null&&preview.scene.equals(entry.draft().config().id());var data=personal||viewing?entry.draft():entry.enabled()?entry.published():null;if(data!=null&&data.config().dimension().equals(dim)){String card=personal?editingCard(p,data.config()):viewing?preview.card:phase(p,data.config());if(card.isEmpty())continue;data.config().boxFor(card);result.add(new Selection(data,card,personal||viewing));}}
        result.sort(Comparator.comparing(Selection::personalOverride).reversed().thenComparing(Comparator.<Selection>comparingInt(s->s.data.config().priority()).reversed()).thenComparing(s->s.data.config().id()));return result;
    }
    /** Replace only edited coordinates. Unapplied drafts only update collaborators; applied snapshots update all affected viewers. */
    private static void refreshEditedCells(ServerPlayer editor,BuildingScene.Recording before,BuildingScene.Recording after,Set<BlockPos> positions){
        var players=new LinkedHashSet<ServerPlayer>(server.getPlayerList().getPlayers());players.add(editor);
        for(var p:players){
            var v=views.get(p.getUUID());if(v==null){if(p==editor)refresh(p);continue;}
            if(v.selections.stream().noneMatch(s->s.data==before))continue;
            var selected=selections(p);boolean compatible=selected.size()==v.selections.size();
            for(int i=0;compatible&&i<selected.size();i++){var old=v.selections.get(i);var next=selected.get(i);compatible=(next.data==old.data||old.data==before&&next.data==after)&&next.phase.equals(old.phase)&&next.personalOverride==old.personalOverride;}
            if(!compatible){refresh(p);continue;}
            for(var pos:positions){
                BlockState next=null;boolean legacy=false;String key=point(pos).key();
                for(var s:selected){var cell=s.lookup.apply(point(pos));if(cell==null)continue;
                    var state=parse(p.serverLevel(),cell.block());if(s.data.config().flow()==null&&protectedBlock(state))continue;next=state;legacy=s.data.config().flow()==null;break;}
                var old=v.blocks.get(pos);if(Objects.equals(old,next))continue;
                if(next==null){v.blocks.remove(pos);editableChunk(v,ChunkPos.asLong(pos)).remove(pos);}else{v.blocks.put(pos.immutable(),next);if(old==null)editableChunk(v,ChunkPos.asLong(pos)).add(pos.immutable());}
                if(legacy)v.legacy.add(pos.immutable());else v.legacy.remove(pos);v.pending.add(pos.immutable());
            }
            v.renderRevision++;v.selections=List.copyOf(selected);enforceMenu(p,false);
        }
    }
    private static BuildingPendingSet editableChunk(View v,long chunk){if(v.ownedChunks.add(chunk)){var copy=new BuildingPendingSet();var old=v.chunks.get(chunk);if(old!=null)copy.addAll(old);v.chunks.put(chunk,copy);}return v.chunks.get(chunk);}
    public static void refresh(ServerPlayer p){
        syncNativeEditors();
        if(store==null||p.getServer()!=server)return;var v=views.computeIfAbsent(p.getUUID(),k->new View());String dim=p.level().dimension().location().toString();if(!v.dimension.equals(dim)){v.blocks=Map.of();v.snapshot=null;v.pending.clear();v.selections=List.of();v.chunks=Map.of();v.legacy=Set.of();v.dimension=dim;}
        var selected=selections(p);if(selected.equals(v.selections))return;
        boolean sameProjection=selected.size()==v.selections.size();for(int i=0;sameProjection&&i<selected.size();i++)sameProjection=selected.get(i).data==v.selections.get(i).data&&selected.get(i).phase.equals(v.selections.get(i).phase);
        if(sameProjection){v.selections=List.copyOf(selected);return;}
        v.renderRevision++;
        var shared=rendered(p,selected);var next=shared.blocks();
        v.legacy=new BuildingSetOverlay(shared.legacy());v.fullBuilds++;
        transitions.keySet().removeIf(Transition::stale);var transition=new Transition(v.snapshot,shared);var changes=transitions.get(transition);
        if(changes==null){changes=next.difference(v.snapshot==null?null:v.snapshot.blocks());transitions.put(transition,changes);while(transitions.size()>8)transitions.remove(transitions.keySet().iterator().next());}
        v.pending.addChunks(changes,watching.getOrDefault(p.getUUID(),Set.of()));if(v.blocks instanceof BuildingViewOverlay overlay)for(var pos:overlay.changedPositions())if(watching.getOrDefault(p.getUUID(),Set.of()).contains(ChunkPos.asLong(pos)))v.pending.add(pos);v.pending.prioritize(p.blockPosition());v.snapshot=shared;v.blocks=new BuildingViewOverlay(next);v.selections=List.copyOf(selected);
        v.chunks=new HashMap<>(shared.chunks());v.ownedChunks.clear();var backings=BuildingNativeBackings.of(p.serverLevel());for(var pos:backings.positions())if(backings.installed(pos))v.pending.add(pos);enforceMenu(p,false);
    }
    private static Rendered rendered(ServerPlayer p,List<Selection> selected){
        // Ordering already includes personal priority; the boolean itself does not change pixels.
        var key=selected.stream().map(s->new Selection(s.data,s.phase,false)).toList();var cached=rendered.get(key);if(cached!=null)return cached;
        var level=p.serverLevel();
        var next=new BuildingProjectionMap(selected.stream().map(s->s.data.projectionSlices(s.phase)).toList(),selected.stream().map(s->s.data.config().flow()==null).toList(),text->parse(level,text),BuildingSceneService::protectedBlock);
        var result=new Rendered(next,next.legacy(),Collections.unmodifiableMap(next.chunks()));
        if(next.estimatedCells()<=RENDER_CACHE_CELLS){rendered.put(key,result);renderedCells+=next.estimatedCells();while(rendered.size()>8||renderedCells>RENDER_CACHE_CELLS){var it=rendered.entrySet().iterator();renderedCells-=it.next().getValue().blocks().estimatedCells();it.remove();}}
        return result;
    }
    /** Server collision/selection uses the same per-player view as the vanilla network projection. */
    public static BlockState visual(ServerPlayer p,BlockPos pos,BlockState actual){if(store==null||p.getServer()!=server)return actual;var original=BuildingNativeBackings.of(p.serverLevel()).original(pos,actual);var v=views.get(p.getUUID());if(v==null||!v.dimension.equals(p.level().dimension().location().toString())||!v.blocks.containsKey(pos))return original;if(reserved(p,pos,actual))return actual;var target=v.blocks.get(pos);return target.getBlock()==actual.getBlock()&&BuildingSceneBlocks.shared(actual)?actual:target;}
    public static boolean managed(ServerPlayer p,BlockPos pos){var v=views.get(p.getUUID());return v!=null&&v.dimension.equals(p.level().dimension().location().toString())&&v.blocks.containsKey(pos)&&!reserved(p,pos,actual(p.serverLevel(),pos));}
    public static <T> T reading(ServerPlayer p,Supplier<T> call){var previous=READ_VIEW.get();READ_VIEW.set(p);try{return call.get();}finally{if(previous==null)READ_VIEW.remove();else READ_VIEW.set(previous);}}
    public static BlockState scoped(Level level,BlockPos pos,BlockState original){var p=READ_VIEW.get();return p!=null&&p.level()==level?visual(p,pos,original):original;}
    /** Do not mutate shared broadcast packets: each recipient receives a separate immutable copy. */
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
    private static void sendPending(ServerPlayer p){
        var v=views.get(p.getUUID());if(v==null||p.connection==null)return;var watched=watching.getOrDefault(p.getUUID(),Set.of());var sections=new LinkedHashMap<SectionPos,Map<BlockPos,BlockState>>();var light=new LinkedHashMap<BlockPos,Boolean>();
        boolean renderFence=p.connection.hasChannel(com.reality.neoforge.network.creator.BuildingRenderBoundary.TYPE);
        if(renderFence&&!v.pending.isEmpty()&&(!v.renderOpen||v.sentRenderRevision!=v.renderRevision)){
            v.renderOpen=true;v.sentRenderRevision=v.renderRevision;v.renderSequence=++nextRenderSequence;
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,new com.reality.neoforge.network.creator.BuildingRenderBoundary(p.level().dimension().location(),v.renderSequence,true));
        }
        long deadline=System.nanoTime()+2_000_000L;SectionPos processing=null;int manifests=0;var layerPreparing=new HashSet<SectionPos>();
        for(int budget=0;budget<com.reality.neoforge.network.creator.BuildingSceneLightPayload.MAX_BATCH&&!v.pending.isEmpty();budget++){
            var next=v.pending.firstSection();if(!next.equals(processing)){if(budget>0&&System.nanoTime()>=deadline)break;processing=next;
                if(!watched.contains(ChunkPos.asLong(next.x(),next.z()))){v.pending.removeSection(next);continue;}
                if(manifests<32&&v.pending.sectionSize(next)>=BuildingCacheServer.MIN_CACHE_CELLS){var result=BuildingCacheServer.useOrCompose(p,next,v.pending.sectionMask(next));
                    if(result==BuildingCacheServer.ComposeResult.APPLIED){v.pending.removeSection(next);manifests++;budget+=63;continue;}
                    if(result==BuildingCacheServer.ComposeResult.PREPARING)layerPreparing.add(next);
                }
            }
            var pos=v.pending.pollFirst();if(!watched.contains(ChunkPos.asLong(pos)))continue;var state=actual(p.serverLevel(),pos);if(state!=null){var shown=visual(p,pos,state);sections.computeIfAbsent(SectionPos.of(pos),k->new LinkedHashMap<>()).put(pos,shown);light.put(pos,shown!=state||managed(p,pos));}
        }
        for(var entry:sections.entrySet())if(!layerPreparing.contains(entry.getKey())&&BuildingCacheServer.useOrOffer(p,entry.getKey(),entry.getValue(),light))entry.getValue().keySet().forEach(light::remove);else p.connection.send(packet(entry.getValue()));
        for(var map:sections.values())for(var e:map.entrySet())if(e.getValue().hasBlockEntity())try{var data=entityPacket(p,e.getKey());if(data!=null)p.connection.send(data);}catch(Exception error){RealityMod.LOGGER.warn("Native block data refresh failed at {}",e.getKey(),error);}
        if(!light.isEmpty())net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,new com.reality.neoforge.network.creator.BuildingSceneLightPayload(p.level().dimension().location(),light));
        if(renderFence&&v.renderOpen&&v.pending.isEmpty()){
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,new com.reality.neoforge.network.creator.BuildingRenderBoundary(p.level().dimension().location(),v.renderSequence,false));
            v.renderOpen=false;
        }
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        if(server!=event.getServer()||store==null)return;
        BuildingCacheServer.tick();
        syncNativeEditors();
        // ChunkEvent.Load can precede registration in ServerChunkCache. Reconcile next tick,
        // never load another chunk and never scan its structural cells.
        var loaded=loadedBackings.iterator();for(int n=0;n<32&&loaded.hasNext();n++){var chunk=loaded.next();loaded.remove();var nativeBlocks=BuildingNativeBackings.of(chunk.level());for(var pos:nativeBlocks.positions(chunk.chunk()))nativeBlocks.reconcile(chunk.level(),pos,BuildingSceneService::buildingEnabled);}
        long deadline=System.nanoTime()+4_000_000L;
        for(var task:List.copyOf(captures.values())){
            if(System.nanoTime()>=deadline)break;var p=server.getPlayerList().getPlayer(task.player);
            if(p==null){captures.remove(task.player);continue;}
            try{if(task.advance(p,4096,deadline)){captures.remove(task.player);captureMessages.put(task.player,task.finish.finish(task.data));}}
            catch(Exception e){captures.remove(task.player);String message="建筑操作未完成，原卡片保留："+e.getMessage();captureMessages.put(task.player,message);p.sendSystemMessage(Component.literal(message));RealityMod.LOGGER.warn("Building capture cancelled without committing partial snapshot",e);}
        }
        BuildingExternalEdits.tick(server);
        try{pollSaving();if(server.getTickCount()%40==0&&!saveFailed)store.flushAsync();}catch(Exception e){RealityMod.LOGGER.error("Building autosave failed; dirty snapshots retained for retry",e);for(var id:recording.keySet()){var p=server.getPlayerList().getPlayer(id);if(p!=null)p.sendSystemMessage(Component.literal("建筑录制保存失败，已暂停新增改动；请勿关闭服务器，在编辑器读取记录以重试。"));}}
        var online=server.getPlayerList().getPlayers();long networkDeadline=System.nanoTime()+8_000_000L;
        for(int index=0;index<online.size();index++){var p=online.get((index+Math.floorMod(server.getTickCount(),online.size()))%online.size());
            if(recording.containsKey(p.getUUID())&&(!p.hasPermissions(2)||!p.isCreative())){recording.remove(p.getUUID());recordingCards.remove(p.getUUID());}
            var v=views.get(p.getUUID());if(v!=null&&server.getTickCount()<v.retryTick)continue;
            try{if(server.getTickCount()%5==0)refresh(p);enforceMenu(p,false);if(System.nanoTime()<networkDeadline)sendPending(p);if(v!=null)v.lastError="";}catch(Exception e){v=views.computeIfAbsent(p.getUUID(),k->new View());v.retryTick=server.getTickCount()+100;String message=e.toString();if(!message.equals(v.lastError))RealityMod.LOGGER.error("Building scene update failed for {}; original world unchanged",p.getUUID(),e);v.lastError=message;}
        }
    }
    @SubscribeEvent public static void sent(ChunkWatchEvent.Sent e){if(store==null||e.getPlayer().level()!=e.getLevel())return;watching.computeIfAbsent(e.getPlayer().getUUID(),k->new HashSet<>()).add(e.getPos().toLong());refresh(e.getPlayer());var v=views.get(e.getPlayer().getUUID());if(v!=null){var positions=v.chunks.get(e.getPos().toLong());if(positions!=null)v.pending.addAll(positions);v.pending.addAll(BuildingNativeBackings.of(e.getLevel()).positions(e.getPos().toLong()));}}
    @SubscribeEvent public static void loaded(net.neoforged.neoforge.event.level.ChunkEvent.Load e){if(store==null||!(e.getLevel() instanceof ServerLevel level)||level.getServer()!=server)return;loadedBackings.add(new LoadedSection(level,e.getChunk().getPos().toLong()));}
    @SubscribeEvent public static void unwatch(ChunkWatchEvent.UnWatch e){var chunks=watching.get(e.getPlayer().getUUID());if(chunks!=null)chunks.remove(e.getPos().toLong());var view=views.get(e.getPlayer().getUUID());if(view!=null)view.pending.removeChunk(e.getPos().x,e.getPos().z);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){originalEditors.remove(e.getEntity().getUUID());captures.remove(e.getEntity().getUUID());captureMessages.remove(e.getEntity().getUUID());recording.remove(e.getEntity().getUUID());recordingCards.remove(e.getEntity().getUUID());previews.remove(e.getEntity().getUUID());views.remove(e.getEntity().getUUID());watching.remove(e.getEntity().getUUID());interactions.remove(e.getEntity().getUUID());menus.remove(e.getEntity().getUUID());}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e){originalEditors.remove(e.getEntity().getUUID());captures.remove(e.getEntity().getUUID());captureMessages.remove(e.getEntity().getUUID());previews.remove(e.getEntity().getUUID());views.remove(e.getEntity().getUUID());watching.remove(e.getEntity().getUUID());recording.remove(e.getEntity().getUUID());recordingCards.remove(e.getEntity().getUUID());interactions.remove(e.getEntity().getUUID());menus.remove(e.getEntity().getUUID());}
    private static BuildingSceneStore.Entry recording(ServerPlayer p,BlockPos pos){if(!p.hasPermissions(2)||!p.isCreative()||store==null)return null;var id=recording.get(p.getUUID());var e=id==null?null:store.get(id);return e!=null&&e.draft().config().dimension().equals(p.level().dimension().location().toString())&&e.draft().config().boxFor(editingCard(p,e.draft().config())).contains(point(pos))?e:null;}
    private static void checkRecordable(BlockState state){if(protectedBlock(state))throw new IllegalArgumentException("功能方块不参与建筑状态；保留原物、原内容和运行逻辑，需要修改请结束录制后单独编辑");}
    public static boolean externalRecording(ServerPlayer p){return server==p.getServer()&&recording.containsKey(p.getUUID());}
    public static boolean externalLocked(ServerPlayer p){return server==p.getServer()&&(recording.containsKey(p.getUUID())||previews.containsKey(p.getUUID()));}
    public static void externalCorrect(ServerPlayer p,Collection<BlockPos> positions){var view=views.get(p.getUUID());if(view!=null)view.pending.addAll(positions);}
    public static void externalCorrectSection(ServerPlayer p,BlockPos section){var view=views.get(p.getUUID());if(view!=null)view.pending.addSection(SectionPos.of(section.getX(),section.getY(),section.getZ()));}
    static BuildingExternalEdits.Target externalTarget(ServerPlayer p){
        if(!externalRecording(p)||store==null)return null;var entry=store.get(recording.get(p.getUUID()));if(entry==null)return null;
        return new BuildingExternalEdits.Target(entry.draft().config().id(),editingCard(p,entry.draft().config()),entry.draft().config().dimension());
    }
    static BuildingSceneStore.Entry externalEntry(ServerPlayer p,BuildingExternalEdits.Target target){
        ready(p);if(saveFailed)throw new IllegalStateException("自动保存失败，请先恢复保存");
        if(!p.isCreative()||!target.equals(externalTarget(p))||!p.level().dimension().location().toString().equals(target.dimension()))throw new IllegalStateException("编辑卡片、维度或权限已改变");
        if(uploads.containsKey(target.scene())||captures.values().stream().anyMatch(t->t.scene.equals(target.scene())))throw new IllegalStateException("建筑正在导入或应用，请稍后重试");
        return store.get(target.scene());
    }
    static BuildingScene.Recording externalPrepare(ServerPlayer p,BuildingExternalEdits.Target target,BuildingScene.Recording data,long revision,Map<BlockPos,BlockState> changes){
        if(externalEntry(p,target).revision()!=revision)throw new IllegalStateException("建筑被其他编辑修改，请重新执行此操作");
        var originals=new HashMap<String,BuildingScene.Cell>();var next=new HashMap<String,BuildingScene.Cell>();var box=data.config().boxFor(target.card());
        for(var e:changes.entrySet()){
            var pos=e.getKey();if(!box.contains(point(pos)))throw new IllegalArgumentException("修改超出当前建筑卡范围："+pos.toShortString());
            var real=actual(p.serverLevel(),pos);if(real==null)throw new IllegalArgumentException("修改涉及未加载区块，请先加载目标范围");
            if(!p.serverLevel().mayInteract(p,pos)||explicitlyReserved(p,pos,real))throw new IllegalArgumentException("目标被保护或有独立方块规则："+pos.toShortString());
            if(data.config().flow()==null){checkRecordable(real);checkRecordable(e.getValue());}
            var original=BuildingNativeBackings.of(p.serverLevel()).original(pos,real);
            String key=point(pos).key();originals.put(key,new BuildingScene.Cell(BlockStateParser.serialize(original)));next.put(key,new BuildingScene.Cell(BlockStateParser.serialize(e.getValue())));
        }
        var result=data.capture(target.card(),originals,next);validateBackings(result,changes.keySet());return result;
    }
    static void externalCommit(ServerPlayer p,BuildingExternalEdits.Target target,BuildingScene.Recording before,BuildingScene.Recording after,long revision)throws java.io.IOException{
        if(externalEntry(p,target).revision()!=revision)throw new IllegalStateException("建筑已变化，此批修改未覆盖其他人的改动");
        if(after!=before)store.recordLive(after,revision);
    }
    static void externalCommitted(ServerPlayer p,BuildingScene.Recording before,BuildingScene.Recording after){refreshEditedCells(p,before,after,Set.of());}
    static void externalRefresh(ServerPlayer p,BuildingScene.Recording data,Set<BlockPos> positions,boolean committed){
        if(committed){var current=store.get(data.config().id());if(current!=null&&(current.published()!=null||buildingEnabled(data.config().id())))syncBackings(data,positions);refreshEditedCells(p,data,data,positions);}
        var view=views.get(p.getUUID());if(view!=null)view.pending.addAll(positions);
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
        ready(p);if(saveFailed)throw new IllegalStateException("自动保存失败，录制暂停；请从编辑器读取记录重试保存");var e=recording(p,changes.keySet().iterator().next());if(e==null)throw new IllegalStateException("未开启此范围的创造录制");
        if(BuildingExternalEdits.busy(e.draft().config().id()))throw new IllegalStateException("Axiom 正在分片修改此建筑，请稍后继续建造");
        var originals=new LinkedHashMap<String,BuildingScene.Cell>();var next=new LinkedHashMap<String,BuildingScene.Cell>();String card=editingCard(p,e.draft().config());var box=e.draft().config().boxFor(card);
        for(var change:changes.entrySet()){var pos=change.getKey();if(!box.contains(point(pos)))throw new IllegalArgumentException("关联方块超出此建筑的录制范围");var original=actual(p.serverLevel(),pos);if(original==null||!p.serverLevel().mayInteract(p,pos))throw new IllegalArgumentException("关联方块未加载或没有建造权限");var target=parse(p.serverLevel(),change.getValue().block());if(e.draft().config().flow()==null){checkRecordable(original);checkRecordable(target);}if(explicitlyReserved(p,pos,original))throw new IllegalArgumentException("此位置有独立方块配置，请在原配置中编辑");original=BuildingNativeBackings.of(p.serverLevel()).original(pos,original);originals.put(point(pos).key(),new BuildingScene.Cell(BlockStateParser.serialize(original)));next.put(point(pos).key(),change.getValue());}
        if(captures.containsKey(p.getUUID())||captures.values().stream().anyMatch(task->task.scene.equals(e.draft().config().id())))throw new IllegalStateException("建筑正在读取范围，暂缓编辑；完成后继续");
        var changed=e.draft().capture(card,originals,next);if(changed==e.draft())return;var wanted=wantedBackings(changed,changes.keySet());BuildingNativeBackings.of(p.serverLevel()).validate(p.serverLevel(),wanted);store.recordLive(changed,e.revision());if(e.published()!=null||buildingEnabled(changed.config().id()))syncBackings(changed,changes.keySet(),wanted);refreshEditedCells(p,e.draft(),changed,changes.keySet());
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void right(PlayerInteractEvent.RightClickBlock e){
        if(!(e.getEntity() instanceof ServerPlayer p)||store==null)return;refresh(p);var stack=p.getItemInHand(e.getHand());var entry=recording(p,e.getPos());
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
        if(stack.getItem() instanceof BlockItem&&(managed(p,e.getPos())||managed(p,e.getPos().relative(e.getFace())))){e.setCanceled(true);e.setCancellationResult(InteractionResult.FAIL);correct(p,e.getPos());correct(p,e.getPos().relative(e.getFace()));}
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
        var entry=recording(p,e.getPos());if(entry==null&&!managed(p,e.getPos()))return;e.setCanceled(true);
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
            if(real==null)throw new IllegalStateException("功能方块所在区块未加载，请靠近后上传："+pos.toShortString());
            if(state.getBlock() instanceof BlueprintBlock||state.is(BuildingSceneBlocks.PRESERVED))continue;
            if(protectedBlock(real)&&!BuildingNativeBackings.of(level).installed(pos))continue;
            var previous=wanted.putIfAbsent(pos,state);if(previous!=null&&previous.getBlock()!=state.getBlock())throw new IllegalArgumentException("空坐标有多种功能方块，无法决定真实功能类型；请先在原世界明确放置一个功能方块，再导入："+pos.toShortString());
          }
        }return wanted;
    }
    private static void validateBackings(BuildingScene.Recording data,Set<BlockPos> touched){var level=buildingLevel(data);BuildingNativeBackings.of(level).validate(level,wantedBackings(data,touched));}
    private static void syncBackings(BuildingScene.Recording data,Set<BlockPos> touched){syncBackings(data,touched,wantedBackings(data,touched));}
    private static void syncBackings(BuildingScene.Recording data,Set<BlockPos> touched,Map<BlockPos,BlockState> wanted){var level=buildingLevel(data);var backings=BuildingNativeBackings.of(level);var changed=backings.update(level,data.config().id(),wanted,touched,BuildingSceneService::buildingEnabled);for(var player:server.getPlayerList().getPlayers())if(player.level()==level){var view=views.get(player.getUUID());if(view!=null)view.pending.addAll(changed);}}
    private static void reconcileBackings(){for(var level:server.getAllLevels()){var nativeBlocks=BuildingNativeBackings.of(level);for(var pos:nativeBlocks.positions())nativeBlocks.reconcile(level,pos,BuildingSceneService::buildingEnabled);}}
    private static void backingsChanged(){for(var player:server.getPlayerList().getPlayers()){var v=views.get(player.getUUID());if(v!=null)v.pending.addAll(BuildingNativeBackings.of(player.serverLevel()).positions());}}
    private static boolean publishStructure(ServerPlayer p,BuildingScene.Recording data,long expected,Map<BlockPos,BlockState> wanted)throws java.io.IOException{
        var old=store.get(data.config().id());if(old!=null&&old.published()==data&&old.enabled())return false;
        if(data.original().size()>4096){
            // Pin only already-validated functional chunks, never force-load the building's whole range.
            // Keep the validated request, not guessed original blocks; update reads actual state again.
            var level=buildingLevel(data);var chunks=new HashSet<ChunkPos>();for(var pos:wanted.keySet())chunks.add(new ChunkPos(pos));
            var upload=new Upload(p.getUUID(),data,level,Map.copyOf(wanted),chunks);
            try{for(var chunk:chunks)level.getChunkSource().addRegionTicket(PUBLICATION_TICKET,chunk,0,data.config().id());if(old==null)expected=store.record(data,expected).revision();store.publishAsync(data,expected);uploads.put(data.config().id(),upload);return true;}
            catch(RuntimeException e){upload.release();throw e;}
        }
        store.publish(data,expected);return false;
    }
    public static boolean nativeVisible(ServerPlayer p,BlockPos pos){
        var real=actual(p.serverLevel(),pos);return real!=null&&visual(p,pos,real).getBlock()==real.getBlock();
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
        var before=p.containerMenu;if(refresh)refresh(p);if(before!=p.containerMenu)return false;var access=menus.get(p.getUUID());if(access==null)return true;
        if(p.containerMenu!=access.menu){menus.remove(p.getUUID());return true;}
        if(!access.dimension.equals(p.level().dimension().location().toString())||access.positions.stream().anyMatch(pos->!nativeVisible(p,pos))){menus.remove(p.getUUID());p.closeContainer();return false;}return true;
    }
    private static void correct(ServerPlayer p,BlockPos pos){var state=actual(p.serverLevel(),pos);if(state!=null&&p.connection!=null)p.connection.send(new ClientboundBlockUpdatePacket(pos,visual(p,pos,state)));}
}
