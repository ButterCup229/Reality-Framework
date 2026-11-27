package com.reality.neoforge.creator.building;

import com.reality.neoforge.client.render.block.StructureFirstLight;
import com.reality.neoforge.client.render.block.BuildingLightCadenceTrial;
import com.reality.common.diagnostics.BuildingFlowTrace;

import com.google.gson.*;
import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.buildingcache.ClientBuildingCache;
import com.reality.neoforge.client.refresh.BlockVisualRefreshService;
import com.reality.neoforge.client.render.block.NativeVisualLighting;
import com.reality.neoforge.compat.sodium.SodiumMainWorld;
import com.reality.neoforge.creator.render.RenderPressureTelemetry;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.lang.invoke.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Opt-in real Axiom paste/card-switch measurement. Only opens the marked copied world;
 * calls production queues at normal ticks, and is excluded from the release JAR. */
@EventBusSubscriber(modid="reality", value=Dist.CLIENT)
public final class OuterGodBenchmarkSmoke {
    private static final String SCENE="6fe58b05-e42c-4e6e-8a82-5a847ed6f3dd";
    private static final String CARD="13b3b4e6-eab9-482e-9d45-256151f83ace";
    private static final String SHIP="a8efc4ce-5fa8-460b-b6bd-93defb4d6359";
    private static final String PLAYER_INPUT="player.7458b76a-366a-4020-9f26-8029e11a25c3", WORLD_INPUT="world.5446ed94-b7a0-4ce0-8bc6-83a54e2de4b4";
    private static final String OTHER="52af6bc5-aa50-4555-bbe6-ef2f5c73c9df";
    private static final Gson JSON=new GsonBuilder().setPrettyPrinting().create();
    private static final boolean RAPID_REVERSE = "1".equals(System.getenv("RF_REGION_LIGHT_REVERSE"));
    private static final List<Map<String,Object>> results=new ArrayList<>();
    private static boolean opened,finished,prepared;
    private static OuterGodOverlaySmoke overlay;
    private static volatile boolean setup;
    private static volatile boolean serverPrepared,serverDone;
    private static volatile Throwable failure;
    private static volatile long queuedAt,committedAt,savedAt,serverTickNanos;
    private static volatile String serverStatus="starting";
    private static volatile int serverPending;
    private static volatile long sourceMismatch;
    private static volatile BuildingCacheServer.BulkDiagnostics bulkCurrent,bulkBefore;
    private static List<com.reality.common.diagnostics.PipelineMetrics.Row> stagesBefore;
    private static List<com.reality.common.diagnostics.PipelineMetrics.Row> stagesAtVisible;
    private static ClientBuildingCache.AirDiagnostics airBefore;
    private static ClientBuildingCache.StorageDiagnostics storageAtData;
    private static long clientStoredAt;
    private static long started,stageStart,lastLog,lastProbe,lastFrame,frameMax,frameCount,stableSince,firstData,firstFrame;
    private static double frameTotal;
    private static final List<String> frameSamples=new ArrayList<>();
    private static final List<String> cameraSamples=new ArrayList<>();
    private static boolean awaitingSwitch;
    private static int renderedAfterVerification;
    private static com.reality.neoforge.client.render.block.SpatialBuildingLight.Diagnostics spatialAtVisible;
    private static long lastCameraSample;
    private static boolean visualAudit;
    private static int visualAuditTicks;
    private static CompletableFuture<Integer> shutdownReadiness;
    private static long shutdownQuietSince;
    private static int trial=-1,visibleBuilt,visiblePending,hiddenPending;
    private static final List<String> hiddenSamples=new ArrayList<>();
    private static String frameWait="not started";
    private static final Map<SectionPos,byte[]> lightBeforeRelease=new LinkedHashMap<>();
    private static byte[] observeLight(net.minecraft.client.multiplayer.ClientLevel level,SectionPos section) {
        if(!level.hasChunk(section.x(),section.z()))return null;
        byte[] values=new byte[512];int i=0;
        var pos=new BlockPos.MutableBlockPos();
        for(int x=0;x<16;x+=2)for(int z=0;z<16;z+=2)for(int y=0;y<16;y+=2){
            pos.set(section.minBlockX()+x,section.minBlockY()+y,section.minBlockZ()+z);
            values[i++]=(byte)(level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,pos)
                    |level.getBrightness(net.minecraft.world.level.LightLayer.SKY,pos)<<4);
        }
        return values;
    }
    private static JsonObject doc;
    private static Object buffer;
    private static Class<?> bufferType;
    private static BlockState empty;
    private static Long2ObjectMap<PalettedContainer<BlockState>> expected;
    private static SavedExpectation savedInside,savedOutside;
    private static BuildingScene.Recording savedRecording;
    private static long expectedCount=2260039,verificationNanos;
    private record SavedExpectation(Long2ObjectMap<PalettedContainer<BlockState>> sections,
                                    Map<BlockPos,BlockState> samples,long count,long shipNonAir){}
    private static final Map<SectionPos,BlockPos> orderProbes=new LinkedHashMap<>();
    private static final Map<SectionPos,SodiumMainWorld.Section> probeBefore=new HashMap<>();
    private static final Map<SectionPos,Map<String,Object>> probeRows=new LinkedHashMap<>();
    private static final Map<SectionPos,BlockState> probeTargets=new HashMap<>();
    private static final Map<BlockPos,BlockState> witnesses=new LinkedHashMap<>();
    private static final Map<BlockPos,BlockState> originals=new LinkedHashMap<>();
    private static CompletableFuture<Void> decoding;
    private static CompletableFuture<Void> nativeBaseline;
    private static long beforeBytes,beforeChanged,beforeSection;
    private static long mismatchSince,lastMismatchLog;
    private static Path report(){return Path.of(System.getProperty("reality.outerGodReport"));}
    private static boolean enabled(){return Boolean.getBoolean("reality.outerGodBenchmark");}
    private static boolean telemetryEnabled(){return enabled()&&System.getProperty("reality.renderTelemetryDir")!=null;}
    private static boolean dataOnly(){return Boolean.getBoolean("reality.outerGodDataOnly");}
    private static boolean multiCards(){return Boolean.getBoolean("reality.outerGodMultiCards");}
    private static int shipPriority(){return Integer.getInteger("reality.outerGodShipPriority",20);}
    private static boolean switchCycle(){return Boolean.getBoolean("reality.outerGodSwitchCycle");}
    private static boolean switchOnly(){return Boolean.getBoolean("reality.outerGodSwitchOnly")||switchCycle();}
    // A saved-card round trip must retain the ship inside the subspace card.
    // The destructive paste fixture and its exterior-only blueprint are separate tests.
    private static String outsideCard(){return switchCycle()?"base":OTHER;}
    private static String targetCard(){return wantsModel()?CARD:outsideCard();}
    private static ServerPlayer actor(){var s=Minecraft.getInstance().getSingleplayerServer();return s==null?null:s.getPlayerList().getPlayerByName("OuterGodQA");}
    private static Object field(Object object,String name)throws Exception{var f=object instanceof Class<?> c?c.getDeclaredField(name):object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object instanceof Class<?>?null:object);}
    private static BuildingSceneStore store()throws Exception{return (BuildingSceneStore)field(BuildingSceneService.class,"store");}
    private static JsonObject act(ServerPlayer p,String op,String card)throws Exception{
        var req=new JsonObject();req.addProperty("operation",op);req.addProperty("sceneId",SCENE);req.addProperty("cardId",card);req.addProperty("expectedRevision",store().get(SCENE).revision());
        return BuildingSceneService.execute(p,req,doc);
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!enabled()||finished)return;var mc=Minecraft.getInstance();
        try{
            if(started==0)started=System.nanoTime();
            if(System.nanoTime()-(stageStart==0?started:stageStart)>1_800_000_000_000L)throw new AssertionError("30 minute stage safety deadline; no passing result");
            var root=mc.gameDirectory.toPath().toRealPath();
            if(!root.getFileName().toString().equals("run-outer-god-benchmark")||!Files.isRegularFile(root.resolve("OUTER_GOD_TEST_COPY.txt")))throw new AssertionError("Unmarked/non-isolated world");
            if(Files.exists(root.resolve("STOP_TEST")))throw new AssertionError("Operator stopped isolated test; save and exit");
            if(visualAudit){runVisualAudit(mc);return;}
            mc.options.pauseOnLostFocus=false;mc.options.enableVsync().set(false);mc.options.framerateLimit().set(260);
            mc.options.renderDistance().set(32);mc.options.simulationDistance().set(32);mc.options.bobView().set(false);mc.options.cloudStatus().set(CloudStatus.OFF);
            if(mc.screen!=null&&mc.screen.getClass().getSimpleName().equals("LoadingErrorScreen")){
                // The copied YSM native library reports err 54 under forgeclientdev.
                // Continue only when NeoForge offers its nonfatal main-menu action.
                var button=mc.screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b&&b.active&&(b.getMessage().getString().equals("继续进入主菜单")||b.getMessage().getString().equals("Continue to Main Menu")))
                    .map(c->(net.minecraft.client.gui.components.Button)c).findFirst();
                if(button.isPresent()){RealityMod.LOGGER.info("OUTER_GOD_NONFATAL_WARNING continue copied dev environment");button.get().onPress();return;}
            }
            if(mc.screen!=null&&(mc.screen.getClass().getName().equals("com.yuushya.gui.CheckScreen")||mc.screen instanceof BackupConfirmScreen)){
                mc.screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b&&(b.getMessage().getString().equals("继续")||b.getMessage().getString().contains("I know")||b.getMessage().getString().contains("我知道")))
                    .map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow().onPress();return;
            }
            if(!opened&&mc.screen instanceof TitleScreen&&mc.getOverlay()==null){
                opened=true;
                RealityMod.LOGGER.info("OUTER_GOD_MENU_READY epochMs={} jvmUptimeMs={}",System.currentTimeMillis(),java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime());
                mc.createWorldOpenFlows().openWorld("OuterGodQA",()->{throw new AssertionError("Copied world missing");});
            }
            if(failure!=null)throw new AssertionError("Server/blueprint failed",failure);
            if(mc.player==null||mc.level==null)return;
            mc.player.getAbilities().flying=true;
            if(!setup){
                setup=true;Files.createDirectories(report());
                RealityMod.LOGGER.info("OUTER_GOD_PLAYER_READY epochMs={} jvmUptimeMs={}",System.currentTimeMillis(),java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime());
                int refresh=Integer.getInteger("reality.outerGodRefreshPerTick",-1);
                if(refresh < -1)throw new AssertionError("Invalid shared refresh count");
                if(refresh>=0)((net.neoforged.neoforge.common.ModConfigSpec.IntValue)field(
                        com.reality.neoforge.client.refresh.ClientRenderConfig.class,"SECTIONS")).set(refresh);
                RenderPressureTelemetry.open(mc,false);return;
            }
            if(!serverPrepared)return;
            if(overlay!=null){
                if(overlay.tick()){overlay=null;verifiedLeg(mc);}
                return;
            }
            if(awaitingSwitch){
                if(renderedAfterVerification>=2){awaitingSwitch=false;next(mc);}
                return;
            }
            if(multiCards()){
                var desired=BuildingUpdateOrder.valueOf(System.getProperty("reality.outerGodOrder","TOP_DOWN"));
                if(com.reality.neoforge.client.refresh.ClientRenderConfig.buildingOrder()!=desired)
                    ((net.neoforged.neoforge.common.ModConfigSpec.EnumValue<BuildingUpdateOrder>)field(com.reality.neoforge.client.refresh.ClientRenderConfig.class,"BUILDING_ORDER")).set(desired);
            }
            mc.setScreen(null);mc.player.setYRot(OuterGodLightProbeSmoke.exterior()?70:180);mc.player.setXRot(OuterGodLightProbeSmoke.exterior()?72:-3);mc.options.hideGui=true;
            if(Boolean.getBoolean("reality.outerGodMotion")&&prepared){
                // Isolated fixture only. Continuous flight crosses real chunk columns;
                // normal player packets drive watches, instead of force-loading a route.
                double seconds=(System.nanoTime()-stageStart)/1e9;
                var target=new net.minecraft.world.phys.Vec3(105+48*Math.sin(seconds*.32),109+8*Math.sin(seconds*.21),6+24*Math.sin(seconds*.43));
                if(System.getProperty("reality.outerGodMotionMode","collision").equals("direct"))mc.player.setPos(target);
                else moveWithCollisions(mc,target);
                mc.player.setYRot((float)(180+100*Math.sin(seconds*.36)));
                mc.player.setXRot((float)(-3+16*Math.sin(seconds*.23)));
                mc.options.hideGui=false;
            }
            if(decoding==null){decoding=CompletableFuture.runAsync(()->{try{decode(root);}catch(Throwable t){failure=t;}});return;}
            if(!decoding.isDone())return;decoding.join();
            if(!prepared){
                prepared=true;
                if("1".equals(System.getenv("RF_MEASURE_FOCUS")) && !mc.isWindowActive())
                    org.lwjgl.glfw.GLFW.glfwFocusWindow(mc.getWindow().getWindow());
                stageStart=System.nanoTime();RenderPressureTelemetry.phase("WARMUP",-1,BuildingBulkSection.SEND_PER_TICK);
                RealityMod.LOGGER.info("OUTER_GOD_WARMUP sections={} witnesses={}",expected.size(),witnesses.size());
            }
            OuterGodRuntimeLightSmoke.tick(mc.level);
            if (RAPID_REVERSE && trial == 0 && reverseDuringPropagation(mc)) return;
            long now=System.nanoTime();
            if(now-lastLog>5_000_000_000L){lastLog=now;RealityMod.LOGGER.info("OUTER_GOD_PROGRESS trial={} seconds={} server={} pending={} cache={} apply={} refresh={} sodium={} visible={}/{} lighting={} dataMs={}",trial,(now-stageStart)/1e9,serverStatus,serverPending,ClientBuildingCache.diagnostics(),ClientBuildingCache.applyDiagnostics(),BlockVisualRefreshService.getInstance().dispatchDiagnostics(),SodiumMainWorld.sample(),visibleBuilt,visiblePending,NativeVisualLighting.hasPending(),firstData/1e6);}
            if(now==lastLog){RealityMod.LOGGER.info("OUTER_GOD_CLIENT_FLOW {}",ClientBuildingCache.flowDiagnostics());RealityMod.LOGGER.info("OUTER_GOD_FRAME_WAIT {}",frameWait);}
            if(now-lastProbe<200_000_000L)return;lastProbe=now;
            if(multiCards()&&trial>=0)sampleOrderProbes(now);
            // Unused OFFER downloads can continue after native packets already
            // delivered every target cell. They are not part of replacement time.
            boolean quiet=serverDone&&ClientBuildingCache.diagnostics().pendingUses()==0
                &&!ClientBuildingCache.structurePending()&&BlockVisualRefreshService.getInstance().applicationDiagnostics().owners()==0;
            if(trial<0){
                if(now-stageStart<15_000_000_000L||!quiet||!allChunksLoaded()){stableSince=0;return;}
                if(stableSince==0)stableSince=now;if(now-stableSince<3_000_000_000L)return;
                if(switchCycle()){
                    if(nativeBaseline==null){nativeBaseline=mc.getSingleplayerServer().submit(()->{
                        try{captureNativeBaseline();}catch(Exception ex){throw new CompletionException(ex);}
                    });return;}
                    if(!nativeBaseline.isDone())return;nativeBaseline.join();if(multiCards()&&orderProbes.isEmpty())prepareOrderProbes();
                    if(OuterGodVisibleFrameSmoke.enabled())OuterGodVisibleFrameSmoke.prepare(savedInside.sections());
                    selectSavedExpectation(savedOutside);
                    if(!samplesMatch()||!verifyAll())throw new AssertionError("Saved ship baseline differs before either transition");
                    if("settled".equals(System.getenv("RF_OUTER_GOD_LIGHT_PROBE")))
                        OuterGodLightProbeSmoke.capture(mc.level,report(),-1,true);
                    Screenshot.grab(report().toFile(),"ship-before.png",mc.getMainRenderTarget(),m->{});
                }
                afterVerification();return;
            }
            if(!quiet){stableSince=0;mismatchSince=0;return;}
            if(!samplesMatch()){
                stableSince=0;if(mismatchSince==0)mismatchSince=now;
                if(now-lastMismatchLog>5_000_000_000L){lastMismatchLog=now;var mismatches=new ArrayList<String>();
                    for(var witness:witnesses.entrySet()){
                        var actual=mc.level.getBlockState(witness.getKey());
                        if(expectsStoredState()?actual!=witness.getValue():!actual.isAir())mismatches.add(witness.getKey()+" expected="+(expectsStoredState()?witness.getValue():"air")+" actual="+actual);
                        if(mismatches.size()==8)break;
                    }
                    RealityMod.LOGGER.error("OUTER_GOD_MISMATCH quiet={} uses={} repairs={} sample={}",quiet,ClientBuildingCache.diagnostics().pendingUses(),((Map<?,?>)field(ClientBuildingCache.class,"reliable")).size(),mismatches);
                }
                if(now-mismatchSince>15_000_000_000L)throw new AssertionError("All replacement/repair queues idle but model witnesses still differ");
                return;
            }
            mismatchSince=0;
            if (firstData == 0) BuildingLightCadenceTrial.placed();
            if (firstData == 0 && StructureFirstLight.ENABLED) {
                if ("1".equals(System.getenv("RF_OUTER_GOD_STRUCTURE_FIRST_PICTURE"))) {
                    Screenshot.grab(report().toFile(),"structure-before-light-"+trial+".png",mc.getMainRenderTarget(),m->{});
                    lightBeforeRelease.clear();
                    for(var section:orderProbes.keySet()){
                        var values=observeLight(mc.level,section);
                        if(values!=null)lightBeforeRelease.put(section,values);
                    }
                }
                StructureFirstLight.placed(mc.level);
            }
            if(firstData==0){firstData=System.nanoTime()-stageStart;storageAtData=ClientBuildingCache.storageDiagnostics();RenderPressureTelemetry.phase("BACKGROUND",trial,BuildingBulkSection.SEND_PER_TICK);RealityMod.LOGGER.info("OUTER_GOD_DATA trial={} millis={} storage={}",trial,firstData/1e6,storageAtData);OuterGodLightProbeSmoke.capture(mc.level,report(),trial,false);OuterGodRuntimeLightSmoke.start(mc.level);}
            var storage=ClientBuildingCache.storageDiagnostics();
            if(clientStoredAt==0&&storage.pendingIo()==0&&storage.pendingWrites()==0&&ClientBuildingCache.diagnostics().pendingDownloads()==0)clientStoredAt=now-stageStart;
            if(!dataOnly()&&firstFrame==0)return;
            if(stableSince==0)stableSince=now;if(now-stableSince<1_000_000_000L||savedAt==0||clientStoredAt==0)return;
            // Full validation itself costs hundreds of ms on the main thread. Run
            // it after the measured presentation window, retain every assertion,
            // and never publish a passing result if the final full check differs.
            if(!OuterGodRuntimeLightSmoke.verified(report(),trial))return;
            RenderPressureTelemetry.phase("VERIFY",trial,BuildingBulkSection.SEND_PER_TICK);
            if(!verifyAll())throw new AssertionError("Full saved/blueprint content differs after presentation");
            OuterGodLightProbeSmoke.capture(mc.level,report(),trial,true);
            if(switchCycle()&&multiCards()&&"1".equals(System.getenv("RF_SKY_ONLY_COMPARE")))
                OuterGodSkyOnlyComparison.check(mc.level,savedRecording.config().boxFor(CARD),trial,report());
            if(switchCycle()&&multiCards()&&"1".equals(System.getenv("RF_SKY_PAK_COOK")))
                OuterGodSkyPakComparison.check(mc.level,savedRecording.config().boxFor(CARD),trial,report());
            if(trial==0&&switchCycle()&&multiCards())OuterGodBlockBakeSmoke.check(mc.level,savedRecording,CARD,SHIP,report());
            finishTrial(mc);
            if(switchCycle() && multiCards() && "1".equals(System.getenv("RF_PORTABLE_SKY_CHECK"))){
                PortableSkyCheckSmoke.actual(mc.level,savedRecording.config().boxFor(CARD),trial,report());
                overlay=new OuterGodOverlaySmoke(mc,actor(),store(),savedRecording,CARD,SHIP,trial,report(),20261120L+trial);
            }else verifiedLeg(mc);
        }catch(Throwable t){
            if(overlay!=null)try{overlay.cleanup();}catch(Throwable cleanup){t.addSuppressed(cleanup);}
            finished=true;RealityMod.LOGGER.error("OUTER_GOD_FAIL",t);
            try{Files.createDirectories(report());Files.writeString(report().resolve("failure.txt"),t.toString()+"\n"+serverStatus);writeResults();finishTelemetry(false);}catch(Exception ignored){}
            mc.stop();
        }
    }
    private static void verifiedLeg(Minecraft mc) throws Exception{
            if(trial>=(switchCycle()?1:switchOnly()?0:2)){
                writeResults();finishTelemetry(true);
                if(Boolean.getBoolean("reality.outerGodVisualAudit")&&!dataOnly()){
                    visualAudit=true;stageStart=System.nanoTime();
                    double x=switchCycle()?205:105,y=switchCycle()?165:109,z=switchCycle()?140:6;
                    float yaw=switchCycle()?127:180,pitch=switchCycle()?18:-3;
                    mc.player.setPos(x,y,z);mc.player.setYRot(yaw);mc.player.setXRot(pitch);
                    mc.getSingleplayerServer().execute(()->actor().teleportTo(actor().serverLevel(),x,y,z,Set.of(),yaw,pitch));
                }else complete(mc);
            }else afterVerification();

    }
    private static void prepareServer()throws Exception{
        var p=actor();p.server.getPlayerList().op(p.getGameProfile());p.setGameMode(GameType.CREATIVE);
        var orbit=p.server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse("ad_astra:earth_orbit")));if(orbit==null)throw new AssertionError("Orbit unavailable");
        boolean exterior=OuterGodLightProbeSmoke.exterior();
        p.teleportTo(orbit,105,exterior?280:109,6,Set.of(),exterior?70:180,exterior?72:-3);p.getAbilities().mayfly=true;p.getAbilities().flying=true;p.setNoGravity(true);p.onUpdateAbilities();
        var st=store();var entry=st.get(SCENE);if(entry==null)throw new AssertionError("Actual building scene missing");
        Files.writeString(report().resolve("source-scene-config.json"),JSON.toJson(entry.draft().config()));
        // Fixture reset is confined to the copied scene. Retain the real geometry,
        // cards, coordinates, original map and rules; only empty the target card.
        var data=entry.draft();
        if(multiCards()){
            var c=data.config();var phases=c.phases().stream().map(v->new BuildingScene.Phase(v.id(),v.name(),v.id().equals(SHIP)?shipPriority():v.id().equals(CARD)?10:v.priority(),v.mode(),v.conditions(),v.box(),v.empty(),v.interactionMode(),v.inventoryMode())).toList();
            data=data.configure(new BuildingScene.Config(c.id(),c.name(),c.dimension(),c.box(),c.priority(),phases,c.flow(),c.empty(),c.rootRemoved(),c.interactionMode(),c.inventoryMode()));
            st.publish(data,entry.revision());
            Files.writeString(report().resolve("tested-scene-config.json"),JSON.toJson(data.config()));
        }
        if(switchCycle())savedRecording=data;
        if(!switchOnly()){
            var states=new LinkedHashMap<>(data.states());states.remove(CARD);
            st.recordLive(new BuildingScene.Recording(data.config(),data.original(),data.base(),states,data.initialized()),entry.revision());st.flushAsync();
        }else if(!data.states().containsKey(CARD))throw new AssertionError("Switch-only requires a previously pasted copied card");
        doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(JSON.toJsonTree(data.config()));
        if(multiCards())setRuntimeSelection(p,false);else act(p,switchOnly()?"preview":"record",switchOnly()?outsideCard():CARD);serverPrepared=true;
    }
    @SuppressWarnings("unchecked") private static void decode(Path root)throws Throwable{
        long begin=System.nanoTime();bufferType=Class.forName("com.moulberry.axiom.world_modification.BlockBuffer");
        empty=(BlockState)bufferType.getField("EMPTY_STATE").get(null);
        if(switchCycle()){
            var registry=Minecraft.getInstance().level.holderLookup(Registries.BLOCK);
            var palette=new HashMap<String,BlockState>();
            savedInside=compileSavedExpectation(CARD,registry,palette);
            if(multiCards()&&shipPriority()>10)savedInside=overlaySavedShip(savedInside,registry,palette);
            savedOutside=compileSavedExpectation("base",registry,palette);
            if(savedInside.shipNonAir()<170000||savedOutside.shipNonAir()<170000)
                throw new AssertionError("Saved-card fixture lost the ship; do not substitute the exterior-only paste fixture");
            selectSavedExpectation(savedOutside);
            Files.writeString(report().resolve("saved-card-contract.json"),JSON.toJson(Map.of(
                    "sceneId",SCENE,"sequence",List.of("base",CARD,"base"),"switches",2,
                    "insideCells",savedInside.count(),"outsideCells",savedOutside.count(),
                    "insideShipNonAir",savedInside.shipNonAir(),"outsideShipNonAir",savedOutside.shipNonAir(),
                    "preparationMillis",(System.nanoTime()-begin)/1e6)));
            RealityMod.LOGGER.info("OUTER_GOD_SAVED_CARDS inside={} outside={} shipInside={} shipOutside={}",
                    savedInside.count(),savedOutside.count(),savedInside.shipNonAir(),savedOutside.shipNonAir());
            return;
        }
        var io=Class.forName("com.moulberry.axiom.blueprint.BlueprintIo");Object raw;
        try(var in=Files.newInputStream(root.resolve("config/axiom/blueprints/外神内部空间_仅船外新增结构.bp"))){raw=io.getMethod("readRawBlueprint",java.io.InputStream.class).invoke(null,in);}
        var type=raw.getClass();Object header=type.getMethod("header").invoke(raw);
        // BlueprintIo already translates a legacy file sentinel to BlockBuffer's
        // current EMPTY_STATE. Header.emptyBlockState describes the FILE encoding.
        empty=(BlockState)bufferType.getField("EMPTY_STATE").get(null);
        if(!((Map<?,?>)type.getMethod("blockEntities").invoke(raw)).isEmpty()||!((List<?>)type.getMethod("entities").invoke(raw)).isEmpty())throw new AssertionError("Unexpected entity data; cannot discard");
        var blocks=(Long2ObjectMap<PalettedContainer<BlockState>>)type.getMethod("blocks").invoke(raw);
        buffer=bufferType.getConstructor().newInstance();
        var set=MethodHandles.publicLookup().findVirtual(bufferType,"set",MethodType.methodType(void.class,int.class,int.class,int.class,BlockState.class)).asType(MethodType.methodType(void.class,Object.class,int.class,int.class,int.class,BlockState.class));
        int count=0;
        for(var entry:blocks.long2ObjectEntrySet()){
            var section=BlockPos.of(entry.getLongKey());var values=entry.getValue();
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
                var state=values.get(x,y,z);if(state==empty)continue;
                int wx=section.getX()*16+x-282,wy=section.getY()*16+y+4,wz=section.getZ()*16+z-267;
                if(wx< -282||wx>375||wy<4||wy>246||wz< -267||wz>319)throw new AssertionError("Blueprint coordinate contract differs: "+wx+","+wy+","+wz+" state="+state+" empty="+empty);
                set.invokeExact(buffer,wx,wy,wz,state);count++;
            }
        }
        if(count!=2260039)throw new AssertionError("Actual blueprint count="+count);
        expected=new Long2ObjectOpenHashMap<>();
        for(var e:(Set<Long2ObjectMap.Entry<PalettedContainer<BlockState>>>)bufferType.getMethod("entrySet").invoke(buffer)){
            expected.put(e.getLongKey(),e.getValue());var origin=BlockPos.of(e.getLongKey());
            outer:for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){var s=e.getValue().get(x,y,z);if(s==(BlockState)bufferType.getField("EMPTY_STATE").get(null))continue;witnesses.put(new BlockPos(origin.getX()*16+x,origin.getY()*16+y,origin.getZ()*16+z),s);break outer;}
        }
        empty=(BlockState)bufferType.getField("EMPTY_STATE").get(null);
        RealityMod.LOGGER.info("OUTER_GOD_BLUEPRINT blocks={} sourceSections={} worldSections={} preparationMillis={}",count,blocks.size(),expected.size(),(System.nanoTime()-begin)/1e6);
    }
    /** Immutable saved cells are compiled off-thread. Native world access stays in the
     * existing client/server probes; no Axiom buffer or world mutation is needed here. */
    private static SavedExpectation compileSavedExpectation(String card,
            net.minecraft.core.HolderLookup<net.minecraft.world.level.block.Block> registry,
            Map<String,BlockState> palette){
        var sections=new Long2ObjectOpenHashMap<PalettedContainer<BlockState>>();
        var samples=new LinkedHashMap<BlockPos,BlockState>();long[] counts={0,0};
        savedRecording.visitSelected(card,true,(pos,cell)->{
            var state=palette.computeIfAbsent(cell.block(),text->{try{
                return net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(registry,new com.mojang.brigadier.StringReader(text),false).blockState();
            }catch(Exception ex){throw new IllegalArgumentException(text,ex);}});
            long key=BlockPos.asLong(pos.x()>>4,pos.y()>>4,pos.z()>>4);
            var section=sections.get(key);
            if(section==null){
                section=new PalettedContainer<>(net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY,empty,PalettedContainer.Strategy.SECTION_STATES);
                sections.put(key,section);samples.put(new BlockPos(pos.x(),pos.y(),pos.z()),state);
            }
            section.set(pos.x()&15,pos.y()&15,pos.z()&15,state);counts[0]++;
            if(!state.isAir()&&pos.x()>=-31&&pos.x()<=147&&pos.y()>=80&&pos.y()<=135&&pos.z()>=-8&&pos.z()<=68)counts[1]++;
        });
        return new SavedExpectation(sections,samples,counts[0],counts[1]);
    }
    private static void selectSavedExpectation(SavedExpectation value){
        expected=value.sections();expectedCount=value.count();witnesses.clear();witnesses.putAll(value.samples());
    }
    /** Base owns only its declared range. Outside it the expectation is today's
     * native server world, not the original-value archive from an older recording.
     * Capture before either measured transition; never infer restored blocks from
     * the client being verified. All native reads run on the server owner thread. */
    private static void captureNativeBaseline()throws Exception{
        if(!savedRecording.config().entryCard().equals("base"))throw new AssertionError("Unexpected saved graph entry");
        var level=actor().serverLevel();var box=savedRecording.config().box();long changed=0,nonAir=0,sharedStates=0;
        var backings=BuildingNativeBackings.of(level);var cursor=new BlockPos.MutableBlockPos();
        var examples=new ArrayList<String>();
        for(var entry:savedOutside.sections().long2ObjectEntrySet()){
            var section=BlockPos.of(entry.getLongKey());var chunk=level.getChunkSource().getChunkNow(section.getX(),section.getZ());
            if(chunk==null)throw new AssertionError("Native baseline chunk not loaded: "+section);
            var nativeStates=chunk.getSection(level.getSectionIndexFromSectionY(section.getY())).getStates();var target=entry.getValue();
            for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++){
                var stored=target.get(x,y,z);if(stored==empty)continue;
                int wx=section.getX()*16+x,wy=section.getY()*16+y,wz=section.getZ()*16+z;
                boolean managed=wx>=box.min().x()&&wx<=box.max().x()&&wy>=box.min().y()&&wy<=box.max().y()&&wz>=box.min().z()&&wz<=box.max().z();
                var real=nativeStates.get(x,y,z);cursor.set(wx,wy,wz);
                // Installed functional hosts retain their data in the server world;
                // leaving their card restores the coordinate's original visual.
                var value=managed?stored:backings.original(cursor,real);
                if(value!=stored){target.set(x,y,z,value);changed++;if(examples.size()<32)examples.add(wx+","+wy+","+wz+": archived="+stored+", native="+value);}
                var inside=savedInside.sections().get(entry.getLongKey());var wanted=inside.get(x,y,z);
                if(wanted!=empty&&wanted.getBlock()==real.getBlock()&&BuildingSceneBlocks.shared(real)&&wanted!=real){inside.set(x,y,z,real);sharedStates++;}
                if(!value.isAir()&&wx>=-31&&wx<=147&&wy>=80&&wy<=135&&wz>=-8&&wz<=68)nonAir++;
            }
        }
        var samples=new LinkedHashMap<BlockPos,BlockState>();
        for(var pos:savedOutside.samples().keySet())samples.put(pos,savedOutside.sections().get(BlockPos.asLong(pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4)).get(pos.getX()&15,pos.getY()&15,pos.getZ()&15));
        savedOutside=new SavedExpectation(savedOutside.sections(),samples,savedOutside.count(),nonAir);
        if(nonAir<170000)throw new AssertionError("Native baseline lacks the ship: "+nonAir);
        var insideSamples=new LinkedHashMap<BlockPos,BlockState>();
        for(var pos:savedInside.samples().keySet())insideSamples.put(pos,savedInside.sections().get(BlockPos.asLong(pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4)).get(pos.getX()&15,pos.getY()&15,pos.getZ()&15));
        savedInside=new SavedExpectation(savedInside.sections(),insideSamples,savedInside.count(),savedInside.shipNonAir());
        Files.writeString(report().resolve("native-baseline.json"),JSON.toJson(Map.of("archiveDifferences",changed,"shipNonAir",nonAir,"sharedLiveStates",sharedStates,"examples",examples,"source","server before either switch; installed backings restore original visual")));
    }
    @SubscribeEvent public static void serverPre(ServerTickEvent.Pre e){if(enabled())serverTickNanos=System.nanoTime();}
    @SubscribeEvent public static void serverTick(ServerTickEvent.Post e){
        if(!enabled()||finished)return;
        if(!serverPrepared){
            if(setup&&actor()!=null&&BuildingSceneService.isReady())try{prepareServer();}catch(Throwable t){failure=t;}
            return;
        }
        try{
            var p=actor();p.getAbilities().flying=true;p.setNoGravity(true);p.setDeltaMovement(0,0,0);
            bulkCurrent=BuildingCacheServer.bulkDiagnostics(p);
            var status=BuildingExternalEdits.status(p);serverStatus=status==null?"idle":status.toString();
            serverPending=0;for(var v:((Map<?,?>)field(BuildingSceneService.class,"views")).values())serverPending+=((Set<?>)field(v,"pending")).size();
            if(trial>=0&&queuedAt>0&&!BuildingExternalEdits.busy(SCENE)&&committedAt==0)committedAt=System.nanoTime();
            boolean saved=!store().hasPendingWrites();if(committedAt>0&&saved&&savedAt==0)savedAt=System.nanoTime();
            // Disk autosave is timed separately; it must not postpone the measured
            // point where the player already has the complete new structure.
            serverDone=status==null&&serverPending==0;
            if(e.getServer().getTickCount()%100==0){
                var session=((Map<?,?>)field(BuildingCacheServer.class,"sessions")).get(p.getUUID());
                RealityMod.LOGGER.info("OUTER_GOD_SERVER tickMillis={} pending={} phase={} plans={} planning={} known={} fallback={}",(System.nanoTime()-serverTickNanos)/1e6,serverPending,serverStatus,
                    ((Map<?,?>)field(BuildingCacheServer.class,"plans")).size(),((Map<?,?>)field(BuildingCacheServer.class,"planning")).size(),session==null?-1:((Set<?>)field(session,"known")).size(),session==null?-1:((Set<?>)field(session,"nativeFallback")).size());
                diagnoseHead(p,session);
                RealityMod.LOGGER.info("OUTER_GOD_BULK {}",bulkCurrent);
                RealityMod.LOGGER.info("OUTER_GOD_SERVER_FLOW {}",BuildingCacheServer.flowDiagnostics(p));
            }
        }catch(Throwable t){failure=t;}
    }
    private static boolean allChunksLoaded(){var level=Minecraft.getInstance().level;for(var pos:witnesses.keySet())if(level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null)return false;return true;}
    private static boolean wantsModel(){return trial%2==0;}
    private static boolean expectsStoredState(){return switchCycle()||wantsModel();}
    private static boolean samplesMatch(){var level=Minecraft.getInstance().level;for(var e:witnesses.entrySet()){if(!level.hasChunk(e.getKey().getX()>>4,e.getKey().getZ()>>4))return false;if(expectsStoredState()?level.getBlockState(e.getKey())!=e.getValue():!level.getBlockState(e.getKey()).isAir())return false;}return true;}
    private static boolean verifyAll(){
        long begin=System.nanoTime();var level=Minecraft.getInstance().level;long count=0;
        for(var e:expected.long2ObjectEntrySet()){
            var s=BlockPos.of(e.getLongKey());var chunk=level.getChunkSource().getChunkNow(s.getX(),s.getZ());if(chunk==null)return false;
            var actual=chunk.getSection(level.getSectionIndexFromSectionY(s.getY())).getStates();
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){var v=e.getValue().get(x,y,z);if(v==empty)continue;var a=actual.get(x,y,z);if(expectsStoredState()?a!=v:!a.isAir()){
                RealityMod.LOGGER.error("OUTER_GOD_FULL_MISMATCH card={} pos={},{},{} expected={} actual={}",trial<0?outsideCard():targetCard(),s.getX()*16+x,s.getY()*16+y,s.getZ()*16+z,v,a);return false;
            }count++;}
        }
        if(count!=expectedCount)throw new AssertionError("Verification count changed: "+count+" expected "+expectedCount);
        verificationNanos+=System.nanoTime()-begin;
        return true;
    }
    private static void setRuntimeSelection(ServerPlayer p,boolean inside)throws Exception{
        var bridge=RealityMod.getInstance().getHolderBridge();
        bridge.ofLevel(p.level()).set(com.reality.core.id.VariableId.parse(WORLD_INPUT),0);
        // Current saved rules use membership (has), not only numeric equality.
        // Zero would still select subspace and invalidate the outside baseline.
        if(inside)bridge.ofPlayer(p).set(com.reality.core.id.VariableId.parse(PLAYER_INPUT),1);
        else bridge.ofPlayer(p).removeExplicit(com.reality.core.id.VariableId.parse(PLAYER_INPUT));
        act(p,"resume","");BuildingSceneService.refresh(p);
        var c=store().get(SCENE).published().config();
        var selected=c.selectAll((domain,key)->(domain.equals("world")?bridge.ofLevel(p.level()):bridge.ofPlayer(p)).effectiveRaw(com.reality.core.id.VariableId.parse(key)));
        var wanted=inside?(shipPriority()>10?List.of(SHIP,CARD):List.of(CARD,SHIP)):List.of("base");
        if(!selected.equals(wanted))throw new AssertionError("Wrong live multi-card selection: "+selected+" expected "+wanted);
        if(((Map<?,?>)field(BuildingSceneService.class,"previews")).containsKey(p.getUUID())||((Map<?,?>)field(BuildingSceneService.class,"recording")).containsKey(p.getUUID()))throw new AssertionError("Measurement must not lock an individual card");
        if(trial>=0){var view=((Map<?,?>)field(BuildingSceneService.class,"views")).get(p.getUUID());
            if(!BuildingUpdateOrder.valueOf(System.getProperty("reality.outerGodOrder")).equals(field(view,"order")))throw new AssertionError("Server order preference not negotiated before switch");
            if(!p.connection.hasChannel(com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.TYPE))throw new AssertionError("Wide priority channel missing");}
        RealityMod.LOGGER.info("OUTER_GOD_MULTI_SELECTION inside={} cards={} order={}",inside,selected,((Map<?,?>)field(BuildingSceneService.class,"views")).get(p.getUUID())==null?"none":field(((Map<?,?>)field(BuildingSceneService.class,"views")).get(p.getUUID()),"order"));
    }
    /** Independent coordinate reference from persisted values, not production composition. */
    private static SavedExpectation overlaySavedShip(SavedExpectation original,net.minecraft.core.HolderLookup<net.minecraft.world.level.block.Block> registry,Map<String,BlockState> palette)throws Exception{
        var box=savedRecording.config().boxFor(SHIP);var cells=savedRecording.states().getOrDefault(SHIP,Map.of());boolean blank=savedRecording.config().emptyCard(SHIP);
        long changed=0,shipNonAir=0;var points=new ArrayList<String>();
        for(var entry:original.sections().long2ObjectEntrySet()){
            var section=BlockPos.of(entry.getLongKey());int sx=section.getX()<<4,sy=section.getY()<<4,sz=section.getZ()<<4;
            if(sx>box.max().x()||sx+15<box.min().x()||sy>box.max().y()||sy+15<box.min().y()||sz>box.max().z()||sz+15<box.min().z())continue;
            var target=entry.getValue();
            for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++){
                var pos=new BuildingScene.Pos(sx+x,sy+y,sz+z);if(!box.contains(pos)||target.get(x,y,z)==empty)continue;
                var cell=cells.get(pos.key());BlockState value=target.get(x,y,z);
                if(cell!=null){value=palette.get(cell.block());if(value==null){value=net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(registry,new com.mojang.brigadier.StringReader(cell.block()),false).blockState();palette.put(cell.block(),value);}}
                else if(blank)value=net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                if(value!=target.get(x,y,z)){changed++;if(points.size()<16)points.add(pos.key());target.set(x,y,z,value);}if(!value.isAir())shipNonAir++;
            }
        }
        var samples=new LinkedHashMap<BlockPos,BlockState>();for(var pos:original.samples().keySet())samples.put(pos,original.sections().get(BlockPos.asLong(pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4)).get(pos.getX()&15,pos.getY()&15,pos.getZ()&15));
        Files.writeString(report().resolve("ship-overlay-reference.json"),JSON.toJson(Map.of("differentFromLargeCard",changed,"shipNonAir",shipNonAir,"examples",points,"reference","persisted small-card cells over persisted large-card projection")));
        return new SavedExpectation(original.sections(),samples,original.count(),shipNonAir);
    }
    private static void prepareOrderProbes()throws Exception{
        var candidates=new LinkedHashMap<SectionPos,BlockPos>();long changedCells=0,changedShip=0;var shipBox=savedRecording.config().boxFor(SHIP);
        for(var entry:savedInside.sections().long2ObjectEntrySet()){
            var at=BlockPos.of(entry.getLongKey());var outside=savedOutside.sections().get(entry.getLongKey());var section=SectionPos.of(at.getX(),at.getY(),at.getZ());
            for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++){
                var state=entry.getValue().get(x,y,z);if(state==empty||state==outside.get(x,y,z))continue;changedCells++;
                var pos=new BlockPos(at.getX()*16+x,at.getY()*16+y,at.getZ()*16+z);if(shipBox.contains(new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ())))changedShip++;
                candidates.putIfAbsent(section,pos);
            }
        }
        for(var order:BuildingUpdateOrder.values()){
            var keys=new ArrayList<>(candidates.keySet());keys.sort((a,b)->order.compare(a,b,105,109,6));
            for(int i=0;i<Math.min(4,keys.size());i++){var near=keys.get(i);var far=keys.get(keys.size()-1-i);orderProbes.put(near,candidates.get(near));orderProbes.put(far,candidates.get(far));}
        }
        int ships=0;for(var e:candidates.entrySet())if(shipBox.contains(new BuildingScene.Pos(e.getValue().getX(),e.getValue().getY(),e.getValue().getZ()))){orderProbes.put(e.getKey(),e.getValue());if(++ships==4)break;}
        OuterGodLightProbeSmoke.select(candidates.keySet());
        OuterGodRuntimeLightSmoke.select(candidates.keySet());
        Files.writeString(report().resolve("changed-coverage.json"),JSON.toJson(Map.of("changedCells",changedCells,"changedShipCells",changedShip,"changedSections",candidates.size(),"sampledSections",orderProbes.size(),"sampleIntervalMillis",200)));
    }
    private static void beginOrderProbes(){
        probeBefore.clear();probeRows.clear();probeTargets.clear();var mc=Minecraft.getInstance();
        for(var e:orderProbes.entrySet()){
            var section=e.getKey();var pos=e.getValue();var value=expected.get(BlockPos.asLong(section.x(),section.y(),section.z())).get(pos.getX()&15,pos.getY()&15,pos.getZ()&15);
            probeTargets.put(section,value);probeBefore.put(section,SodiumMainWorld.section(section));
            var row=new LinkedHashMap<String,Object>();row.put("section",List.of(section.x(),section.y(),section.z()));row.put("position",List.of(pos.getX(),pos.getY(),pos.getZ()));row.put("initialAlreadyTarget",mc.level.getBlockState(pos)==value);row.put("dataMillis",null);row.put("meshSubmittedMillis",null);row.put("meshUploadedMillis",null);probeRows.put(section,row);
        }
    }
    private static void sampleOrderProbes(long now){
        var mc=Minecraft.getInstance();double elapsed=(now-stageStart)/1e6;
        for(var e:orderProbes.entrySet()){
            var section=e.getKey();var row=probeRows.get(section);if(row==null)continue;var current=SodiumMainWorld.section(section);var previous=probeBefore.get(section);
            if(row.get("dataMillis")==null&&mc.level.getBlockState(e.getValue())==probeTargets.get(section))row.put("dataMillis",elapsed);
            if(row.get("meshSubmittedMillis")==null&&current.present()&&current.submitted()>previous.submitted())row.put("meshSubmittedMillis",elapsed);
            if(row.get("meshUploadedMillis")==null&&current.present()&&current.uploaded()>previous.uploaded())row.put("meshUploadedMillis",elapsed);
            row.put("rank",com.reality.neoforge.client.refresh.ClientBuildingSchedule.rank(section));row.put("visible",SodiumMainWorld.visibility(section).visible());
        }
    }
    private static void afterVerification(){
        // The full previous geometry check/export is intentionally outside both switch
        // windows. Render the verification frame before starting the next real switch.
        renderedAfterVerification=0;awaitingSwitch=true;
    }
    private static boolean reverseDuringPropagation(Minecraft mc) throws Exception {
        if (firstData != 0) throw new AssertionError("Rapid switch did not interrupt ongoing placement and light");
        long changed = ClientBuildingCache.applyDiagnostics().changed() - beforeChanged;
        if (changed < 300_000 || !serverPrepared) return false;
        var dispatcher=com.reality.neoforge.client.render.block.SpatialBuildingLight.class;
        int solving=((List<?>)field(dispatcher,"active")).size();
        int preparing=field(dispatcher,"earlyJob")==null?0:1;
        int inFlight=solving+preparing;
        if (inFlight == 0) return false;
        Files.writeString(report().resolve("rapid-reverse.json"), JSON.toJson(Map.of(
            "changedCellsBeforeReturn", changed, "inFlightLightRegions", inFlight,
            "liveSolveRegions",solving,"pendingPresetRegions",preparing,
            "switchElapsedMs", (System.nanoTime() - stageStart) / 1e6,
            "cameraMotion", Boolean.getBoolean("reality.outerGodMotion"))));
        BuildingFlowTrace.stop();
        next(mc);
        return true;
    }
    private static void next(Minecraft mc){
        com.reality.neoforge.client.render.block.SpatialBuildingLight.resetMetrics();
        com.reality.neoforge.client.render.block.SpatialLightOracleSmoke.start();
        spatialAtVisible=null;
        if(switchCycle())selectSavedExpectation(trial<0?savedInside:savedOutside);
        trial++;if(multiCards())beginOrderProbes();
        if(OuterGodVisibleFrameSmoke.enabled())OuterGodVisibleFrameSmoke.begin();
        stageStart=System.nanoTime();queuedAt=committedAt=savedAt=0;serverDone=false;firstData=firstFrame=stableSince=0;frameMax=frameCount=0;frameTotal=0;
        verificationNanos=0;
        RenderPressureTelemetry.phase("SWITCH",trial,BuildingBulkSection.SEND_PER_TICK);
        if(switchCycle()&&multiCards())OuterGodBlockBakeSmoke.switchTo(trial==0,savedRecording,CARD,SHIP,report());
        if(switchCycle()&&multiCards())com.reality.neoforge.client.render.block.SkyLightPakTrial.select(mc.level,report(),trial);
        if (StructureFirstLight.ENABLED) StructureFirstLight.begin(mc.level);
        BuildingLightCadenceTrial.begin();
        BuildingFlowTrace.start();
        clientStoredAt=0;storageAtData=null;
        beforeBytes=ClientBuildingCache.diagnostics().receivedBytes();beforeChanged=ClientBuildingCache.applyDiagnostics().changed();beforeSection=ClientBuildingCache.sectionApplyDiagnostics().sections();
        stagesBefore=com.reality.common.diagnostics.PipelineMetrics.snapshot();stagesAtVisible=null;airBefore=ClientBuildingCache.airDiagnostics();
        mc.getSingleplayerServer().execute(()->{try{
            var p=actor();
            if(Boolean.getBoolean("reality.outerGodMotion"))p.teleportTo(p.serverLevel(),105,109,6,Set.of(),180,-3);
            bulkBefore=BuildingCacheServer.bulkDiagnostics(p);
            if(trial==0)for(var pos:witnesses.keySet())originals.put(pos,p.serverLevel().getBlockState(pos));
            if(trial==0&&!switchOnly()){
                queuedAt=System.nanoTime();
                Class.forName("com.moulberry.axiom.packets.AxiomServerboundSetBuffer")
                    .getMethod("applyBlockBufferServer",bufferType,ServerLevel.class,Class.forName("com.moulberry.axiom.render.regions.ChunkedBooleanRegion"),ServerPlayer.class)
                    .invoke(null,buffer,p.serverLevel(),null,p);
                if(!BuildingExternalEdits.busy(SCENE))throw new AssertionError("Axiom did not enter the building-card queue");
            }else{queuedAt=System.nanoTime();if(multiCards())setRuntimeSelection(p,wantsModel());else act(p,"preview",targetCard());}
        }catch(Throwable t){failure=t;}});
    }
    @SubscribeEvent public static void frame(RenderLevelStageEvent e){
        if(!enabled()||finished||visualAudit||!setup||e.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL)return;
        if(awaitingSwitch)renderedAfterVerification++;
        try{
            if(Boolean.getBoolean("reality.outerGodMotion")&&System.nanoTime()-lastCameraSample>1_000_000_000L){
                lastCameraSample=System.nanoTime();var mc=Minecraft.getInstance();var eye=e.getCamera().getPosition();
                var pos=BlockPos.containing(eye);var state=mc.level.getBlockState(pos);
                cameraSamples.add(System.currentTimeMillis()+","+trial+","+eye.x+","+eye.y+","+eye.z+","
                        +net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock())+","+state.isSolidRender(mc.level,pos));
            }
            // Keep the first switching frame: resetting the clock in next() would hide its stall.
            long now=System.nanoTime();if(lastFrame!=0){long dt=now-lastFrame;frameMax=Math.max(frameMax,dt);frameTotal+=dt/1e6;frameCount++;
                if(telemetryEnabled()){
                    if(frameSamples.size()>=300000)throw new AssertionError("Frame telemetry capacity reached");
                    frameSamples.add(System.currentTimeMillis()+","+(!prepared?"LOAD":trial<0?"WARMUP":firstData==0?"SWITCH":"BACKGROUND")+","+trial+","+Minecraft.getInstance().isWindowActive()+","+(dt/1e6));
                }
            }if(OuterGodVisibleFrameSmoke.enabled()&&trial>=0&&firstFrame==0)
                OuterGodVisibleFrameSmoke.frame(e,now,lastFrame,stageStart);
            lastFrame=now;
            if(!prepared||trial<0)return;
            if(firstData==0||firstFrame!=0||!serverDone)return;
            if (StructureFirstLight.ENABLED && StructureFirstLight.pending()) return;
            var refresh=BlockVisualRefreshService.getInstance();var load=SodiumMainWorld.sample();
            if(dataOnly())return;
            if(!load.available())throw new AssertionError("Actual Sodium visibility unavailable; cannot certify a displayed frame");
            frameWait="cache="+ClientBuildingCache.presentationPending()+" owners="+refresh.applicationDiagnostics().owners()+" load="+load+" rfLight="+NativeVisualLighting.hasPending()+" nativeLight="+Minecraft.getInstance().level.getLightEngine().hasLightWork();
            if(ClientBuildingCache.presentationPending()||refresh.applicationDiagnostics().owners()!=0||load.busy()!=0||load.queued()!=0||load.uploads()!=0||NativeVisualLighting.hasPending()
                    ||Minecraft.getInstance().level.getLightEngine().hasLightWork())return;
            // Hidden old meshes as well as first builds can be deferred by Sodium.
            // Record them separately; never flush queues to make this probe pass.
            for(var queued:(Set<SectionPos>)field(refresh,"queuedPositions")){
                var visibility=SodiumMainWorld.visibility(queued);
                if(!visibility.available())throw new AssertionError("Visibility bridge lost during frame verification");
                if(visibility.visible()&&e.getFrustum().isVisible(new AABB(queued.minBlockX(),queued.minBlockY(),queued.minBlockZ(),queued.minBlockX()+16,queued.minBlockY()+16,queued.minBlockZ()+16))){
                    var level=Minecraft.getInstance().level;var chunk=level.getChunkSource().getChunk(queued.x(),queued.z(),false);
                    int index=level.getSectionIndexFromSectionY(queued.y());
                    frameWait="queuedVisible="+queued+" state="+SodiumMainWorld.section(queued)+" frustum="+e.getFrustum().isVisible(new AABB(queued.minBlockX(),queued.minBlockY(),queued.minBlockZ(),queued.minBlockX()+16,queued.minBlockY()+16,queued.minBlockZ()+16))+" empty="+(chunk!=null&&index>=0&&index<chunk.getSections().length&&chunk.getSection(index).hasOnlyAir());
                    return;
                }
            }
            visibleBuilt=visiblePending=hiddenPending=0;hiddenSamples.clear();
            for(long packed:expected.keySet()){
                var p=BlockPos.of(packed);var s=SectionPos.of(p.getX(),p.getY(),p.getZ());
                var visibility=SodiumMainWorld.visibility(s);
                if(!visibility.available())throw new AssertionError("Visibility bridge lost during section verification");
                var state=SodiumMainWorld.section(s);
                boolean pending=!state.present()||!state.built()||state.busy()||state.uploaded()<state.submitted();
                // Sodium's traversal visibility also contains sections outside
                // the camera frustum. Either exclusion means no current pixels.
                if(!visibility.visible()||!e.getFrustum().isVisible(new AABB(p.getX()*16,p.getY()*16,p.getZ()*16,p.getX()*16+16,p.getY()*16+16,p.getZ()*16+16))){
                    if(state.present()&&pending){hiddenPending++;if(hiddenSamples.size()<16)hiddenSamples.add(s+" "+state+" frustum="+e.getFrustum().isVisible(new AABB(p.getX()*16,p.getY()*16,p.getZ()*16,p.getX()*16+16,p.getY()*16+16,p.getZ()*16+16)));}
                    continue;
                }
                if(state.built())visibleBuilt++;if(pending)visiblePending++;
            }
            frameWait="visibleBuilt="+visibleBuilt+" visiblePending="+visiblePending+" hiddenPending="+hiddenPending;
            if(visiblePending==0&&(!wantsModel()||visibleBuilt>0)){
                firstFrame=now-stageStart;
                if(OuterGodVisibleFrameSmoke.enabled())OuterGodVisibleFrameSmoke.finish(report(),trial);
                spatialAtVisible=com.reality.neoforge.client.render.block.SpatialBuildingLight.diagnostics();
                BuildingFlowTrace.point("VISIBLE_COMPLETE",trial,0,"",0);
                // Freeze phase counters before the later save wait and full block verification.
                stagesAtVisible=com.reality.common.diagnostics.PipelineMetrics.snapshot();
            }
        }catch(Throwable t){failure=t;}
    }
    private static void finishTrial(Minecraft mc)throws Exception{
        BuildingFlowTrace.stop();
        mc.getSingleplayerServer().submit(()->{for(var e:originals.entrySet())if(actor().serverLevel().getBlockState(e.getKey())!=e.getValue())sourceMismatch++;}).join();
        if(sourceMismatch!=0)throw new AssertionError("Paste leaked to original map witnesses: "+sourceMismatch);
        var row=new LinkedHashMap<String,Object>();row.put("trial",trial);row.put("operation",trial==0&&!switchOnly()?"axiom-paste":wantsModel()?"switch-to-model":"switch-away");row.put("dataOnly",dataOnly());
        if(multiCards())Files.writeString(report().resolve("order-probes-trial-"+trial+".json"),JSON.toJson(probeRows.values()));
        row.put("multiCardRuntime",multiCards());row.put("shipPriority",multiCards()?shipPriority():null);
        row.put("cardId",targetCard());row.put("savedCardRoundTrip",switchCycle());row.put("verificationMillis",verificationNanos/1e6);
        row.put("lightBatchDiagnostics",com.reality.neoforge.client.render.block.BuildingLightBatch.diagnostics());
        row.put("spatialBuildingLight",spatialAtVisible);
        row.put("lightCadence",BuildingLightCadenceTrial.mode());
        row.put("peakRefreshPerTick",BuildingLightCadenceTrial.refreshPeak());
        row.put("earlyPreset",com.reality.neoforge.client.render.block.SpatialBuildingLight.earlyMetrics());
        row.put("spatialOracle",com.reality.neoforge.client.render.block.SpatialLightOracleSmoke.diagnostics());
        row.put("blockPak",com.reality.neoforge.client.render.block.BlockLightPakTrial.metrics());
        row.put("skyPakReadMs",com.reality.neoforge.client.render.block.SkyLightPakTrial.readMillis());
        row.put("skyPakDecision",com.reality.neoforge.client.render.block.SkyLightPakTrial.decision());
        row.put("lightWorkDiagnostics",com.reality.neoforge.client.render.block.ClientLightScheduler.diagnostics());
        row.put("lightWorkflow",com.reality.neoforge.client.render.block.ClientLightScheduler.workflowDiagnostics());
        if (StructureFirstLight.ENABLED) {
            var phased = StructureFirstLight.diagnostics();
            if (phased.uniqueLayerPositions() == 0
                    || (StructureFirstLight.GROUPED ? phased.nativeHandoffs() <= 2 : phased.nativeHandoffs() != 2)
                    || StructureFirstLight.pending())
                throw new AssertionError("Incomplete structure-first lighting: " + phased);
            row.put("structureFirstLight", phased);
            if(!lightBeforeRelease.isEmpty()){
                int samples=0,blockChanges=0,skyChanges=0;
                for(var probe:lightBeforeRelease.entrySet()){
                    var settled=observeLight(mc.level,probe.getKey());
                    if(settled==null)continue;
                    for(int i=0;i<settled.length;i++){
                        int delta=settled[i]^probe.getValue()[i];
                        if((delta&15)!=0)blockChanges++;
                        if((delta&240)!=0)skyChanges++;
                    }
                    samples+=settled.length;
                }
                row.put("beforeLightComparedToSettled",Map.of("sampledCells",samples,"blockChanges",blockChanges,"skyChanges",skyChanges));
                lightBeforeRelease.clear();
            }
        }
        if (com.reality.neoforge.client.render.block.ParallelLightPulls.ENABLED)
            row.put("parallelNativePulls",com.reality.neoforge.client.render.block.ParallelLightPulls.diagnostics());
        row.put("presentationWorkflow",BlockVisualRefreshService.getInstance().workflowDiagnostics());
        row.put("refreshSectionsPerTick",com.reality.neoforge.client.refresh.ClientRenderConfig.sections());
        row.put("placementLimit","sections-per-client-tick");
        row.put("runtimeLightCaptureWithoutTimeLimit",OuterGodRuntimeLightSmoke.ENABLED && OuterGodRuntimeLightSmoke.UNTIMED_CAPTURE);
        row.put("uncappedNativeBuildingWave",com.reality.neoforge.client.render.block.ClientLightScheduler.uncapped());
        row.put("refreshDispatchTimeLimited",false);
        row.put("visualLightRepairTimeLimited",false);
        row.put("refreshSchedule",BlockVisualRefreshService.getInstance().scheduleDiagnostics());
        row.put("refreshDispatch",BlockVisualRefreshService.getInstance().dispatchDiagnostics());
        if(BuildingTransferTuning.buildingWorkflow()){
            if(com.reality.neoforge.client.render.block.ClientLightScheduler.workflowDiagnostics().waves()==0
                    ||BlockVisualRefreshService.getInstance().workflowDiagnostics().lightPublicationsCaptured()==0
                    ||BlockVisualRefreshService.getInstance().dispatchDiagnostics().sections()==0)
                throw new AssertionError("Requested building workflow did not reach native light publication and mesh handoff: "+row.get("lightWorkflow")+" / "+row.get("presentationWorkflow"));
        }
        row.put("cameraMotion",Boolean.getBoolean("reality.outerGodMotion"));
        row.put("buildingUpdateOrder",com.reality.neoforge.client.refresh.ClientRenderConfig.buildingOrder().name());
        row.put("buildingSchedulingActive",com.reality.neoforge.client.refresh.ClientBuildingSchedule.active());
        row.put("framerateLimit",mc.options.framerateLimit().get());
        row.put("vsync",mc.options.enableVsync().get());
        row.put("motionMode",System.getProperty("reality.outerGodMotionMode","collision"));
        row.put("framebufferWidth",mc.getWindow().getWidth());row.put("framebufferHeight",mc.getWindow().getHeight());
        row.put("continuationPasses",ClientBuildingCache.continuationPasses());
        row.put("verifiedModelCells",expectedCount);row.put("originalWitnesses",originals.size());row.put("originalWitnessMismatches",sourceMismatch);
        row.put("queueDelayMillis",(queuedAt-stageStart)/1e6);row.put("serverCommitMillis",(committedAt-stageStart)/1e6);row.put("diskSavedMillis",(savedAt-stageStart)/1e6);row.put("dataMillis",firstData/1e6);row.put("presentedMillis",dataOnly()?null:firstFrame/1e6);row.put("remainingBackgroundDownloads",ClientBuildingCache.diagnostics().pendingDownloads());
        if(!dataOnly()){row.put("frameMeanMillis",frameCount==0?0:frameTotal/frameCount);row.put("frameMaxMillis",frameMax/1e6);row.put("frames",frameCount);row.put("visibleBuiltSections",visibleBuilt);row.put("visiblePendingSections",visiblePending);row.put("hiddenPendingSections",hiddenPending);row.put("hiddenPendingSamples",List.copyOf(hiddenSamples));row.put("nativeLightWork",mc.level.getLightEngine().hasLightWork());}
        row.put("downloadBytes",ClientBuildingCache.diagnostics().receivedBytes()-beforeBytes);row.put("cacheChangedCells",ClientBuildingCache.applyDiagnostics().changed()-beforeChanged);row.put("wholeSectionsApplied",ClientBuildingCache.sectionApplyDiagnostics().sections()-beforeSection);
        if(bulkCurrent!=null&&bulkBefore!=null){var delta=JSON.toJsonTree(bulkCurrent).getAsJsonObject();var prior=JSON.toJsonTree(bulkBefore).getAsJsonObject();for(var key:List.copyOf(delta.keySet()))delta.addProperty(key,delta.get(key).getAsLong()-prior.get(key).getAsLong());row.put("serverBulk",delta);}
        row.put("bulkSendPerTick",BuildingBulkSection.SEND_PER_TICK);
        row.put("tuningProfile",BuildingTransferTuning.profile());
        row.put("applySectionsPerTick",ClientBuildingCache.applySectionsPerTick());
        row.put("clientCacheMemory",ClientBuildingCache.memoryDiagnostics());
        row.put("clientIndex",ClientBuildingCache.indexDiagnostics());
        row.put("clientSkySources",ClientBuildingCache.skySourceDiagnostics());
        row.put("clientProgress",ClientBuildingCache.progressDiagnostics());
        row.put("fastAirRefreshNotifications",BlockVisualRefreshService.getInstance().fastAirNotifications());
        row.put("storageAtDataEndpoint",storageAtData);row.put("storageAtFinish",ClientBuildingCache.storageDiagnostics());row.put("clientCacheStoredMillis",clientStoredAt/1e6);
        var airAfter=ClientBuildingCache.airDiagnostics();row.put("clientAir",new ClientBuildingCache.AirDiagnostics(airAfter.batches()-airBefore.batches(),airAfter.unchanged()-airBefore.unchanged(),airAfter.ownershipOnly()-airBefore.ownershipOnly(),airAfter.cleared()-airBefore.cleared(),airAfter.completedBeforeQueue()-airBefore.completedBeforeQueue()));
        row.put("stagesBefore",stagesBefore);row.put("stagesAfter",com.reality.common.diagnostics.PipelineMetrics.snapshot());
        if(stagesAtVisible!=null)row.put("stagesAtVisible",stagesAtVisible);
        if(trial==2&&dataOnly())row.put("repeatedHashProbe",probeRepeatedHashes());
        results.add(row);RealityMod.LOGGER.info("OUTER_GOD_RESULT {}",JSON.toJson(row));writeResults();
        if(!dataOnly())Screenshot.grab(report().toFile(),"trial-"+trial+".png",mc.getMainRenderTarget(),m->{});
    }
    private static void finishTelemetry(boolean passed)throws Exception{
        if(!cameraSamples.isEmpty())Files.writeString(report().resolve("camera.csv"),
                "epoch_ms,trial,x,y,z,block,solid\n"+String.join("\n",cameraSamples)+"\n");
        if(!telemetryEnabled())return;
        Files.writeString(report().resolve("frames.csv"),"epoch_ms,phase,trial,focused,frame_ms\n"+String.join("\n",frameSamples)+"\n");
        RenderPressureTelemetry.close(passed);
    }
    private static void moveWithCollisions(Minecraft mc,net.minecraft.world.phys.Vec3 target){
        var step=target.subtract(mc.player.position());double length=step.length();
        if(length>.75)step=step.scale(.75/length);
        mc.player.move(net.minecraft.world.entity.MoverType.SELF,step);
        mc.player.setDeltaMovement(0,0,0);
    }
    /** After the timed run, inspect one close route with real collision, then
     * compare a stationary view before/after native renderer reload. Screenshots
     * and full reload are deliberately outside the performance window. */
    private static void runVisualAudit(Minecraft mc)throws Exception{
        int t=++visualAuditTicks;
        if(t<100&&!switchCycle()){
            double seconds=t/20d;
            moveWithCollisions(mc,new net.minecraft.world.phys.Vec3(105+48*Math.sin(seconds*.32),109+8*Math.sin(seconds*.21),6+24*Math.sin(seconds*.43)));
            mc.player.setYRot((float)(180+100*Math.sin(seconds*.36)));mc.player.setXRot(-3);
        }
        if(t==120){
            var eye=mc.player.getEyePosition();var pos=BlockPos.containing(eye);var state=mc.level.getBlockState(pos);
            Files.writeString(report().resolve("visual-audit.json"),JSON.toJson(Map.of("x",eye.x,"y",eye.y,"z",eye.z,
                    "eyeBlock",state.toString(),"insideSolid",state.isSolidRender(mc.level,pos),"motion","native collision","performanceExcluded",true)));
            if(state.isSolidRender(mc.level,pos))throw new AssertionError("Visual audit camera inside solid block");
            Screenshot.grab(report().toFile(),"audit-before-reload.png",mc.getMainRenderTarget(),m->{});
        }
        if(t==125)mc.levelRenderer.allChanged();
        if(t>=200){
            var load=SodiumMainWorld.sample();
            if(load.available()&&load.busy()==0&&load.queued()==0&&load.uploads()==0&&!mc.level.getLightEngine().hasLightWork()
                    && readyForShutdown(mc)){
                Screenshot.grab(report().toFile(),"audit-after-reload.png",mc.getMainRenderTarget(),m->{});
                RealityMod.LOGGER.info("OUTER_GOD_VISUAL_AUDIT_READY collision=true screenshots require visual review");complete(mc);
            }
        }
        if(t>1200)throw new AssertionError("Visual reload audit did not settle in 60 seconds");
    }
    /** Only after measurement: keep the integrated server ticking until generation
     * references drain. Immediate stop can spin in native scheduleUnload with a
     * completed save future but a still-held generation reference. */
    private static boolean readyForShutdown(Minecraft mc)throws Exception {
        if(shutdownReadiness==null){
            shutdownReadiness=mc.getSingleplayerServer().submit(()->{
                int pending=0;
                for(var level:mc.getSingleplayerServer().getAllLevels()){
                    var map=level.getChunkSource().chunkMap;
                    for(String name:List.of("updatingChunkMap","pendingUnloads")){
                        try {
                            for(var value:((Map<?,?>)field(map,name)).values()){
                                var holder=(net.minecraft.server.level.ChunkHolder)value;
                                if(!holder.isReadyForSaving())pending++;
                            }
                        }catch(Exception e){throw new CompletionException(e);}
                    }
                }
                return pending;
            });
            return false;
        }
        if(!shutdownReadiness.isDone())return false;
        int pending=shutdownReadiness.join();shutdownReadiness=null;
        if(pending!=0){shutdownQuietSince=0;return false;}
        long now=System.nanoTime();if(shutdownQuietSince==0)shutdownQuietSince=now;
        return now-shutdownQuietSince>=1_000_000_000L;
    }
    private static void complete(Minecraft mc){
        com.reality.neoforge.client.buildingcache.ClientSectionLightInputsSmoke.verify(mc.level,mc.player.blockPosition());
        finished=true;RealityMod.LOGGER.info("OUTER_GOD_PASS trials={} dataOnly={} originalWitnessMismatches={}",results.size(),dataOnly(),sourceMismatch);mc.stop();
    }
    /** End-of-run client packet probe, confined to this isolated fixture. Synthetic
     * sequences are used only after the final switch; no later trial consumes them. */
    @SuppressWarnings("unchecked") private static Map<String,Object> probeRepeatedHashes()throws Exception{
        var applied=(Map<Object,String>)field(ClientBuildingCache.class,"appliedHashes");
        var session=(UUID)field(ClientBuildingCache.class,"session");var scope=(String)field(ClientBuildingCache.class,"scope");
        long sequence=((Number)field(ClientBuildingCache.class,"seenUseSequence")).longValue();
        int pending=ClientBuildingCache.diagnostics().pendingUses();long before=ClientBuildingCache.indexDiagnostics().repeatedBeforeQueue();
        long cells=ClientBuildingCache.applyDiagnostics().cells();int sent=0;
        for(var entry:List.copyOf(applied.entrySet())){
            var key=entry.getKey();var dimension=key.getClass().getDeclaredMethod("dimension");var position=key.getClass().getDeclaredMethod("pos");
            dimension.setAccessible(true);position.setAccessible(true);
            var dim=(net.minecraft.resources.ResourceLocation)dimension.invoke(key);
            if(!dim.equals(Minecraft.getInstance().level.dimension().location()))continue;
            ClientBuildingCache.receive(new com.reality.neoforge.network.creator.BuildingCachePayload(
                    com.reality.neoforge.network.creator.BuildingCachePayload.USE,session,scope,++sequence,dim,(long)position.invoke(key),entry.getValue(),"",new byte[0]));
            if(++sent==64)break;
        }
        long skipped=ClientBuildingCache.indexDiagnostics().repeatedBeforeQueue()-before;
        if(sent!=64||skipped!=sent||pending!=ClientBuildingCache.diagnostics().pendingUses()||cells!=ClientBuildingCache.applyDiagnostics().cells())
            throw new AssertionError("Repeated cached targets consumed application work: "+sent+"/"+skipped);
        RealityMod.LOGGER.info("OUTER_GOD_REPEAT_PASS sent={} skippedBeforeQueue={} no application work",sent,skipped);
        return Map.of("sent",sent,"skippedBeforeQueue",skipped,"pendingUsesAdded",0,"appliedCellsAdded",0);
    }
    @SuppressWarnings("unchecked") private static void diagnoseHead(ServerPlayer p,Object session)throws Exception{
        var view=((Map<?,?>)field(BuildingSceneService.class,"views")).get(p.getUUID());if(view==null||session==null)return;
        var queue=(BuildingPendingSet)field(view,"pending");var keyMethod=BuildingCacheServer.class.getDeclaredMethod("planKey",List.class);keyMethod.setAccessible(true);
        var plans=(Map<?,?>)field(BuildingCacheServer.class,"plans");var known=(Set<String>)field(session,"known");var rows=new ArrayList<String>();
        // Read only a bounded descriptor prefix; do not enumerate block positions.
        var head=((Map<SectionPos,?>)field(queue,"slices")).keySet().stream().limit(4).toList();
        for(var section:head){
            var sources=BuildingSceneService.cacheLayers(p,section);if(sources.isEmpty()){rows.add(section+":no-layers");continue;}
            var plan=(com.reality.common.creator.building.cache.BuildingLayerCompiler.Compiled)plans.get(keyMethod.invoke(null,sources));
            if(plan==null){rows.add(section+":cold");continue;}
            var missing=queue.sectionMask(section);missing.andNot(plan.coverage());
            rows.add(section+":missing="+missing.cardinality()+",palette="+BuildingSceneService.cachePaletteSafe(p,plan.palette())+",native="+BuildingSceneService.cacheSectionSafe(p,section)+",known="+known.containsAll(plan.manifest().layers()));
        }
        RealityMod.LOGGER.info("OUTER_GOD_HEAD {}",rows);
    }
    private static void writeResults()throws Exception{Files.createDirectories(report());Files.writeString(report().resolve("results.json"),JSON.toJson(results));}
    private OuterGodBenchmarkSmoke(){}
}
