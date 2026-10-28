package com.reality.neoforge.client.peek;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.compat.sodium.SodiumPeekBackend;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Actual PeekRenderer integration, disposable CanvasQA only. Never included in release JAR. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class PeekSodiumWindowSmoke {
    private static final BlockPos ORIGIN=new BlockPos(0,256,0), SAMPLE=new BlockPos(6,262,10);
    private static boolean opened,done,setup,transitioning;
    private static volatile boolean reloadDone;
    private static volatile Throwable reloadFailure;
    private static int ticks,assertions,phase,phaseTicks;
    private static long start,settledUploads,closedUploads,workers;
    private static SodiumPeekBackend closedBackend;
    private static PeekMesh retainedMesh;
    private static net.minecraft.client.multiplayer.ClientLevel oldLevel;
    private static int complexIndex=-1;
    private static final net.minecraft.world.level.block.Block[] COMPLEX={Blocks.OAK_STAIRS,Blocks.OAK_FENCE,Blocks.OAK_LEAVES,Blocks.GLASS,
            Blocks.WHITE_STAINED_GLASS,Blocks.WATER,Blocks.CHEST,Blocks.PLAYER_HEAD,Blocks.RED_BED,Blocks.OAK_DOOR,Blocks.GLOWSTONE,Blocks.STONE};
    private static final boolean IRIS=Boolean.getBoolean("reality.sodiumPeekIrisSmoke");
    private static final boolean SHADERS=Boolean.getBoolean("reality.sodiumPeekIrisShaders");
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if(!Boolean.getBoolean("reality.sodiumPeekWindowSmoke")||done||transitioning)return;
        var mc=Minecraft.getInstance();
        try {
            require(mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals(Boolean.getBoolean("reality.sodiumComplexSmoke")?"run-sodium-peek-complex-smoke":SHADERS?"run-sodium-peek-iris-shader-smoke":IRIS?"run-sodium-peek-iris-smoke":"run-sodium-peek-smoke"),"disposable directory");
            if(start==0)start=System.nanoTime();
            if(System.nanoTime()-start>300_000_000_000L)throw new AssertionError("Window test timeout, phase="+phase+" status="+PeekRenderer.status());
            mc.options.pauseOnLostFocus=false;
            if(!opened&&mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen onboarding&&mc.getOverlay()==null)onboarding.onClose();
            if(!opened&&mc.screen instanceof TitleScreen&&mc.getOverlay()==null){opened=true;mc.createWorldOpenFlows().openWorld("CanvasQA",()->{throw new AssertionError("Missing fixture");});}
            if(phase==12){
                if(!(mc.screen instanceof TitleScreen)||mc.getOverlay()!=null||++phaseTicks<40)return;
                check(mc.level==null&&mc.player==null,"normal disconnect unloads world");
                check(nativeBackend()==null&&!terrain().hasCachedSections()&&member(null,"target")==null,"logout releases preview GPU resources and cache");
                check(!closedBackend.currentWorld()&&closedBackend.pendingCount()==0&&closedBackend.uploads()==closedUploads,"unload rejects owned late work");
                advance();ticks=0;
                mc.createWorldOpenFlows().openWorld("CanvasQA",()->{throw new AssertionError("Rejoin fixture failed");});return;
            }
            if(mc.level==null||mc.player==null)return;
            ticks++;if(ticks<80)return;
            if(!setup){setup=true;setup(mc);return;}
            mc.player.setYRot(phase==9||phase==10?180:phase==8?5:0);mc.player.setXRot(0);
            if(++phaseTicks<40)return;
            if(phaseTicks>600)throw new AssertionError("Phase did not finish: "+phase+" "+PeekRenderer.status());
            if(IRIS){irisTick(mc);return;}
            switch(phase) {
                case 0 -> {
                    if(!mc.level.getBlockState(SAMPLE).is(Blocks.STONE)||mc.player.getY()<250)return;
                    workers=workers();open(mc);advance();
                }
                case 1 -> {
                    if(!nativeReady())return;
                    check(PeekSession.visible(),"formal window visible");check(nativeBackend().draws()>0,"native terrain drawn by formal renderer");
                    verifyWorkAdmission();
                    check(mc.level.getBlockState(SAMPLE).is(Blocks.STONE),"alternate diamond view does not replace real stone");
                    shot(mc,"native");settledUploads=nativeBackend().uploads();advance();
                }
                case 2 -> {
                    check(nativeBackend().uploads()==settledUploads,"stationary native cache does not reupload");
                    check(nativeBackend().pendingCount()==0,"stationary queue empty");
                    PeekCaptureFollowupSmoke.run(ORIGIN,SAMPLE,nativeBackend().emptyModelData());
                    check(PeekSodiumCapture.capture(ORIGIN,new PeekSceneSnapshot(Map.of(),Map.of(SAMPLE,Blocks.FURNACE.defaultBlockState()),List.of(),Map.of()),nativeBackend().emptyModelData())==null,"unknown/static block entity selects legacy");
                    // Plain glass is cutout, not a sorted translucent pass in Minecraft.
                    change(mc,Blocks.WHITE_STAINED_GLASS.defaultBlockState());advance();
                }
                case 3 -> {
                    var mesh=mesh();if(mesh==null||mesh.nativeTerrain||!mc.level.getBlockState(SAMPLE).is(Blocks.WHITE_STAINED_GLASS))return;
                    check(PeekSession.visible(),"glass keeps formal window active via legacy");shot(mc,"legacy-fallback");
                    change(mc,Blocks.STONE.defaultBlockState());advance();
                }
                case 4 -> {
                    if(!nativeReady()||nativeBackend().pendingCount()!=0)return;
                    closedBackend=nativeBackend();
                    var capture=PeekSodiumCapture.capture(ORIGIN,PeekSceneSnapshot.capture(),closedBackend.emptyModelData());
                    if(!closedBackend.submit(capture.section(),capture.sources(),mc.player.getEyePosition()))return;
                    check(closedBackend.pendingCount()>0,"close with owned task still pending");closedUploads=closedBackend.uploads();
                    PeekSession.reset();check(closedBackend.pendingCount()==0,"close releases mailbox without waiting");advance();
                }
                case 5 -> {
                    check(!closedBackend.currentWorld()&&closedBackend.uploads()==closedUploads,"closed backend cannot accept late upload");
                    open(mc);advance();
                }
                case 6 -> {
                    if(!nativeReady())return;
                    check(nativeBackend()!=closedBackend,"reopen creates independent resources");shot(mc,"reopened");
                    mc.reloadResourcePacks().whenComplete((value,error)->{reloadFailure=error;reloadDone=true;});advance();
                }
                case 7 -> {
                    if(!reloadDone||mc.getOverlay()!=null||!nativeReady())return;
                    check(reloadFailure==null,"resource reload completed");
                    check(workers()==workers,"no extra Sodium executor threads");
                    check((long)member(terrain(),"bytes")<=PeekWarmup.VIEW_MAX_BYTES,"shared cache byte admission budget");
                    check(org.lwjgl.opengl.GL11.glGetError()==org.lwjgl.opengl.GL11.GL_NO_ERROR,"no OpenGL error");
                    closedBackend=nativeBackend();retainedMesh=mesh();settledUploads=closedBackend.uploads();
                    move(mc,7.5,262,-18.5);advance();
                }
                case 8 -> {
                    if(mc.player.getZ()>-17||!nativeReady())return;
                    check(nativeBackend()==closedBackend&&mesh()==retainedMesh,"camera section crossing and rotation reuse resident geometry");
                    check(nativeBackend().uploads()==settledUploads,"camera-only movement does not reupload");
                    shot(mc,"moved");advance();
                }
                case 9 -> {
                    // Start cold while already facing away, avoiding one interpolated visible frame.
                    PeekRenderer.invalidate();advance();
                }
                case 10 -> {
                    if(mesh()==null||!mesh().nativeTerrain||nativeBackend()==null||nativeBackend().uploads()==0||nativeBackend().pendingCount()!=0)return;
                    check((long)member(null,"warmVisits")>0,"hidden warmup actually visits terrain");
                    check(nativeBackend().draws()==0&&(long)member(null,"renderedFrames")==0,"hidden warmup uploads without drawing the window");
                    retainedMesh=mesh();settledUploads=nativeBackend().uploads();advance();
                }
                case 11 -> {
                    if(!nativeReady())return;
                    check(mesh()==retainedMesh&&nativeBackend().uploads()==settledUploads,"turning back reuses warmed GPU geometry");
                    shot(mc,"warmed");closedBackend=nativeBackend();closedUploads=closedBackend.uploads();oldLevel=mc.level;
                    var capture=PeekSodiumCapture.capture(ORIGIN,PeekSceneSnapshot.capture(),closedBackend.emptyModelData());
                    if(!closedBackend.submit(capture.section(),capture.sources(),mc.player.getEyePosition()))return;
                    check(closedBackend.pendingCount()>0,"world unload with owned work pending");
                    // Use the same logout sequence as PauseScreen, without calling preview reset ourselves.
                    advance();transitioning=true;
                    try{mc.level.disconnect();mc.disconnect();mc.setScreen(new TitleScreen());}finally{transitioning=false;}
                }
                case 13 -> {
                    check(mc.level!=oldLevel,"rejoin has a new client world identity");
                    move(mc,8.5,262,-8.5);open(mc);advance();
                }
                case 14 -> {
                    if(!nativeReady())return;
                    check(nativeBackend()!=closedBackend&&nativeBackend().currentWorld(),"rejoin owns fresh backend");
                    check(workers()==workers,"rejoin does not retain extra Sodium workers");
                    check(mc.level.getBlockState(SAMPLE).is(Blocks.STONE),"rejoin preserves real world state");
                    check(org.lwjgl.opengl.GL11.glGetError()==org.lwjgl.opengl.GL11.GL_NO_ERROR,"lifecycle has no OpenGL error");
                    shot(mc,"rejoined");
                    RealityMod.LOGGER.info("SODIUM_PEEK_WINDOW_PASS assertions={} native_window=true opaque_legacy_transition=true close_inflight=true reopen=true resource_reload=true moving_camera=true hidden_warmup=true unload_rejoin=true workers={} {}",assertions,workers,PeekRenderer.status());
                    advance();
                }
                case 15 -> {
                    if(complexIndex<0){complexIndex=0;change(mc,COMPLEX[complexIndex].defaultBlockState());phaseTicks=0;return;}
                    if(mc.level.getBlockState(SAMPLE).getBlock()!=COMPLEX[complexIndex]||nativeBackend()==null||nativeBackend().pendingCount()!=0)return;
                    var part=mesh();if(part==null||((Set<?>)member(terrain(),"dirty")).contains(ORIGIN))return;
                    boolean expectedNative=PeekSodiumCapture.capture(ORIGIN,PeekSceneSnapshot.capture(),nativeBackend().emptyModelData())!=null;
                    if(part.nativeTerrain!=expectedNative)return;
                    check(PeekSession.visible(),"complex view remains active: "+COMPLEX[complexIndex]);
                    check(org.lwjgl.opengl.GL11.glGetError()==0,"complex view GL state: "+COMPLEX[complexIndex]);
                    if(complexIndex==6||complexIndex==8||complexIndex==4)shot(mc,"complex-"+complexIndex);
                    RealityMod.LOGGER.info("SODIUM_PEEK_COMPLEX_SAMPLE block={} native={}",COMPLEX[complexIndex],expectedNative);
                    if(++complexIndex==COMPLEX.length){
                        RealityMod.LOGGER.info("SODIUM_PEEK_COMPLEX_PASS samples={} assertions={}",COMPLEX.length,assertions);
                        if(Boolean.getBoolean("reality.sodiumComplexSmoke"))advance();else finish(mc);
                    }else{change(mc,COMPLEX[complexIndex].defaultBlockState());phaseTicks=0;}
                }
                case 16 -> {if(PeekComplexSmoke.tick(mc))finish(mc);}
                default -> throw new AssertionError("Unexpected phase");
            }
        }catch(Throwable failure){RealityMod.LOGGER.error("SODIUM_PEEK_WINDOW_FAIL phase="+phase,failure);finish(mc);}
    }
    private static void irisTick(Minecraft mc)throws Exception{
        switch(phase){
            case 0 -> {
                if(!mc.level.getBlockState(SAMPLE).is(Blocks.STONE)||mc.player.getY()<250)return;
                check(net.neoforged.fml.ModList.get().isLoaded("iris"),"actual Iris loaded");
                check(SodiumPeekBackend.enabled(),"audited Iris version admits independent native backend");
                var pack=(Optional<?>)Class.forName("net.irisshaders.iris.Iris").getMethod("getCurrentPack").invoke(null);
                check(SHADERS?pack.isPresent()&&PeekIrisPipeline.enabled():pack.isEmpty()&&!PeekIrisPipeline.enabled(),"Iris test has the requested shader state");
                open(mc);advance();
            }
            case 1 -> {
                if(!nativeReady())return;
                check(mesh().nativeTerrain&&nativeBackend()!=null,"Iris uses independent native terrain backend");
                verifyWorkAdmission();
                check(mc.level.getBlockState(SAMPLE).is(Blocks.STONE),"Iris fallback preserves actual world");
                shot(mc,"iris-legacy");retainedMesh=mesh();move(mc,7.5,262,-18.5);advance();
            }
            case 2 -> {
                if(mc.player.getZ()>-17)return;
                check(PeekSession.visible()&&mesh()==retainedMesh,"Iris fallback survives camera section crossing");
                shot(mc,"iris-moved");mc.reloadResourcePacks().whenComplete((value,error)->{reloadFailure=error;reloadDone=true;});advance();
            }
            case 3 -> {
                if(!reloadDone||mc.getOverlay()!=null||!nativeReady())return;
                check(reloadFailure==null&&PeekSession.visible(),"Iris fallback recovers from resource reload");
                check(nativeBackend()!=null&&mesh().nativeTerrain,"reload reconnects native Iris resources");
                shot(mc,"iris-reloaded");
                check(org.lwjgl.opengl.GL11.glGetError()==org.lwjgl.opengl.GL11.GL_NO_ERROR,"Iris fallback has no OpenGL error");
                if(SHADERS){
                    var field=PeekIrisPipeline.class.getDeclaredField("shadowFrames");field.setAccessible(true);
                    check(field.getLong(null)>0,"independent shader shadows actually rendered");
                }
                RealityMod.LOGGER.info("SODIUM_PEEK_IRIS_PASS assertions={} shader_pack={} native=true movement=true resource_reload=true {}",assertions,SHADERS,PeekRenderer.status());finish(mc);
            }
            default -> throw new AssertionError("Unexpected Iris phase");
        }
    }
    private static void verifyWorkAdmission(){
        var backend=nativeBackend();var work=backend.workDiagnostics();
        check(work.estimationCalls()>0&&work.estimationCalls()>=backend.uploads(),"actual native task estimation precedes completed uploads");
        check(work.meshSizeUpdates()==backend.uploads(),"every uploaded owned section retains its actual mesh size");
        check(work.admissionLimit()>=1&&work.admissionLimit()<=2,"adaptive admission retains progress and hard capacity");
        var load=com.reality.neoforge.compat.sodium.SodiumMainWorld.sample();
        check(load.available()&&load.workers()>0&&load.busy()>=0&&load.busy()<=load.workers(),"actual shared-worker busy observation");
        // A legitimately tiny/empty native task may predict zero. Record positive estimates
        // rather than redefining Sodium's estimator contract with a universal >0 assertion.
        RealityMod.LOGGER.info("SODIUM_PEEK_ESTIMATION_PASS calls={} positive_duration={} last_task_ns={} last_upload_ns={} owned_size_updates={} admission={} load={}",
                work.estimationCalls(),work.positiveDurationEstimates(),work.lastEstimatedTaskNanos(),work.lastEstimatedUploadNanos(),
                work.meshSizeUpdates(),work.admissionLimit(),load);
    }
    private static boolean legacyReady(){
        // Iris draws through drawIris, not the plain backend's drawCalls counter.
        return mesh()!=null&&!mesh().nativeTerrain
                &&((PeekRegionUpdates<?,?>)member(terrain(),"regions")).pending()==0
                &&(long)member(null,"renderedFrames")>0;
    }
    private static void setup(Minecraft mc){
        check(System.getProperty("reality.sodiumPeekPrototype")==null&&System.getProperty("reality.sodiumPeekWindow")==null,"no renderer enable overrides in default-launch test");
        check(SodiumPeekBackend.enabled(),"audited Sodium peek backend enabled by default");
        RealityMod.LOGGER.info("SODIUM_PEEK_DEFAULT_PASS explicit_enable_properties=false enabled=true");
        mc.options.hideGui=true;mc.options.bobView().set(false);mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
        mc.options.enableVsync().set(false);mc.options.framerateLimit().set(260);mc.options.renderDistance().set(4);
        var id=mc.player.getUUID();mc.getSingleplayerServer().execute(()->{
            var player=mc.getSingleplayerServer().getPlayerList().getPlayer(id);player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            var source=player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            // The complex phase places water/machines across x=16. Reset its full area and
            // sampled halo on reruns so leftover flowing water cannot force the baseline fallback.
            if(Boolean.getBoolean("reality.sodiumComplexSmoke"))
                player.server.getCommands().performPrefixedCommand(source,"fill -2 254 -2 33 273 17 minecraft:air");
            for(var command:List.of("gamerule doMobSpawning false","gamerule doDaylightCycle false","gamerule randomTickSpeed 0","time set noon","weather clear",
                    "tp @s 8.5 262 -8.5 0 0","fill 0 256 0 15 271 15 minecraft:air","fill 0 256 10 15 271 10 minecraft:stone"))
                player.server.getCommands().performPrefixedCommand(source,command);
            player.getAbilities().flying=true;player.onUpdateAbilities();
        });
    }
    private static void open(Minecraft mc){
        PeekSession.enabled=true;PeekSession.hand=false;PeekSession.demo=true;PeekSession.timepiece=false;
        PeekSession.dimension=mc.level.dimension().location().toString();PeekSession.normal=new Vec3(0,0,1);PeekSession.right=new Vec3(-1,0,0);
        PeekSession.center=new Vec3(8.5,mc.player.getEyeY(),-5.5);PeekRenderer.invalidate();
    }
    private static void change(Minecraft mc,net.minecraft.world.level.block.state.BlockState state){
        mc.getSingleplayerServer().execute(()->mc.getSingleplayerServer().overworld().setBlock(SAMPLE,state,3));
    }
    private static void move(Minecraft mc,double x,double y,double z){
        var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        server.execute(()->{var player=server.getPlayerList().getPlayer(id);player.teleportTo(x,y,z);player.getAbilities().flying=true;player.onUpdateAbilities();});
    }
    private static PeekTerrain terrain(){return (PeekTerrain)member(null,"terrain");}
    private static SodiumPeekBackend nativeBackend(){return (SodiumPeekBackend)member(terrain(),"nativeTerrain");}
    @SuppressWarnings("unchecked") private static PeekMesh mesh(){return ((Map<BlockPos,PeekMesh>)member(terrain(),"cache")).get(ORIGIN);}
    private static boolean nativeReady(){var mesh=mesh();return mesh!=null&&mesh.nativeTerrain&&nativeBackend()!=null&&nativeBackend().uploads()>0&&nativeBackend().draws()>0;}
    private static Object member(Object object,String name){try{var field=(object==null?PeekRenderer.class:PeekTerrain.class).getDeclaredField(name);field.setAccessible(true);return field.get(object);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static void shot(Minecraft mc,String name)throws Exception{
        var target=(com.mojang.blaze3d.pipeline.RenderTarget)member(null,"target");check(target!=null,"formal scene framebuffer exists");
        try(var image=Screenshot.takeScreenshot(target)){
            int distinct=0;int first=image.getPixelRGBA(image.getWidth()/2,image.getHeight()/2);
            for(int y=image.getHeight()*4/10;y<image.getHeight()*6/10;y++)for(int x=image.getWidth()*4/10;x<image.getWidth()*6/10;x++)if(image.getPixelRGBA(x,y)!=first)distinct++;
            check(distinct>100,"window contains textured geometry");
        }
        var dir=mc.gameDirectory.toPath().resolve("screenshots");java.nio.file.Files.createDirectories(dir);
        try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(dir.resolve("sodium-window-"+name+".png"));}
    }
    private static long workers(){return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&t.getName().startsWith("Chunk Render Task Executor #")).count();}
    private static void advance(){RealityMod.LOGGER.info("SODIUM_PEEK_WINDOW_PHASE {} {}",phase,PeekRenderer.status());phase++;phaseTicks=0;}
    private static void check(boolean valid,String reason){require(valid,reason);assertions++;}
    private static void require(boolean valid,String reason){if(!valid)throw new AssertionError(reason);}
    private static void finish(Minecraft mc){done=true;try{
        if(com.reality.common.diagnostics.PipelineMetrics.ENABLED){
            var rows=com.reality.common.diagnostics.PipelineMetrics.snapshot();
            java.nio.file.Files.writeString(mc.gameDirectory.toPath().resolve("peek-stages.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(rows));
            java.nio.file.Files.writeString(mc.gameDirectory.toPath().resolve("peek-gpu.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(SodiumPeekBackend.gpuMetrics()));
            for(var name:List.of("PEEK_CAPTURE","PEEK_CLONE","PEEK_WORKER_WAIT","PEEK_MODEL_BUILD","PEEK_UPLOAD","PEEK_DRAW"))
                if(rows.stream().noneMatch(row->row.stage().name().equals(name)&&row.calls()>0))throw new AssertionError("Missing stage: "+name);
            RealityMod.LOGGER.info("SODIUM_PEEK_METRICS_PASS stages={}",rows.size());
        }
        PeekSession.reset();
    }catch(Throwable failure){RealityMod.LOGGER.error("SODIUM_PEEK_WINDOW_FAIL metrics",failure);}finally{mc.stop();}}
}
