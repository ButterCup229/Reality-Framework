package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.creator.render.RenderPressureTelemetry;
import com.reality.neoforge.creator.variables.ExternalVariableService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.buildingcache.ClientBuildingCache;
import net.minecraft.client.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.*;

/** Opt-in isolated real-client protocol test. Never runs against the user's play client. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class BuildingCacheClientSmoke {
    private static final BlockPos POS=new BlockPos(704,64,704);
    private static final BlockPos MANIFEST_HOLE=new BlockPos(710,78,718);
    private static final VariableId VALUE=VariableId.parse("buildingcache:phase");
    private static final String ID=UUID.randomUUID().toString();
    private static final String LOWER_ID=UUID.randomUUID().toString();
    private static final boolean MANIFEST=Boolean.getBoolean("reality.buildingManifestSmoke");
    private static final boolean PAIRED_SECTIONS=Boolean.getBoolean("reality.buildingPairedSectionSmoke");
    private static boolean opened,starting,finished;private static volatile boolean ready;private static volatile Throwable failed;
    private static int ticks;private static long downloaded,hits,beforeRepeat,beforeRepeatDirty;private static JsonObject doc;
    private static java.util.concurrent.CompletableFuture<Void> samplerReload;
    private static long samplerTablesBeforeReload;
    private static int sodiumMeshChecks;
    private static boolean scheduleSelected;
    private static Runnable restoreSchedule=()->{};
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("reality.buildingCacheSmoke")||finished)return;var mc=Minecraft.getInstance();
        try{
            if(!mc.gameDirectory.toPath().toRealPath().getFileName().toString().equals("run-building-scene-smoke"))throw new AssertionError("Unsafe cache smoke directory");
            selectDiagnosticSchedule();
            mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(5);mc.options.framerateLimit().set(60);
            if(!opened&&mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen&&mc.getOverlay()==null){opened=true;mc.createWorldOpenFlows().openWorld("BuildingQA",()->{throw new AssertionError("Fixture world missing");});}
            if(failed!=null)throw new AssertionError("Server fixture failed",failed);if(mc.player==null||mc.level==null)return;
            if(!starting){
                if(net.neoforged.fml.ModList.get().isLoaded("sodium")){
                    if(System.getProperty("reality.sodiumPeekPrototype")!=null||System.getProperty("reality.sodiumPeekWindow")!=null
                            ||!com.reality.neoforge.compat.sodium.SodiumPeekBackend.enabled())
                        throw new AssertionError("Main-world smoke must exercise default Sodium configuration");
                }
                starting=true;mc.getSingleplayerServer().execute(()->{try{setup(actor(mc));ready=true;}catch(Throwable e){failed=e;}});
            }
            if(!ready)return;int stage=ticks/140,step=ticks++%140;mc.setScreen(null);
            if(stage>=8){
                if(net.neoforged.fml.ModList.get().isLoaded("sodium")){
                    int expectedChecks=PAIRED_SECTIONS?16:8;
                    if(sodiumMeshChecks!=expectedChecks)throw new AssertionError("Missing actual Sodium mesh checks: "+sodiumMeshChecks);
                    RealityMod.LOGGER.info("SODIUM_MAINWORLD_DEFAULT_PASS explicit_enable_properties=false mesh_checks={}",sodiumMeshChecks);
                }
                if(com.reality.common.diagnostics.PipelineMetrics.ENABLED){
                    var rows=com.reality.common.diagnostics.PipelineMetrics.snapshot();
                    for(var required:List.of("CACHE_READ","CACHE_WRITE","BLOB_DECODE","CONTENT_HASH","STATE_RESOLVE","STRUCTURE_APPLY","REFRESH_DISPATCH","CACHE_WORKER_WAIT"))
                        if(rows.stream().noneMatch(row->row.stage().name().equals(required)&&row.calls()>0))
                            throw new AssertionError("Unexercised pipeline stage: "+required);
                    if(MANIFEST&&rows.stream().noneMatch(row->row.stage().name().equals("CLIENT_COMPOSE")&&row.units()>0))
                        throw new AssertionError("Composition stage not exercised");
                    RenderPressureTelemetry.writeStages(java.nio.file.Path.of(System.getProperty("reality.pipelineMetricsDir")));
                    RealityMod.LOGGER.info("PIPELINE_METRICS_PASS stages={}",rows.size());
                }
                if(com.reality.neoforge.client.refresh.NativeRenderMetrics.ENABLED){
                    var metrics=com.reality.neoforge.client.refresh.NativeRenderMetrics.TOTALS.snapshot();
                    if(metrics.completed()==0||metrics.uploads()==0||metrics.bytes()==0||metrics.failed()!=0||metrics.failedUploads()!=0)
                        throw new AssertionError("Native renderer probe not exercised or failed: "+metrics);
                    RealityMod.LOGGER.info("NATIVE_RENDER_METRICS_PASS {}",metrics);
                }
                if(com.reality.neoforge.client.refresh.SamplerLocationDiagnostics.VERIFY){
                    var counts=com.reality.neoforge.client.refresh.SamplerLocationDiagnostics.counts();
                    if(samplerReload==null||!samplerReload.isDone()||samplerReload.isCompletedExceptionally()
                            ||counts.tables()<=samplerTablesBeforeReload||counts.verified()==0)
                        throw new AssertionError("Sampler reuse/reload was not exercised: "+counts);
                    RealityMod.LOGGER.info("SHADER_SAMPLER_VERIFY_PASS {}",counts);
                }
                var staged=com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().applicationDiagnostics();
                if(com.reality.neoforge.client.refresh.ClientRenderConfig.applyWaitTicks()>0&&staged.released()==0)
                    throw new AssertionError("Section application staging was not exercised: "+staged);
                finished=true;restoreSchedule.run();RealityMod.LOGGER.info("BUILDING_CACHE_CLIENT_PASS manifest={} pairedSections={} progressive refresh, background download, hot hash switch, disk reread without body transfer, rapid supersession, chunk reentry, glow-to-stone lighting, real mesh layers/air, server-approved cleanup; {} staging={}",MANIFEST,PAIRED_SECTIONS,ClientBuildingCache.diagnostics(),staged);mc.stop();return;}
            if(step==0){
                if(stage==2){downloaded=ClientBuildingCache.diagnostics().receivedBytes();hits=ClientBuildingCache.diagnostics().hits();var hot=ClientBuildingCache.class.getDeclaredField("hot");hot.setAccessible(true);((Map<?,?>)hot.get(null)).clear();var memory=ClientBuildingCache.class.getDeclaredField("retained");memory.setAccessible(true);memory.setLong(null,0);}
                mc.getSingleplayerServer().execute(()->{try{var p=actor(mc);if(stage==1||stage==3)set(p,1);if(stage==2||stage==6)set(p,0);if(stage==5)set(p,2);if(stage==4)p.teleportTo(p.serverLevel(),3000.5,70,3000.5,Set.of(),0,0);if(stage==7){for(String id:MANIFEST?List.of(ID,LOWER_ID):List.of(ID)){var store=store();var body=new JsonObject();body.addProperty("operation","delete");body.addProperty("sceneId",id);body.addProperty("expectedRevision",store.get(id).revision());body.addProperty("all",true);BuildingSceneService.executeAsync(p,body,null).whenComplete((r,e)->{if(e!=null)failed=e;});}}}catch(Throwable e){failed=e;}});
            }
            int rapidStart=1;
            if(stage==3&&(step==rapidStart||step==rapidStart+1)){final int phase=step==rapidStart?0:1;mc.getSingleplayerServer().execute(()->set(actor(mc),phase));}
            if(stage==0&&step==40)dropReadyForRetry();
            if(stage==4&&step==40)mc.getSingleplayerServer().execute(()->actor(mc).teleportTo(actor(mc).serverLevel(),698.5,68,698.5,Set.of(),-45,10));
            if(stage==2&&step==80){beforeRepeat=ClientBuildingCache.applyDiagnostics().cells();beforeRepeatDirty=ClientBuildingCache.applyDiagnostics().renderNotifications();mc.getSingleplayerServer().execute(()->BuildingSceneService.cacheReady(actor(mc)));}
            if(stage==6&&step==80){mc.level.setBlock(POS,Blocks.GOLD_BLOCK.defaultBlockState(),19);mc.getSingleplayerServer().execute(()->BuildingSceneService.cacheReady(actor(mc)));}
            if(stage==7&&step==60)ClientBuildingCache.clean();
            if(stage==3&&step==125&&com.reality.neoforge.client.refresh.SamplerLocationDiagnostics.VERIFY){
                samplerTablesBeforeReload=com.reality.neoforge.client.refresh.SamplerLocationDiagnostics.counts().tables();
                samplerReload=mc.reloadResourcePacks();
            }
            if(step==120){
                var expected=stage==0||stage==2||stage==6?Blocks.STONE:stage==7?Blocks.AIR:stage==5?Blocks.GLOWSTONE:Blocks.GLASS;
                if(mc.level.getBlockState(POS).getBlock()!=expected)throw new AssertionError("Cache stage "+stage+" saw "+mc.level.getBlockState(POS)+", expected "+expected+" player="+mc.player.position()+" cache="+ClientBuildingCache.diagnostics()+" apply="+ClientBuildingCache.applyDiagnostics());
                if(MANIFEST&&!mc.level.getBlockState(MANIFEST_HOLE).isAir())throw new AssertionError("Upper layer explicit air did not override the lower layer");
                var state=ClientBuildingCache.diagnostics();if(stage==1&&state.receivedBytes()==0)throw new AssertionError("No actual cache body downloaded");
                if(stage==0&&!((Map<?,?>)cacheField("reliable")).isEmpty())throw new AssertionError("Dropped handshake was not retried and acknowledged");
                if(stage==2&&(state.receivedBytes()!=downloaded||state.hits()<=hits))throw new AssertionError("Disk reuse failed: "+state);
                if(stage==2&&ClientBuildingCache.applyDiagnostics().skipped()<4096)throw new AssertionError("Repeated unchanged section was not skipped");
                if(stage==2&&(ClientBuildingCache.applyDiagnostics().cells()!=beforeRepeat||ClientBuildingCache.applyDiagnostics().renderNotifications()!=beforeRepeatDirty))throw new AssertionError("Same-hash repeat still reads world cells or dirties meshes");
                if(stage==7&&state.deleted()==0)throw new AssertionError("Approved obsolete cache not removed: "+state);
                int light=mc.level.getBrightness(LightLayer.BLOCK,POS);
                if(stage==5&&light!=15||stage==6&&light!=0)throw new AssertionError("Stale block light after switch: stage="+stage+" light="+light);
                verifyMesh(mc,expected,POS);
                if(PAIRED_SECTIONS)verifyMesh(mc,expected,POS.offset(16,0,0));
                if(stage==3&&ClientBuildingCache.applyDiagnostics().renderNotifications()==0)throw new AssertionError("Cache render batching not exercised");
                if(stage==3&&MANIFEST){var recipe=(Map<?,?>)cacheField("hot");boolean composed=false;for(Object value:recipe.values()){var blob=value.getClass().getDeclaredMethod("blob");blob.setAccessible(true);if(((com.reality.common.creator.building.cache.BuildingCacheBlob)blob.invoke(value)).cellCount()==4096)composed=true;}if(!composed)throw new AssertionError("Two half-section layers were never composed into a complete cached result");}
                if(stage==3&&MANIFEST)mc.getSingleplayerServer().execute(()->{try{var field=BuildingCacheServer.class.getDeclaredField("manifestUses");field.setAccessible(true);long used=field.getLong(null);if(used==0)throw new AssertionError("Manifest path was not exercised");RealityMod.LOGGER.info("BUILDING_MANIFEST_NATIVE_USES {}",used);}catch(Throwable error){failed=error;}});
                RealityMod.LOGGER.info("BUILDING_CACHE_CLIENT_STAGE stage={} state={} apply={} refreshDispatch={}",stage,state,ClientBuildingCache.applyDiagnostics(),
                        com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().dispatchDiagnostics());
                RealityMod.LOGGER.info("BUILDING_CACHE_APPLICATION_STAGE stage={} {}",stage,
                        com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().applicationDiagnostics());
                if(stage==3)Screenshot.grab(mc.gameDirectory,"building-cache-warm-glass.png",mc.getMainRenderTarget(),m->{});
            }
        }catch(Throwable e){finished=true;restoreSchedule.run();RealityMod.LOGGER.error("BUILDING_CACHE_CLIENT_FAIL",e);mc.stop();}
    }
    @SuppressWarnings({"rawtypes","unchecked"}) private static void selectDiagnosticSchedule()throws Exception{
        if(scheduleSelected)return;scheduleSelected=true;
        if(Boolean.getBoolean("reality.cacheSmokeVisibleFirst")){
            var restores=new ArrayList<Runnable>();restoreSchedule=()->restores.forEach(Runnable::run);
            for(String name:List.of("ORDER","SECTIONS","BACKGROUND_SECTIONS")){
                var field=com.reality.neoforge.client.refresh.ClientRenderConfig.class.getDeclaredField(name);field.setAccessible(true);
                var value=(net.neoforged.neoforge.common.ModConfigSpec.ConfigValue)field.get(null);Object old=value.get();
                restores.add(()->value.set(old));
                value.set(name.equals("ORDER")?com.reality.neoforge.client.refresh.ClientRenderConfig.RefreshOrder.VISIBLE_FIRST:16);
            }
        }
        RealityMod.LOGGER.info("BUILDING_CACHE_SMOKE_SCHEDULE order={} sections={} background={}",
                com.reality.neoforge.client.refresh.ClientRenderConfig.order(),com.reality.neoforge.client.refresh.ClientRenderConfig.sections(),
                com.reality.neoforge.client.refresh.ClientRenderConfig.backgroundSections());
    }
    private static void verifyMesh(Minecraft mc,net.minecraft.world.level.block.Block expected,BlockPos pos)throws Exception{
        if(mc.level.getBlockState(pos).getBlock()!=expected)throw new AssertionError("Unexpected state at "+pos);
        if(!mc.levelRenderer.isSectionCompiled(pos))throw new AssertionError("Visible section never compiled: "+pos);
        if(net.neoforged.fml.ModList.get().isLoaded("sodium")){verifySodiumMesh(expected,pos);return;}
        verifyMeshAt(mc,expected,pos);
    }
    private static net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection renderSection(Minecraft mc,BlockPos pos)throws Exception{
        var field=net.minecraft.client.renderer.LevelRenderer.class.getDeclaredField("viewArea");field.setAccessible(true);Object area=field.get(mc.levelRenderer);
        var lookup=area.getClass().getDeclaredMethod("getRenderSectionAt",BlockPos.class);lookup.setAccessible(true);
        return (net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection)lookup.invoke(area,pos);
    }
    private static void verifyMeshAt(Minecraft mc,net.minecraft.world.level.block.Block expected,BlockPos pos)throws Exception{
        var section=renderSection(mc,pos);var mesh=section.getCompiled();
        if(expected==Blocks.AIR){if(!mesh.hasNoRenderableLayers())throw new AssertionError("Air section retained old geometry");return;}
        var expectedLayer=net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(expected.defaultBlockState());
        for(var layer:net.minecraft.client.renderer.RenderType.chunkBufferLayers())if(mesh.isEmpty(layer)==(layer==expectedLayer))throw new AssertionError("Stale mesh: "+expected+" expected layer="+expectedLayer+" actual layer="+layer+" empty="+mesh.isEmpty(layer));
    }
    private static Object readField(Object instance,String name)throws Exception{var f=instance.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(instance);}
    private static void verifySodiumMesh(net.minecraft.world.level.block.Block expected,BlockPos pos)throws Exception{
        var renderer=Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer").getMethod("instance").invoke(null);
        var manager=readField(renderer,"renderSectionManager");var sections=(it.unimi.dsi.fastutil.longs.Long2ReferenceMap<?>)readField(manager,"sectionByPosition");
        var section=sections.get(SectionPos.asLong(pos));if(section==null)throw new AssertionError("Missing Sodium render section: "+pos);
        var region=section.getClass().getMethod("getRegion").invoke(section);int index=(int)section.getClass().getMethod("getSectionIndex").invoke(section);
        var storage=(Map<?,?>)readField(region,"sectionRenderData");var passes=Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses");
        var layer=net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(expected.defaultBlockState());
        var target=expected==Blocks.AIR?null:passes.getField(layer==net.minecraft.client.renderer.RenderType.solid()?"SOLID":layer==net.minecraft.client.renderer.RenderType.translucent()?"TRANSLUCENT":"CUTOUT").get(null);
        boolean found=false;for(var entry:storage.entrySet()){var allocations=(Object[])readField(entry.getValue(),"vertexAllocations");if(allocations[index]!=null){if(entry.getKey()!=target)throw new AssertionError("Sodium retained stale render layer for "+expected);found=true;}}
        if(target!=null&&!found)throw new AssertionError("Sodium has no uploaded geometry for "+expected);
        sodiumMeshChecks++;
    }
    private static Object cacheField(String name)throws Exception{var field=ClientBuildingCache.class.getDeclaredField(name);field.setAccessible(true);return field.get(null);}
    /** Simulate a request rejected by admission, then exercise the real retry/ACK network path. */
    @SuppressWarnings("unchecked") private static void dropReadyForRetry()throws Exception{
        var request=new com.reality.neoforge.network.creator.BuildingCacheRequest(com.reality.neoforge.network.creator.BuildingCacheRequest.READY,(UUID)cacheField("session"),0,"","");
        var queue=ClientBuildingCache.class.getDeclaredMethod("queue",int.class,long.class,String.class,String.class);queue.setAccessible(true);queue.invoke(null,request.action(),0L,"","");
        ((Deque<?>)cacheField("requests")).remove(request);var retries=(Map<Object,Object>)cacheField("reliable");var constructor=retries.get(request).getClass().getDeclaredConstructor(long.class,int.class);constructor.setAccessible(true);retries.put(request,constructor.newInstance(0L,1));
    }
    private static ServerPlayer actor(Minecraft mc){return mc.getSingleplayerServer().getPlayerList().getPlayerByName("BuildingQA");}
    private static BuildingSceneStore store()throws Exception{var f=BuildingSceneService.class.getDeclaredField("store");f.setAccessible(true);return (BuildingSceneStore)f.get(null);}
    private static void set(ServerPlayer p,int value){RealityMod.getInstance().getHolderBridge().ofLevel(p.level()).set(VALUE,value);BuildingSceneService.refresh(p);}
    private static void setup(ServerPlayer p)throws Exception{
        var server=p.getServer();server.getPlayerList().op(p.getGameProfile());p.setGameMode(GameType.CREATIVE);
        p.getAbilities().flying=true;p.onUpdateAbilities();
        var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();BuildingSceneService.start(server,root.resolve("cache-native-"+UUID.randomUUID()));
        var source=p.createCommandSourceStack().withPermission(4).withSuppressedOutput();for(var command:List.of("fill 704 64 704 719 79 719 air","fill 694 63 694 721 63 721 stone","time set noon","weather clear","gamerule doMobSpawning false"))server.getCommands().performPrefixedCommand(source,command);
        p.teleportTo(p.serverLevel(),698.5,68,698.5,Set.of(),-45,10);
        doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[{\"id\":\"buildingcache:phase\",\"domain\":\"world\",\"name\":\"缓存测试\",\"initial\":0}]}}}").getAsJsonObject();
        ExternalVariableService.execute(p,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());
        String glass=UUID.randomUUID().toString();var phase=new BuildingScene.Phase(glass,"玻璃",1,"all",List.of(new BuildingScene.Condition("world",VALUE.toString(),"==",1)));
        String glow=UUID.randomUUID().toString();var luminous=new BuildingScene.Phase(glow,"发光",2,"all",List.of(new BuildingScene.Condition("world",VALUE.toString(),"==",2)));
        var box=new BuildingScene.Box(new BuildingScene.Pos(704,64,704),new BuildingScene.Pos(PAIRED_SECTIONS?735:719,79,719));var cfg=new BuildingScene.Config(ID,"缓存实端测试",p.level().dimension().location().toString(),box,0,List.of(phase,luminous));
        BuildingScene.Flow flow=null;if(MANIFEST){String a=UUID.randomUUID().toString(),b=UUID.randomUUID().toString();flow=new BuildingScene.Flow(List.of(new BuildingScene.Check(a,"玻璃",1,"all",phase.conditions()),new BuildingScene.Check(b,"发光",2,"all",luminous.conditions())),List.of(new BuildingScene.Link(UUID.randomUUID().toString(),"root",a),new BuildingScene.Link(UUID.randomUUID().toString(),a,glass),new BuildingScene.Link(UUID.randomUUID().toString(),"root",b),new BuildingScene.Link(UUID.randomUUID().toString(),b,glow)));cfg=new BuildingScene.Config(ID,"高层半切片",p.level().dimension().location().toString(),new BuildingScene.Box(box.min(),new BuildingScene.Pos(711,79,719)),1,List.of(phase,luminous),flow,false);}
        var original=new HashMap<String,BuildingScene.Cell>();var stone=new HashMap<String,BuildingScene.Cell>();var changed=new HashMap<String,BuildingScene.Cell>();
        for(int x=704;x<(PAIRED_SECTIONS?736:720);x++)for(int y=64;y<80;y++)for(int z=704;z<720;z++){var pos=new BlockPos(x,y,z);String key=new BuildingScene.Pos(x,y,z).key();original.put(key,new BuildingScene.Cell("minecraft:air"));stone.put(key,new BuildingScene.Cell("minecraft:stone"));changed.put(key,new BuildingScene.Cell("minecraft:glass"));}
        var glowing=new HashMap<String,BuildingScene.Cell>();original.keySet().forEach(key->glowing.put(key,new BuildingScene.Cell("minecraft:glowstone")));
        if(MANIFEST){var lower=new BuildingScene.Config(LOWER_ID,"低层完整切片",p.level().dimension().location().toString(),box,0,List.of(phase,luminous),flow,false);var data=BuildingScene.Recording.empty(lower).capture("base",original,stone).markInitialized("base").capture(glass,original,changed).markInitialized(glass).capture(glow,original,glowing).markInitialized(glow);store().record(data,0);store().publish(LOWER_ID,1);}
        if(MANIFEST)for(var map:List.of(original,stone,changed,glowing))map.keySet().removeIf(key->BuildingScene.Pos.parse(key).x()>=712);
        // A completely uniform upper layer can legitimately hit the full blob downloaded for
        // the adjacent section, bypassing composition. Make the actual two-layer result unique
        // while retaining the original solid/translucent/air mesh and light assertions.
        if(MANIFEST){
            String hole=new BuildingScene.Pos(MANIFEST_HOLE.getX(),MANIFEST_HOLE.getY(),MANIFEST_HOLE.getZ()).key();
            for(var map:List.of(stone,changed,glowing))map.put(hole,new BuildingScene.Cell("minecraft:air"));
        }
        var data=BuildingScene.Recording.empty(cfg).capture("base",original,stone).markInitialized("base").capture(glass,original,changed).markInitialized(glass).capture(glow,original,glowing).markInitialized(glow);store().record(data,0);store().publish(ID,1);set(p,0);
        // Force a real network chunk send; do not inject the desired state directly into the client.
        var chunk=p.serverLevel().getChunk(44,44);p.connection.send(new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(chunk,p.serverLevel().getLightEngine(),null,null));
        var f=BuildingSceneService.class.getDeclaredField("watching");f.setAccessible(true);@SuppressWarnings("unchecked") var watched=(Map<UUID,Set<Long>>)f.get(null);watched.computeIfAbsent(p.getUUID(),k->new HashSet<>()).add(ChunkPos.asLong(44,44));BuildingSceneService.cacheReady(p);
        if(PAIRED_SECTIONS){
            var extra=p.serverLevel().getChunk(45,44);p.connection.send(new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(extra,p.serverLevel().getLightEngine(),null,null));
            watched.get(p.getUUID()).add(ChunkPos.asLong(45,44));BuildingSceneService.cacheReady(p);
        }
    }
}
