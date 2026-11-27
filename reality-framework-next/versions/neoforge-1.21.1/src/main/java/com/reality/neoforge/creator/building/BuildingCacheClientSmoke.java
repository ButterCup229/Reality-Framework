package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.creator.render.RenderPressureTelemetry;
import com.reality.neoforge.creator.variables.ExternalVariableService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.BuildingCacheRequest;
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
import net.neoforged.neoforge.client.event.RenderFrameEvent;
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
    private static final int HORIZONTAL_SECTIONS=Math.max(1,Math.min(8,Integer.getInteger("reality.cacheSmokeHorizontalSections",PAIRED_SECTIONS?2:1)));
    private static final int END_X=704+16*HORIZONTAL_SECTIONS-1;
    private static final int VERTICAL_SECTIONS=Math.max(1,Math.min(16,Integer.getInteger("reality.cacheSmokeVerticalSections",1)));
    private static final boolean COMPARE_SECTIONS=Boolean.getBoolean("reality.cacheSmokeCompareSections");
    private static final boolean LARGE_COMPARISON=COMPARE_SECTIONS&&HORIZONTAL_SECTIONS*VERTICAL_SECTIONS>2;
    private static final boolean WHOLE_VIEW=Boolean.getBoolean("reality.cacheSmokeWholeView");
    private static boolean wholeViewReady,screenshotPending;
    private static int wholeViewSections;
    private static long wholeViewProbeNanos,wholeViewProbeCalls,wholeViewProbeMaxNanos;
    private static final int TOP_Y=64+VERTICAL_SECTIONS*16-1;
    private static boolean opened,starting,finished;private static volatile boolean ready;private static volatile Throwable failed;
    private static int reentryMeshWaitTicks;
    private static int baselineWaitTicks;
    private static int largeWarmupTicks;
    private static int ticks;private static long downloaded,hits,beforeRepeat,beforeRepeatDirty;private static JsonObject doc;
    private static java.util.concurrent.CompletableFuture<Void> samplerReload;
    private static long samplerTablesBeforeReload;
    private static int sodiumMeshChecks;
    private static boolean scheduleSelected;
    private static Runnable restoreSchedule=()->{};
    private static int buildingOrderChecks;
    private static boolean fixtureScheduleReset;
    private static ClientBuildingCache.ApplyDiagnostics previousApply;
    private static ClientBuildingCache.ApplyDiagnostics warmAirStart;
    private static long warmAirReceivedBytes;
    private static long entityRepairSectionCount;
    private static final int[] COMPARISON_LIMITS=COMPARE_SECTIONS?new int[]{16,16,16,16}:new int[]{16,32,32,16};
    private static boolean comparisonStarted,comparisonFinished;
    private static boolean comparisonResetRequested;
    private static int comparisonIndex,comparisonWait;
    private static net.neoforged.neoforge.common.ModConfigSpec.IntValue comparisonSections;
    private static int originalSectionLimit;
    private static net.neoforged.neoforge.common.ModConfigSpec.BooleanValue comparisonSectionMode;
    private static boolean originalSectionMode;
    private static long comparisonLastFrame;
    private static SwitchTrial comparisonTrial;
    private static final class SwitchTrial {
        final int index;
        final int sectionsPerTick;
        final long start=System.nanoTime();
        final ClientBuildingCache.ApplyDiagnostics before=ClientBuildingCache.applyDiagnostics();
        final long beforeCpu=structureCpuNanos();
        final long beforeDownload=ClientBuildingCache.diagnostics().receivedBytes();
        final long beforeSections=ClientBuildingCache.sectionApplyDiagnostics().sections();
        ClientBuildingCache.ApplyDiagnostics previous=before;
        long lastFrame=comparisonLastFrame,frameNanos,maxFrameNanos,frames,slowFrames,peakChanged;
        long dataNanos,renderNanos;
        long presentedNanos;
        double peakApplyMillis;
        int elapsedTicks,dataTicks,stableTicks;
        SwitchTrial(int index,int sectionsPerTick){this.index=index;this.sectionsPerTick=sectionsPerTick;}
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("reality.buildingCacheSmoke")||finished)return;var mc=Minecraft.getInstance();
        try{
            if(!mc.gameDirectory.toPath().toRealPath().getFileName().toString().equals("run-building-scene-smoke"))throw new AssertionError("Unsafe cache smoke directory");
            selectDiagnosticSchedule();
            mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(Math.max(5,HORIZONTAL_SECTIONS/2+3));mc.options.framerateLimit().set(60);
            if(WHOLE_VIEW){mc.options.renderDistance().set(12);mc.options.fov().set(100);mc.options.hideGui=true;}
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
            if(!ready)return;
            // setup restarts the server service after login; repeat negotiation for
            // this isolated fixture instead of relying on a mailbox cleared by setup.
            if(!fixtureScheduleReset){fixtureScheduleReset=true;com.reality.neoforge.client.refresh.ClientBuildingSchedule.clear();}
            if(comparisonStarted&&!comparisonFinished){runComparison(mc);return;}
            if(LARGE_COMPARISON){
                runLargeComparison(mc);
                return;
            }
            int stage=ticks/140,step=ticks++%140;mc.setScreen(null);
            recordApplicationTick(stage,step);
            if(stage>=8){
                if(buildingOrderChecks!=4)throw new AssertionError("Not all building orders reached the real server/client: "+buildingOrderChecks);
                if(!ClientLightEngineSmoke.verify(mc))return;
                var lightBatch=com.reality.neoforge.client.render.block.BuildingLightBatch.diagnostics();
                if(BuildingTransferTuning.clientContinuation()&&ClientBuildingCache.continuationPasses()==0)throw new AssertionError("Frame continuation was not exercised");
                if(com.reality.neoforge.client.render.block.ClientLightScheduler.enabled()){
                    var work=com.reality.neoforge.client.render.block.ClientLightScheduler.diagnostics();
                    if(work.slices()==0||work.yielded()==0)throw new AssertionError("Native light slicing was not exercised: "+work);
                    RealityMod.LOGGER.info("BUILDING_LIGHT_SLICING_PASS {}",work);
                }else if(lightBatch.deferredRenderCalls()==0||lightBatch.propagatedRenderCalls()==0)throw new AssertionError("Light batching was not exercised: "+lightBatch);
                RealityMod.LOGGER.info("BUILDING_LIGHT_BATCH_PASS {}",lightBatch);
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
                    verifyRenderMetrics();
                }
                if(com.reality.neoforge.client.refresh.SamplerLocationDiagnostics.VERIFY){
                    var counts=com.reality.neoforge.client.refresh.SamplerLocationDiagnostics.counts();
                    if(samplerReload==null||!samplerReload.isDone()||samplerReload.isCompletedExceptionally()
                            ||counts.tables()<=samplerTablesBeforeReload||counts.verified()==0)
                        throw new AssertionError("Sampler reuse/reload was not exercised: "+counts);
                    RealityMod.LOGGER.info("SHADER_SAMPLER_VERIFY_PASS {}",counts);
                }
                com.reality.neoforge.client.buildingcache.ClientSectionLightInputsSmoke.verify(mc.level,mc.player.blockPosition());
                var staged=com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().applicationDiagnostics();
                if(com.reality.neoforge.client.refresh.ClientRenderConfig.applyWaitTicks()>0&&staged.released()==0)
                    throw new AssertionError("Section application staging was not exercised: "+staged);
                finished=true;restoreSchedule.run();RealityMod.LOGGER.info("BUILDING_CACHE_CLIENT_PASS manifest={} pairedSections={} progressive refresh, background download, hot hash switch, disk reread without body transfer, rapid supersession, chunk reentry, glow-to-stone lighting, real mesh layers/air, server-approved cleanup; {} staging={}",MANIFEST,PAIRED_SECTIONS,ClientBuildingCache.diagnostics(),staged);mc.stop();return;}
            if(step==0){
                if(stage<4)setBuildingOrder(BuildingUpdateOrder.values()[stage]);
                if(stage==2){downloaded=ClientBuildingCache.diagnostics().receivedBytes();hits=ClientBuildingCache.diagnostics().hits();var hot=ClientBuildingCache.class.getDeclaredField("hot");hot.setAccessible(true);((Map<?,?>)hot.get(null)).clear();var memory=ClientBuildingCache.class.getDeclaredField("retained");memory.setAccessible(true);memory.setLong(null,0);}
                mc.getSingleplayerServer().execute(()->{try{var p=actor(mc);if(stage==1||stage==3)set(p,1);if(stage==2||stage==6)set(p,0);if(stage==5)set(p,2);if(stage==4)p.teleportTo(p.serverLevel(),3000.5,70,3000.5,Set.of(),0,0);if(stage==7){for(String id:MANIFEST?List.of(ID,LOWER_ID):List.of(ID)){var store=store();var body=new JsonObject();body.addProperty("operation","delete");body.addProperty("sceneId",id);body.addProperty("expectedRevision",store.get(id).revision());body.addProperty("all",true);BuildingSceneService.executeAsync(p,body,null).whenComplete((r,e)->{if(e!=null)failed=e;});}}}catch(Throwable e){failed=e;}});
            }
            int rapidStart=1;
            if(stage<4&&step==110)verifyBuildingOrder(mc,BuildingUpdateOrder.values()[stage]);
            if(stage==3&&(step==rapidStart||step==rapidStart+1)){final int phase=step==rapidStart?0:1;mc.getSingleplayerServer().execute(()->set(actor(mc),phase));}
            if(stage==0&&step==40)dropReadyForRetry();
            if(stage==0&&step==20)mc.getSingleplayerServer().execute(()->BuildingSceneService.cacheReady(actor(mc)));
            if(stage==4&&step==40)mc.getSingleplayerServer().execute(()->positionViewer(actor(mc)));
            if(stage==2&&step==60)mc.getSingleplayerServer().execute(()->BuildingSceneService.cacheReady(actor(mc)));
            if(stage==2&&step==80){
                int expected=HORIZONTAL_SECTIONS*VERTICAL_SECTIONS;
                if(((Map<?,?>)cacheField("appliedHashes")).size()<expected||ClientBuildingCache.diagnostics().pendingUses()!=0){
                    if(++baselineWaitTicks>200)throw new AssertionError("Cache baseline did not settle before repeated-hash verification: hashes="+cacheField("appliedHashes")+" cache="+ClientBuildingCache.diagnostics());
                    if(baselineWaitTicks%40==0)mc.getSingleplayerServer().execute(()->BuildingSceneService.cacheReady(actor(mc)));
                    ticks--;return;
                }
                verifyCompleteStoneTarget(mc);
                beforeRepeat=ClientBuildingCache.applyDiagnostics().cells();beforeRepeatDirty=ClientBuildingCache.applyDiagnostics().renderNotifications();
                mc.getSingleplayerServer().execute(()->BuildingSceneService.cacheReady(actor(mc)));
            }
            if(stage==6&&step==80){
                entityRepairSectionCount=ClientBuildingCache.sectionApplyDiagnostics().sections();
                mc.level.setBlock(POS,Blocks.CHEST.defaultBlockState(),19);
                if(mc.level.getBlockEntity(POS)==null)throw new AssertionError("Client block entity fixture was not created");
                mc.getSingleplayerServer().execute(()->BuildingSceneService.cacheReady(actor(mc)));
            }
            if(stage==6&&step==100){
                if(mc.level.getBlockState(POS).getBlock()!=Blocks.STONE)
                    throw new AssertionError("Single-cell native invalidation was not repaired before the air restore probe");
                if(mc.level.getBlockEntity(POS)!=null||ClientBuildingCache.sectionApplyDiagnostics().sections()!=entityRepairSectionCount)
                    throw new AssertionError("Existing block entity bypassed the cell application path");
                warmAirReceivedBytes=ClientBuildingCache.diagnostics().receivedBytes();
                warmAirStart=ClientBuildingCache.applyDiagnostics();
                RealityMod.LOGGER.info("BUILDING_CACHE_WARM_AIR_BEGIN sections={} state={}",PAIRED_SECTIONS?2:1,ClientBuildingCache.diagnostics());
                mc.getSingleplayerServer().execute(()->{
                    try{restoreNativeAir(actor(mc));}catch(Throwable error){failed=error;}
                });
            }
            if(stage==7&&step==60)ClientBuildingCache.clean();
            if(stage==3&&step==125&&com.reality.neoforge.client.refresh.SamplerLocationDiagnostics.VERIFY){
                samplerTablesBeforeReload=com.reality.neoforge.client.refresh.SamplerLocationDiagnostics.counts().tables();
                samplerReload=mc.reloadResourcePacks();
            }
            if(step==120){
                var cacheContents=new LinkedHashMap<String,String>();
                for(var entry:((Map<?,?>)cacheField("hot")).entrySet()){
                    var blob=(com.reality.common.creator.building.cache.BuildingCacheBlob)readField(entry.getValue(),"blob");
                    cacheContents.put(entry.getKey().toString(),blob.cellCount()+":"+blob.palette());
                }
                RealityMod.LOGGER.info("BUILDING_CACHE_CONTENTS stage={} entries={} lightBatch={}",stage,cacheContents,
                        com.reality.neoforge.client.render.block.BuildingLightBatch.diagnostics());
                var expected=stage==0||stage==2||stage==6?Blocks.STONE:stage==7?Blocks.AIR:stage==5?Blocks.GLOWSTONE:Blocks.GLASS;
                if(mc.level.getBlockState(POS).getBlock()!=expected)throw new AssertionError("Cache stage "+stage+" saw "+mc.level.getBlockState(POS)+", expected "+expected+" player="+mc.player.position()+" cache="+ClientBuildingCache.diagnostics()+" apply="+ClientBuildingCache.applyDiagnostics());
                if(MANIFEST&&!mc.level.getBlockState(MANIFEST_HOLE).isAir())throw new AssertionError("Upper layer explicit air did not override the lower layer");
                var state=ClientBuildingCache.diagnostics();if(stage==1&&state.receivedBytes()==0)throw new AssertionError("No actual cache body downloaded");
                if(stage==0&&!((Map<?,?>)cacheField("reliable")).isEmpty())throw new AssertionError("Dropped handshake was not retried and acknowledged");
                if(stage==2&&(state.receivedBytes()!=downloaded||state.hits()<=hits))throw new AssertionError("Disk reuse failed: "+state);
                if(stage==2&&ClientBuildingCache.applyDiagnostics().skipped()<4096)throw new AssertionError("Repeated unchanged section was not skipped");
                if(stage==2&&(ClientBuildingCache.applyDiagnostics().cells()!=beforeRepeat||ClientBuildingCache.applyDiagnostics().renderNotifications()!=beforeRepeatDirty))throw new AssertionError("Same-hash repeat still reads world cells or dirties meshes");
                if(stage==7&&state.deleted()==0)throw new AssertionError("Approved obsolete cache not removed: "+state);
                if(stage==6&&state.receivedBytes()!=warmAirReceivedBytes)
                    throw new AssertionError("Warm air restore unexpectedly downloaded another cache body");
                if(stage==6){
                    var apply=ClientBuildingCache.applyDiagnostics();
                    long expectedWrites=4096L*HORIZONTAL_SECTIONS*VERTICAL_SECTIONS-(MANIFEST?1:0);
                    if(apply.changed()-warmAirStart.changed()<expectedWrites)
                        throw new AssertionError("Warm air restore did not reapply the complete solid target");
                    RealityMod.LOGGER.info("BUILDING_CACHE_WARM_AIR_END cells={} changed={} skipped={} applicationTicks={} millis={} downloadedBytes={}",
                            apply.cells()-warmAirStart.cells(),apply.changed()-warmAirStart.changed(),
                            apply.skipped()-warmAirStart.skipped(),apply.ticks()-warmAirStart.ticks(),
                            apply.totalMillis()-warmAirStart.totalMillis(),state.receivedBytes()-warmAirReceivedBytes);
                }
                int light=mc.level.getBrightness(LightLayer.BLOCK,POS);
                if(stage==5&&light!=15||stage==6&&light!=0)throw new AssertionError("Stale block light after switch: stage="+stage+" light="+light);
                if(stage==4&&!reentryMeshesReady(mc)){ticks--;return;}
                verifyMesh(mc,expected,POS);
                if(PAIRED_SECTIONS)verifyMesh(mc,expected,POS.offset(16,0,0));
                if(stage==3&&ClientBuildingCache.applyDiagnostics().renderNotifications()==0)throw new AssertionError("Cache render batching not exercised");
                if(stage==3&&MANIFEST){var recipe=(Map<?,?>)cacheField("hot");boolean composed=false;for(Object value:recipe.values()){var blob=value.getClass().getDeclaredMethod("blob");blob.setAccessible(true);if(((com.reality.common.creator.building.cache.BuildingCacheBlob)blob.invoke(value)).cellCount()==4096)composed=true;}if(!composed)throw new AssertionError("Two half-section layers were never composed into a complete cached result");}
                if(stage==3&&MANIFEST)mc.getSingleplayerServer().execute(()->{try{var field=BuildingCacheServer.class.getDeclaredField("manifestUses");field.setAccessible(true);long used=field.getLong(null);if(used==0)throw new AssertionError("Manifest path was not exercised");RealityMod.LOGGER.info("BUILDING_MANIFEST_NATIVE_USES {}",used);}catch(Throwable error){failed=error;}});
                RealityMod.LOGGER.info("BUILDING_CACHE_CLIENT_STAGE stage={} state={} apply={} refreshDispatch={}",stage,state,ClientBuildingCache.applyDiagnostics(),
                        com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().dispatchDiagnostics());
                RealityMod.LOGGER.info("BUILDING_CACHE_APPLICATION_STAGE stage={} {}",stage,
                        com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().applicationDiagnostics());
                RealityMod.LOGGER.info("BUILDING_CACHE_SECTION_STAGE stage={} {}",stage,ClientBuildingCache.sectionApplyDiagnostics());
                if(stage==3)Screenshot.grab(mc.gameDirectory,"building-cache-warm-glass.png",mc.getMainRenderTarget(),m->{});
                if(stage==6)startComparison();
            }
        }catch(Throwable e){finished=true;restoreComparisonBudget();restoreSchedule.run();RealityMod.LOGGER.error("BUILDING_CACHE_CLIENT_FAIL",e);mc.stop();}
    }
    /** Chunk loading and first mesh completion are asynchronous. Preserve the
     * actual mesh assertions, with a bounded readiness wait after re-entry. */
    private static boolean reentryMeshesReady(Minecraft mc){
        boolean compiled=true;
        for(int offset=0;offset<(PAIRED_SECTIONS?32:16);offset+=16){
            var pos=POS.offset(offset,0,0);
            if(mc.level.getBlockState(pos).getBlock()!=Blocks.GLASS)return true;
            compiled&=mc.levelRenderer.isSectionCompiled(pos);
        }
        if(compiled){
            if(reentryMeshWaitTicks>0)RealityMod.LOGGER.info("BUILDING_CACHE_REENTRY_READY extraTicks={}",reentryMeshWaitTicks);
            return true;
        }
        if(++reentryMeshWaitTicks>200){
            throw new AssertionError("Reentry meshes did not finish: first="
                    +com.reality.neoforge.compat.sodium.SodiumMainWorld.section(SectionPos.of(POS))
                    +" second="+com.reality.neoforge.compat.sodium.SodiumMainWorld.section(SectionPos.of(POS.offset(16,0,0)))
                    +" refresh="+com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().dispatchDiagnostics());
        }
        return false;
    }

    private static void startComparison()throws Exception{
        var field=com.reality.neoforge.client.refresh.ClientRenderConfig.class.getDeclaredField("SECTIONS");
        field.setAccessible(true);
        comparisonSections=(net.neoforged.neoforge.common.ModConfigSpec.IntValue)field.get(null);
        originalSectionLimit=comparisonSections.get();
        var sectionField=com.reality.neoforge.client.refresh.ClientRenderConfig.class.getDeclaredField("SECTION_REPLACEMENT");
        sectionField.setAccessible(true);
        comparisonSectionMode=(net.neoforged.neoforge.common.ModConfigSpec.BooleanValue)sectionField.get(null);
        originalSectionMode=comparisonSectionMode.get();
        comparisonStarted=true;
    }
    /** Large timing fixtures warm every section before replay. The separate two-section
     * smoke retains disk-reuse, supersession, re-entry and all eight mesh assertions. */
    private static void runLargeComparison(Minecraft mc)throws Exception{
        if(comparisonFinished){
            verifyCompleteStoneTarget(mc);
            finished=true;restoreSchedule.run();
            RealityMod.LOGGER.info("BUILDING_CACHE_LARGE_COMPARE_PASS sections={} cells={} {}",
                    HORIZONTAL_SECTIONS*VERTICAL_SECTIONS,4096L*HORIZONTAL_SECTIONS*VERTICAL_SECTIONS-1,
                    ClientBuildingCache.sectionApplyDiagnostics());
            if(WHOLE_VIEW)RealityMod.LOGGER.info("BUILDING_CACHE_WHOLE_VIEW_PASS sections={} probeCalls={} probeMillis={} maxProbeMillis={}",
                    wholeViewSections,wholeViewProbeCalls,wholeViewProbeNanos/1e6,wholeViewProbeMaxNanos/1e6);
            mc.stop();return;
        }
        int elapsed=++largeWarmupTicks;
        if(elapsed==60||elapsed==180||elapsed==300)
            mc.getSingleplayerServer().execute(()->BuildingSceneService.cacheReady(actor(mc)));
        if(elapsed>420)throw new AssertionError("Large comparison warmup failed: hashes="+cacheField("appliedHashes")+" cache="+ClientBuildingCache.diagnostics());
        if(elapsed<80||((Map<?,?>)cacheField("appliedHashes")).size()<HORIZONTAL_SECTIONS*VERTICAL_SECTIONS
                ||!comparisonRenderReady(mc))return;
        verifyCompleteStoneTarget(mc);
        RealityMod.LOGGER.info("BUILDING_CACHE_LARGE_WARM_READY ticks={} {}",elapsed,ClientBuildingCache.diagnostics());
        startComparison();
    }
    private static void restoreComparisonBudget(){
        if(comparisonSections!=null)comparisonSections.set(originalSectionLimit);
        if(comparisonSectionMode!=null)comparisonSectionMode.set(originalSectionMode);
    }
    /** Four bounded warm replays share one loaded world, camera, cache and frame limiter. */
    private static void runComparison(Minecraft mc)throws Exception{
        if(comparisonTrial==null){
            if(++comparisonWait>200)throw new AssertionError("Comparison did not settle before the next replay");
            if(LARGE_COMPARISON&&comparisonIndex<COMPARISON_LIMITS.length){
                if(!comparisonResetRequested){
                    comparisonResetRequested=true;
                    wholeViewReady=false;
                    mc.getSingleplayerServer().execute(()->set(actor(mc),2));
                    return;
                }
                if(comparisonWait%2!=0||!completeTargetMatches(mc,Blocks.AIR))return;
            }
            if(!comparisonRenderReady(mc))return;
            if(comparisonWait<4)return;
            if(comparisonIndex==COMPARISON_LIMITS.length){
                restoreComparisonBudget();comparisonFinished=true;
                previousApply=ClientBuildingCache.applyDiagnostics();
                RealityMod.LOGGER.info("BUILDING_CACHE_BUDGET_COMPARE_PASS trials={} restoredSectionsPerTick={}",
                        comparisonIndex,ClientBuildingCache.applySectionsPerTick());
                return;
            }
            comparisonSections.set(COMPARISON_LIMITS[comparisonIndex]);
            if(COMPARE_SECTIONS)comparisonSectionMode.set(comparisonIndex==1||comparisonIndex==2);
            comparisonTrial=new SwitchTrial(comparisonIndex,COMPARISON_LIMITS[comparisonIndex]);
            wholeViewReady=false;
            RealityMod.LOGGER.info("BUILDING_CACHE_BUDGET_TRIAL_BEGIN trial={} sectionsPerTick={} effectiveSectionsPerTick={}",
                    comparisonIndex,comparisonTrial.sectionsPerTick,ClientBuildingCache.applySectionsPerTick());
            RealityMod.LOGGER.info("BUILDING_CACHE_SECTION_MODE trial={} enabled={} verticalSections={} counters={}",comparisonIndex,
                    com.reality.neoforge.client.refresh.ClientRenderConfig.sectionReplacement(),VERTICAL_SECTIONS,ClientBuildingCache.sectionApplyDiagnostics());
            mc.getSingleplayerServer().execute(()->{
                try{
                    if(LARGE_COMPARISON)set(actor(mc),0);
                    else restoreNativeAir(actor(mc));
                }catch(Throwable error){failed=error;}
            });
            return;
        }
        var trial=comparisonTrial;
        if(++trial.elapsedTicks>200)throw new AssertionError("Comparison replay did not complete: trial="+trial.index
                +" dataNanos="+trial.dataNanos+" changed="+(ClientBuildingCache.applyDiagnostics().changed()-trial.before.changed())
                +" cache="+ClientBuildingCache.diagnostics()+" sections="+ClientBuildingCache.sectionApplyDiagnostics()
                +" first="+com.reality.neoforge.compat.sodium.SodiumMainWorld.section(SectionPos.of(POS))
                +" second="+com.reality.neoforge.compat.sodium.SodiumMainWorld.section(SectionPos.of(POS.offset(16,0,0)))
                +" refresh="+com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().dispatchDiagnostics());
        var current=ClientBuildingCache.applyDiagnostics();
        trial.peakChanged=Math.max(trial.peakChanged,current.changed()-trial.previous.changed());
        trial.peakApplyMillis=Math.max(trial.peakApplyMillis,current.totalMillis()-trial.previous.totalMillis());
        trial.previous=current;
        long expectedWrites=4096L*HORIZONTAL_SECTIONS*VERTICAL_SECTIONS-(MANIFEST?1:0);
        boolean complete=trial.dataNanos==0&&ClientBuildingCache.diagnostics().pendingUses()==0
                &&(LARGE_COMPARISON?completeTargetMatches(mc,Blocks.STONE):current.changed()-trial.before.changed()>=expectedWrites);
        if(complete){
            verifyCompleteStoneTarget(mc);
            trial.dataNanos=System.nanoTime()-trial.start;trial.dataTicks=trial.elapsedTicks;
        }
        if(trial.dataNanos==0||!comparisonRenderReady(mc)){
            trial.stableTicks=0;trial.renderNanos=0;return;
        }
        if(WHOLE_VIEW&&trial.presentedNanos==0)return;
        if(trial.stableTicks++==0)trial.renderNanos=WHOLE_VIEW?trial.presentedNanos:System.nanoTime()-trial.start;
        if(trial.stableTicks<3)return;
        if(net.neoforged.fml.ModList.get().isLoaded("sodium")){
            for(var pos:measuredSections())verifySodiumMesh(Blocks.STONE,pos);
        }else{
            verifyMeshAt(mc,Blocks.STONE,POS);
            if(PAIRED_SECTIONS)verifyMeshAt(mc,Blocks.STONE,POS.offset(16,0,0));
        }
        long downloaded=ClientBuildingCache.diagnostics().receivedBytes()-trial.beforeDownload;
        if(!LARGE_COMPARISON&&downloaded!=0)throw new AssertionError("Warm comparison downloaded another cache body");
        if(!LARGE_COMPARISON&&current.changed()-trial.before.changed()!=expectedWrites)
            throw new AssertionError("Comparison did not perform exactly one complete target replacement");
        if(COMPARE_SECTIONS){
            long expectedSections=comparisonSectionMode.get()?HORIZONTAL_SECTIONS*VERTICAL_SECTIONS:0;
            long actualSections=ClientBuildingCache.sectionApplyDiagnostics().sections()-trial.beforeSections;
            long minimumSections=LARGE_COMPARISON&&comparisonSectionMode.get()?1:expectedSections;
            if(actualSections<minimumSections||actualSections>expectedSections)
                throw new AssertionError("Comparison used an unexpected number of native section replacements");
        }
        if(trial.frames==0)throw new AssertionError("Warm comparison did not observe a frame interval");
        RealityMod.LOGGER.info("BUILDING_CACHE_BUDGET_TRIAL_END trial={} sectionsPerTick={} dataTicks={} dataMillis={} renderMillis={} observedMillis={} cells={} changed={} skipped={} applicationTicks={} applyMillis={} applyCpuMillis={} peakChanged={} peakApplyMillis={} frames={} meanFrameMillis={} maxFrameMillis={} framesOver33Millis={} downloadedBytes={}",
                trial.index,trial.sectionsPerTick,trial.dataTicks,trial.dataNanos/1e6,trial.renderNanos/1e6,
                (System.nanoTime()-trial.start)/1e6,current.cells()-trial.before.cells(),current.changed()-trial.before.changed(),
                current.skipped()-trial.before.skipped(),current.ticks()-trial.before.ticks(),
                current.totalMillis()-trial.before.totalMillis(),(structureCpuNanos()-trial.beforeCpu)/1e6,
                trial.peakChanged,trial.peakApplyMillis,trial.frames,trial.frames==0?0:trial.frameNanos/1e6/trial.frames,
                trial.maxFrameNanos/1e6,trial.slowFrames,downloaded);
        if(WHOLE_VIEW&&trial.index==COMPARISON_LIMITS.length-1)screenshotPending=true;
        comparisonTrial=null;comparisonIndex++;comparisonWait=0;comparisonResetRequested=false;
    }
    private static boolean comparisonRenderReady(Minecraft mc)throws Exception{
        var refresh=com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance();
        if(ClientBuildingCache.diagnostics().pendingUses()!=0||ClientBuildingCache.diagnostics().pendingDownloads()!=0
                ||refresh.applicationDiagnostics().owners()!=0)return false;
        if(WHOLE_VIEW)return wholeViewReady;
        for(int offset=0;offset<(PAIRED_SECTIONS?32:16);offset+=16){
            var pos=POS.offset(offset,0,0);
            // Empty offscreen neighbors can remain unmeshed. Await the actual
            // measured sections, while preserving their pending-dispatch check.
            synchronized(refresh){
                if(((Set<?>)readField(refresh,"queuedPositions")).contains(SectionPos.of(pos)))return false;
            }
            if(!mc.levelRenderer.isSectionCompiled(pos))return false;
            if(net.neoforged.fml.ModList.get().isLoaded("sodium")){
                var state=com.reality.neoforge.compat.sodium.SodiumMainWorld.section(SectionPos.of(pos));
                if(!state.present()||!state.built()||state.busy()||state.uploaded()<state.submitted())return false;
            }
        }
        return true;
    }
    private static List<BlockPos> measuredSections(){
        var positions=new ArrayList<BlockPos>();
        int columns=WHOLE_VIEW?HORIZONTAL_SECTIONS:PAIRED_SECTIONS?2:1;
        int rows=WHOLE_VIEW?VERTICAL_SECTIONS:1;
        for(int x=0;x<columns;x++)for(int y=0;y<rows;y++)positions.add(POS.offset(x*16,y*16,0));
        return positions;
    }

    /** Completion is sampled after actual world drawing, with the whole front wall
     * in view. Each air reset must also clear all old vertex allocations. */
    @SubscribeEvent public static void wholeViewFrame(net.neoforged.neoforge.client.event.RenderLevelStageEvent event){
        if(!WHOLE_VIEW||!Boolean.getBoolean("reality.buildingCacheSmoke")||!ready||finished
                ||event.getStage()!=net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_LEVEL)return;
        long probeStart=System.nanoTime();
        try{
            var mc=Minecraft.getInstance();
            if(event.getLevelRenderer()!=mc.levelRenderer||event.getCamera()!=mc.gameRenderer.getMainCamera())return;
            var expected=comparisonTrial==null&&comparisonResetRequested?Blocks.AIR:Blocks.STONE;
            var refresh=com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance();
            boolean complete=ClientBuildingCache.diagnostics().pendingUses()==0
                    &&refresh.applicationDiagnostics().owners()==0
                    &&!com.reality.neoforge.client.render.block.NativeVisualLighting.hasPending()
                    &&!mc.level.getLightEngine().hasLightWork();
            wholeViewSections=0;
            for(var pos:measuredSections()){
                // All four corners of each front face must fit, not merely intersect the frustum.
                for(int x:new int[]{0,16})for(int y:new int[]{0,16}){
                    double px=pos.getX()+x,py=pos.getY()+y,pz=pos.getZ();
                    if(!event.getFrustum().isVisible(new net.minecraft.world.phys.AABB(px-.01,py-.01,pz-.01,px+.01,py+.01,pz+.01)))complete=false;
                }
                var section=SectionPos.of(pos);
                var state=com.reality.neoforge.compat.sodium.SodiumMainWorld.section(section);
                boolean current=state.present()&&state.built()&&!state.busy()&&state.uploaded()>=state.submitted();
                synchronized(refresh){if(((Set<?>)readField(refresh,"queuedPositions")).contains(section))current=false;}
                if(current&&sodiumMeshMatches(expected,pos))wholeViewSections++;
                else complete=false;
            }
            wholeViewReady=complete;
            var trial=comparisonTrial;
            if(trial!=null){
                if(!complete)trial.presentedNanos=0;
                else if(trial.dataNanos>0&&trial.presentedNanos==0)trial.presentedNanos=System.nanoTime()-trial.start;
            }
            if(complete&&screenshotPending){
                screenshotPending=false;
                Screenshot.grab(java.nio.file.Path.of(System.getProperty("reality.pipelineMetricsDir")).toFile(),
                        "whole-view-final.png",mc.getMainRenderTarget(),message->{});
            }
        }catch(Throwable error){failed=error;}
        finally{
            long elapsed=System.nanoTime()-probeStart;wholeViewProbeNanos+=elapsed;wholeViewProbeCalls++;
            wholeViewProbeMaxNanos=Math.max(wholeViewProbeMaxNanos,elapsed);
        }
    }
    private static void verifyCompleteStoneTarget(Minecraft mc){
        for(var pos:BlockPos.betweenClosed(POS,POS.offset(END_X-POS.getX(),TOP_Y-POS.getY(),15))){
            var expected=MANIFEST&&pos.equals(MANIFEST_HOLE)?Blocks.AIR:Blocks.STONE;
            if(mc.level.getBlockState(pos).getBlock()!=expected)
                throw new AssertionError("Warm replay left a stale target at "+pos);
        }
    }
    private static boolean completeTargetMatches(Minecraft mc,net.minecraft.world.level.block.Block target){
        if(ClientBuildingCache.diagnostics().pendingUses()!=0)return false;
        for(var pos:BlockPos.betweenClosed(POS,POS.offset(END_X-POS.getX(),TOP_Y-POS.getY(),15))){
            var expected=MANIFEST&&pos.equals(MANIFEST_HOLE)?Blocks.AIR:target;
            if(mc.level.getBlockState(pos).getBlock()!=expected)return false;
        }
        return true;
    }
    private static long structureCpuNanos(){
        return com.reality.common.diagnostics.PipelineMetrics.snapshot().stream()
                .filter(row->row.stage()==com.reality.common.diagnostics.PipelineMetrics.Stage.STRUCTURE_APPLY)
                .mapToLong(com.reality.common.diagnostics.PipelineMetrics.Row::cpuNanos).sum();
    }
    @SubscribeEvent public static void comparisonFrame(RenderFrameEvent.Pre event){
        if(!Boolean.getBoolean("reality.buildingCacheSmoke"))return;
        long now=System.nanoTime();
        comparisonLastFrame=now;
        var trial=comparisonTrial;if(trial==null)return;
        if(trial.lastFrame!=0){
            long elapsed=now-trial.lastFrame;trial.frameNanos+=elapsed;trial.frames++;
            trial.maxFrameNanos=Math.max(trial.maxFrameNanos,elapsed);
            if(elapsed>33_000_000L)trial.slowFrames++;
        }
        trial.lastFrame=now;
    }
    /** Per-client-tick differences expose the actual work without a machine-specific speed assertion. */
    @SubscribeEvent public static void observedColumn(net.neoforged.neoforge.event.level.ChunkEvent.Load event){
        if(!Boolean.getBoolean("reality.buildingCacheSmoke")||!ready
                ||!(event.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel client))return;
        var chunk=event.getChunk().getPos();
        if(chunk.z!=44||chunk.x<44||chunk.x>45)return;
        RealityMod.LOGGER.info("BUILDING_CACHE_NATIVE_COLUMN x={} z={} tick={} state={} apply={}",
                chunk.x,chunk.z,ticks,client.getBlockState(new BlockPos(chunk.getMinBlockX(),64,chunk.getMinBlockZ())),ClientBuildingCache.applyDiagnostics());
    }

    private static void recordApplicationTick(int stage,int step){
        var current=ClientBuildingCache.applyDiagnostics();
        if(previousApply!=null){
            long applyTicks=current.ticks()-previousApply.ticks();
            if(applyTicks>0){
                RealityMod.LOGGER.info("BUILDING_CACHE_APPLY_TICK stage={} step={} warmAir={} applicationTicks={} cells={} changed={} skipped={} millis={} pending={}",
                        stage,step,stage==6&&step>100,applyTicks,
                        current.cells()-previousApply.cells(),current.changed()-previousApply.changed(),
                        current.skipped()-previousApply.skipped(),current.totalMillis()-previousApply.totalMillis(),
                        ClientBuildingCache.diagnostics().pendingUses());
            }
        }
        previousApply=current;
    }
    /** Real native chunk packets restore air, then the normal cache protocol reapplies the warm target. */
    private static void restoreNativeAir(ServerPlayer player){
        int endChunk=44+HORIZONTAL_SECTIONS-1;
        for(int x=44;x<=endChunk;x++){
            var chunk=player.serverLevel().getChunk(x,44);
            int sectionIndex=player.serverLevel().getSectionIndex(POS.getY());
            if(chunk.getSection(sectionIndex).getStates().maybeHas(state->!state.isAir()))
                throw new AssertionError("Warm air restore source contains a non-air block");
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(
                    chunk,player.serverLevel().getLightEngine(),null,null));
        }
        BuildingSceneService.cacheReady(player);
    }
    @SuppressWarnings("unchecked") private static void setBuildingOrder(BuildingUpdateOrder order)throws Exception{
        var field=com.reality.neoforge.client.refresh.ClientRenderConfig.class.getDeclaredField("BUILDING_ORDER");field.setAccessible(true);
        var value=(net.neoforged.neoforge.common.ModConfigSpec.EnumValue<BuildingUpdateOrder>)field.get(null);
        if(buildingOrderChecks==0){var old=value.get();var previous=restoreSchedule;restoreSchedule=()->{previous.run();value.set(old);};}
        value.set(order);
    }
    private static void verifyBuildingOrder(Minecraft mc,BuildingUpdateOrder expected)throws Exception{
        var schedule=com.reality.neoforge.client.refresh.ClientBuildingSchedule.class;
        var high=SectionPos.of(POS);var low=SectionPos.of(POS.offset(16,0,0));
        if(!com.reality.neoforge.client.refresh.ClientBuildingSchedule.active())throw new AssertionError("Missing real scheduling metadata");
        if(MANIFEST&&PAIRED_SECTIONS&&(com.reality.neoforge.client.refresh.ClientBuildingSchedule.rank(high)!=0
                ||com.reality.neoforge.client.refresh.ClientBuildingSchedule.rank(low)!=1))throw new AssertionError("Lost high/low scene rank: "+com.reality.neoforge.client.refresh.ClientBuildingSchedule.rank(high)+","+com.reality.neoforge.client.refresh.ClientBuildingSchedule.rank(low));
        // Reject stale generations and foreign dimensions without modifying the actual hints.
        var versionField=schedule.getDeclaredField("version");versionField.setAccessible(true);long version=versionField.getLong(null);
        var row=new com.reality.neoforge.network.creator.BuildingPriorityPayload.Entry(high.asLong(),63);
        int before=com.reality.neoforge.client.refresh.ClientBuildingSchedule.rank(high);
        if(version>1)com.reality.neoforge.client.refresh.ClientBuildingSchedule.receive(new com.reality.neoforge.network.creator.BuildingPriorityPayload(mc.level.dimension().location(),version-1,List.of(row)));
        com.reality.neoforge.client.refresh.ClientBuildingSchedule.receive(new com.reality.neoforge.network.creator.BuildingPriorityPayload(net.minecraft.resources.ResourceLocation.parse("reality:foreign_test"),version+1,List.of(row)));
        if(before!=com.reality.neoforge.client.refresh.ClientBuildingSchedule.rank(high))throw new AssertionError("Stale/foreign scheduling hint changed current view");
        mc.getSingleplayerServer().execute(()->{try{
            var field=BuildingSceneService.class.getDeclaredField("views");field.setAccessible(true);var view=((Map<?,?>)field.get(null)).get(actor(mc).getUUID());
            var order=view.getClass().getDeclaredField("order");order.setAccessible(true);
            if(order.get(view)!=expected)throw new AssertionError("Server preference not updated: "+order.get(view)+" expected "+expected);
            RealityMod.LOGGER.info("BUILDING_ORDER_NATIVE_PASS order={} highRank={} lowRank={} generation={}",expected,before,MANIFEST&&PAIRED_SECTIONS?1:-1,version);
        }catch(Throwable error){failed=error;}});
        buildingOrderChecks++;
    }
    @SuppressWarnings({"rawtypes","unchecked"}) private static void selectDiagnosticSchedule()throws Exception{
        if(scheduleSelected)return;scheduleSelected=true;
        if(Boolean.getBoolean("reality.cacheSmokeVisibleFirst")){
            var restores=new ArrayList<Runnable>();restoreSchedule=()->restores.forEach(Runnable::run);
            for(String name:List.of("ORDER","SECTIONS")){
                var field=com.reality.neoforge.client.refresh.ClientRenderConfig.class.getDeclaredField(name);field.setAccessible(true);
                var value=(net.neoforged.neoforge.common.ModConfigSpec.ConfigValue)field.get(null);Object old=value.get();
                restores.add(()->value.set(old));
                value.set(name.equals("ORDER")?com.reality.neoforge.client.refresh.ClientRenderConfig.RefreshOrder.VISIBLE_FIRST:16);
            }
        }
        RealityMod.LOGGER.info("BUILDING_CACHE_SMOKE_SCHEDULE order={} sections={} background={} verticalSections={} batch={}",
                com.reality.neoforge.client.refresh.ClientRenderConfig.order(),com.reality.neoforge.client.refresh.ClientRenderConfig.sections(),
                com.reality.neoforge.client.refresh.ClientRenderConfig.backgroundSections(),
                VERTICAL_SECTIONS,
                com.reality.neoforge.client.refresh.ClientRenderConfig.sectionReplacement());
    }
    private static void verifyMesh(Minecraft mc,net.minecraft.world.level.block.Block expected,BlockPos pos)throws Exception{
        if(mc.level.getBlockState(pos).getBlock()!=expected)throw new AssertionError("Unexpected state at "+pos);
        if(!mc.levelRenderer.isSectionCompiled(pos))throw new AssertionError("Visible section never compiled: "+pos);
        if(net.neoforged.fml.ModList.get().isLoaded("sodium")){verifySodiumMesh(expected,pos);sodiumMeshChecks++;return;}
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
        if(!sodiumMeshMatches(expected,pos))throw new AssertionError("Sodium mesh does not match "+expected+" at "+pos);
    }
    private static boolean sodiumMeshMatches(net.minecraft.world.level.block.Block expected,BlockPos pos)throws Exception{
        var renderer=Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer").getMethod("instance").invoke(null);
        var manager=readField(renderer,"renderSectionManager");var sections=(it.unimi.dsi.fastutil.longs.Long2ReferenceMap<?>)readField(manager,"sectionByPosition");
        var section=sections.get(SectionPos.asLong(pos));if(section==null)return false;
        var region=section.getClass().getMethod("getRegion").invoke(section);int index=(int)section.getClass().getMethod("getSectionIndex").invoke(section);
        var storage=(Map<?,?>)readField(region,"sectionRenderData");var passes=Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses");
        var layer=net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(expected.defaultBlockState());
        var target=expected==Blocks.AIR?null:passes.getField(layer==net.minecraft.client.renderer.RenderType.solid()?"SOLID":layer==net.minecraft.client.renderer.RenderType.translucent()?"TRANSLUCENT":"CUTOUT").get(null);
        boolean found=false;for(var entry:storage.entrySet()){var allocations=(Object[])readField(entry.getValue(),"vertexAllocations");if(allocations[index]!=null){if(entry.getKey()!=target)return false;found=true;}}
        return target==null||found;
    }
    private static Object cacheField(String name)throws Exception{var field=ClientBuildingCache.class.getDeclaredField(name);field.setAccessible(true);return field.get(null);}
    /** Simulate a request rejected by admission, then exercise the real retry/ACK network path. */
    @SuppressWarnings("unchecked") private static void dropReadyForRetry()throws Exception{
        var request=new com.reality.neoforge.network.creator.BuildingCacheRequest(com.reality.neoforge.network.creator.BuildingCacheRequest.READY,(UUID)cacheField("session"),0,"","");
        var queue=ClientBuildingCache.class.getDeclaredMethod("queue",int.class,long.class,String.class,String.class);queue.setAccessible(true);queue.invoke(null,request.action(),0L,"","");
        ((Deque<?>)cacheField("requests")).remove(request);var retries=(Map<Object,Object>)cacheField("reliable");var constructor=retries.get(request).getClass().getDeclaredConstructor(long.class,int.class);constructor.setAccessible(true);retries.put(request,constructor.newInstance(0L,1));
    }
    private static ServerPlayer actor(Minecraft mc){return mc.getSingleplayerServer().getPlayerList().getPlayerByName("BuildingQA");}
    private static void positionViewer(ServerPlayer player){
        if(WHOLE_VIEW)player.teleportTo(player.serverLevel(),704+HORIZONTAL_SECTIONS*8.0,64+VERTICAL_SECTIONS*8.0-1.62,560.5,Set.of(),0,0);
        else if(HORIZONTAL_SECTIONS<=2)player.teleportTo(player.serverLevel(),698.5,68,698.5,Set.of(),-45,10);
        // Keep both mesh assertions inside the camera frustum as the data fixture
        // grows sideways. Sodium legitimately defers offscreen mesh rebuilds.
        else player.teleportTo(player.serverLevel(),720.5,68,664.5,Set.of(),0,10);
    }
    private static BuildingSceneStore store()throws Exception{var f=BuildingSceneService.class.getDeclaredField("store");f.setAccessible(true);return (BuildingSceneStore)f.get(null);}
    private static void set(ServerPlayer p,int value){
        RealityMod.getInstance().getHolderBridge().ofLevel(p.level()).set(VALUE,value);BuildingSceneService.refresh(p);
    }
    private static void verifyRenderMetrics(){
        // RenderTuningMixinPlugin deliberately disables vanilla probes with Sodium.
        // Require its actual worker/upload hooks as well as the per-stage mesh checks.
        if(net.neoforged.fml.ModList.get().isLoaded("sodium")){
            var rows=com.reality.common.diagnostics.PipelineMetrics.snapshot();
            var compile=rows.stream().filter(r->r.stage()==com.reality.common.diagnostics.PipelineMetrics.Stage.MODEL_COMPILE&&r.calls()>0&&r.units()>0).toList();
            var uploads=rows.stream().filter(r->r.stage()==com.reality.common.diagnostics.PipelineMetrics.Stage.SODIUM_UPLOAD&&r.calls()>0&&r.units()>0&&r.bytes()>0).toList();
            if(compile.isEmpty()||uploads.isEmpty())throw new AssertionError("Sodium model/upload probes not exercised: "+rows);
            RealityMod.LOGGER.info("RENDER_BACKEND_METRICS_PASS backend=sodium compile={} uploads={}",compile,uploads);
        }else{
            var metrics=com.reality.neoforge.client.refresh.NativeRenderMetrics.TOTALS.snapshot();
            if(metrics.completed()==0||metrics.uploads()==0||metrics.bytes()==0||metrics.failed()!=0||metrics.failedUploads()!=0)
                throw new AssertionError("Native renderer probe not exercised or failed: "+metrics);
            RealityMod.LOGGER.info("NATIVE_RENDER_METRICS_PASS {}",metrics);
            RealityMod.LOGGER.info("RENDER_BACKEND_METRICS_PASS backend=vanilla {}",metrics);
        }
    }
    /** Select legacy capability on the NEW session created by setup, before publishing.
     * All later transfers still use the real cache/composition, disk and mesh paths.
     * A subsequent normal client READY must not renegotiate this established session. */
    private static void negotiateManifestFixture(ServerPlayer p)throws ReflectiveOperationException{
        var sessions=BuildingCacheServer.class.getDeclaredField("sessions");sessions.setAccessible(true);
        var session=((Map<?,?>)sessions.get(null)).get(p.getUUID());
        if(session==null)throw new AssertionError("Manifest fixture has no new cache session");
        var id=session.getClass().getDeclaredField("id");id.setAccessible(true);
        var request=new BuildingCacheRequest(BuildingCacheRequest.READY,(UUID)id.get(session),0,"","");
        var release=BuildingCacheServer.admit(p,request);
        if(release==null)throw new AssertionError("Manifest fixture READY was rejected");
        try{BuildingCacheServer.request(p,request);}finally{release.run();}
        var readyField=session.getClass().getDeclaredField("ready");readyField.setAccessible(true);
        var capability=session.getClass().getDeclaredField("bulkWindow");capability.setAccessible(true);
        if(!readyField.getBoolean(session)||capability.getBoolean(session))
            throw new AssertionError("Manifest fixture did not negotiate legacy capability");
        RealityMod.LOGGER.info("BUILDING_MANIFEST_LEGACY_READY session={}",id.get(session));
    }
    private static void setup(ServerPlayer p)throws Exception{
        var server=p.getServer();server.getPlayerList().op(p.getGameProfile());p.setGameMode(GameType.CREATIVE);
        if(WHOLE_VIEW)server.getPlayerList().setViewDistance(12);
        p.getAbilities().flying=true;p.onUpdateAbilities();
        var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();BuildingSceneService.start(server,root.resolve("cache-native-"+UUID.randomUUID()));
        if(MANIFEST)negotiateManifestFixture(p);
        var source=p.createCommandSourceStack().withPermission(4).withSuppressedOutput();for(var command:List.of("fill 694 63 694 721 63 721 stone","time set noon","weather clear","gamerule doMobSpawning false"))server.getCommands().performPrefixedCommand(source,command);
        for(int y=64;y<=TOP_Y;y+=16)server.getCommands().performPrefixedCommand(source,"fill 704 "+y+" 704 "+END_X+" "+(y+15)+" 719 air");
        positionViewer(p);
        doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[{\"id\":\"buildingcache:phase\",\"domain\":\"world\",\"name\":\"缓存测试\",\"initial\":0}]}}}").getAsJsonObject();
        ExternalVariableService.execute(p,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());
        String glass=UUID.randomUUID().toString();var phase=new BuildingScene.Phase(glass,"玻璃",1,"all",List.of(new BuildingScene.Condition("world",VALUE.toString(),"==",1)));
        String glow=UUID.randomUUID().toString();var luminous=new BuildingScene.Phase(glow,"发光",2,"all",List.of(new BuildingScene.Condition("world",VALUE.toString(),"==",2)));
        var box=new BuildingScene.Box(new BuildingScene.Pos(704,64,704),new BuildingScene.Pos(END_X,TOP_Y,719));var cfg=new BuildingScene.Config(ID,"缓存实端测试",p.level().dimension().location().toString(),box,0,List.of(phase,luminous));
        // Exercise today's complete-section cache route. A null flow is a legacy
        // projection: its native packet deltas depend on timing and do not warm
        // the complete target hash required by the disk-reread assertion below.
        String a=UUID.randomUUID().toString(),b=UUID.randomUUID().toString();
        var flow=new BuildingScene.Flow(List.of(new BuildingScene.Check(a,"玻璃",1,"all",phase.conditions()),new BuildingScene.Check(b,"发光",2,"all",luminous.conditions())),List.of(new BuildingScene.Link(UUID.randomUUID().toString(),"root",a),new BuildingScene.Link(UUID.randomUUID().toString(),a,glass),new BuildingScene.Link(UUID.randomUUID().toString(),"root",b),new BuildingScene.Link(UUID.randomUUID().toString(),b,glow)));
        cfg=new BuildingScene.Config(ID,MANIFEST?"高层半切片":"缓存实端测试",p.level().dimension().location().toString(),MANIFEST?new BuildingScene.Box(box.min(),new BuildingScene.Pos(711,TOP_Y,719)):box,MANIFEST?1:0,List.of(phase,luminous),flow,false);
        var original=new HashMap<String,BuildingScene.Cell>();var stone=new HashMap<String,BuildingScene.Cell>();var changed=new HashMap<String,BuildingScene.Cell>();
        for(int x=704;x<=END_X;x++)for(int y=64;y<=TOP_Y;y++)for(int z=704;z<720;z++){var pos=new BlockPos(x,y,z);String key=new BuildingScene.Pos(x,y,z).key();original.put(key,new BuildingScene.Cell("minecraft:air"));stone.put(key,new BuildingScene.Cell("minecraft:stone"));changed.put(key,new BuildingScene.Cell("minecraft:glass"));}
        var glowing=new HashMap<String,BuildingScene.Cell>();original.keySet().forEach(key->glowing.put(key,new BuildingScene.Cell(LARGE_COMPARISON?"minecraft:air":"minecraft:glowstone")));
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
        for(int x=45;x<=44+HORIZONTAL_SECTIONS-1;x++){
            var extra=p.serverLevel().getChunk(x,44);p.connection.send(new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(extra,p.serverLevel().getLightEngine(),null,null));
            watched.get(p.getUUID()).add(ChunkPos.asLong(x,44));BuildingSceneService.cacheReady(p);
        }
    }
}
