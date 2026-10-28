package com.reality.neoforge.client.peek;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.compat.sodium.SodiumPeekBackend;
import java.lang.management.ManagementFactory;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/** Bounded exploratory A/B. Same JVM, world, camera and loaded Sodium; only peek backend differs.
 * Two warmup trials followed by three alternating-order pairs. Never shipped. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class PeekSodiumComparisonSmoke {
    private static final boolean ENABLED=Boolean.getBoolean("reality.sodiumPeekCompare");
    private static final boolean FOLLOWUP=Boolean.getBoolean("reality.peekRenderFollowup");
    private static final boolean WORK_ALLOCATION=Boolean.getBoolean("reality.peekWorkAllocationCompare");
    private static final boolean[] NATIVE={false,true,false,true,true,false,false,true};
    private static final List<Map<String,Object>> rows=new ArrayList<>();
    private static final List<String> frames=new ArrayList<>();
    private static final List<Double> spans=new ArrayList<>();
    private static final java.lang.management.ThreadMXBean threads=ManagementFactory.getThreadMXBean();
    private static Set<BlockPos> selectedIdentity;
    private static boolean opened,setup,done;
    private static volatile boolean prepared;
    private static volatile Throwable preparationFailure;
    private static int ticks,trial=-1,stage,pendingPeak;
    private static long started,lastFrame,phaseStart,firstReady,settleUntil,mainCpu;
    private static String phase="";
    private static Map<Long,Long> workerCpu=Map.of();
    private static final String priorFlag=System.getProperty("reality.sodiumPeekWindow");
    private static final String priorEmptyPasses=System.getProperty("reality.peekEmptyLegacyPasses");
    private static final String priorWorkAllocation=System.getProperty("reality.automaticWorkAllocation");
    private static Object gpuBefore;
    private static List<com.reality.common.diagnostics.PipelineMetrics.Row> stagesBefore;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!ENABLED||done)return;
        var mc=Minecraft.getInstance();
        try{
            check(mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("run-sodium-peek-benchmark"),"isolated benchmark only");
            if(started==0)started=System.nanoTime();
            if(System.nanoTime()-started>300_000_000_000L)throw new AssertionError("Benchmark timeout "+trial+"/"+phase);
            mc.options.pauseOnLostFocus=false;
            if(!opened&&mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen onboarding&&mc.getOverlay()==null)onboarding.onClose();
            if(!opened&&mc.screen instanceof TitleScreen&&mc.getOverlay()==null){opened=true;mc.createWorldOpenFlows().openWorld("CanvasQA",()->{throw new AssertionError("Missing fixture");});}
            if(mc.level==null||mc.player==null)return;
            mc.player.setYRot(0);mc.player.setXRot(0);
            if(!setup){setup=true;prepare(mc);return;}
            if(preparationFailure!=null)throw new AssertionError("Fixture creation failed",preparationFailure);
            if(!prepared)return;
            if(++ticks<240)return; // Exclude world lighting, main-view meshing and initial resource work.
            if(trial<0){
                int count=0;
                for(var pos:BlockPos.betweenClosed(-32,224,16,31,287,79))if(mc.level.getBlockState(pos).is(Blocks.STONE))count++;
                check(count==32768,"all 64 fixture slices arrived: "+count);
                RealityMod.LOGGER.info("SODIUM_PEEK_COMPARE_FIXTURE slices=64 blocks={} vsync={} fpsLimit={} viewDistance={}",count,mc.options.enableVsync().get(),mc.options.framerateLimit().get(),mc.options.renderDistance().get());
                com.reality.neoforge.creator.render.RenderPressureTelemetry.open(mc,false);
                nextTrial(mc);
            }
        }catch(Throwable failure){fail(mc,failure);}
    }
    private static void prepare(Minecraft mc){
        mc.options.hideGui=true;mc.options.bobView().set(false);mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
        mc.options.enableVsync().set(false);mc.options.framerateLimit().set(260);mc.options.renderDistance().set(6);
        var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        server.execute(()->{try{
            var player=server.getPlayerList().getPlayer(id);player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            var source=player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            for(var command:List.of("gamerule doMobSpawning false","gamerule doDaylightCycle false","gamerule randomTickSpeed 0","time set noon","weather clear","tp @s 0.5 254 -8.5 0 0"))
                server.getCommands().performPrefixedCommand(source,command);
            player.getAbilities().flying=true;player.onUpdateAbilities();
            var level=player.serverLevel();
            for(var pos:BlockPos.betweenClosed(-32,224,16,31,287,79))
                level.setBlock(pos,((pos.getX()|pos.getY()|pos.getZ())&1)==0?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
            prepared=true;
        }catch(Throwable failure){preparationFailure=failure;}});
    }
    private static void nextTrial(Minecraft mc)throws Exception{
        PeekSession.reset();trial++;
        if(trial==NATIVE.length){save(mc);RealityMod.LOGGER.info("SODIUM_PEEK_COMPARE_PASS trials=8 warmups=2 measured_pairs=3 rows={} selected={} scope=peek_only",rows.size(),selectedIdentity.size());finish(mc);return;}
        System.setProperty("reality.sodiumPeekWindow",Boolean.toString(WORK_ALLOCATION||FOLLOWUP||NATIVE[trial]));
        if(WORK_ALLOCATION){
            System.setProperty("reality.automaticWorkAllocation",Boolean.toString(NATIVE[trial]));
            com.reality.neoforge.client.work.ClientWorkAllocation.reset();
        }
        if(FOLLOWUP)System.setProperty("reality.peekEmptyLegacyPasses",Boolean.toString(!NATIVE[trial]));
        PeekSession.enabled=true;PeekSession.hand=false;PeekSession.demo=true;PeekSession.timepiece=false;
        PeekSession.dimension=mc.level.dimension().location().toString();PeekSession.normal=new Vec3(0,0,1);PeekSession.right=new Vec3(-1,0,0);
        PeekSession.center=new Vec3(.5,mc.player.getEyeY(),-5.5);PeekRenderer.invalidate();
        stage=0;begin("cold");
    }
    @SubscribeEvent public static void frame(RenderFrameEvent.Post event){
        if(!ENABLED||done||trial<0||phase.isEmpty())return;
        var mc=Minecraft.getInstance();
        try{
            long now=System.nanoTime();
            if(lastFrame!=0){double ms=(now-lastFrame)/1_000_000d;spans.add(ms);frames.add(trial+","+(WORK_ALLOCATION||FOLLOWUP||NATIVE[trial])+","+phase+","+ms+","+FOLLOWUP+","+(FOLLOWUP?Boolean.toString(NATIVE[trial]):"")+","+(WORK_ALLOCATION?Boolean.toString(NATIVE[trial]):""));}
            lastFrame=now;
            check(PeekSession.visible(),"preview remained active");
            var backend=backend();pendingPeak=Math.max(pendingPeak,backend==null?0:backend.pendingCount());
            if(phase.equals("cold")||phase.equals("switch")){
                if(firstReady==0&&cache().values().stream().anyMatch(m->!m.parts.isEmpty()||m.nativeTerrain))firstReady=now;
                if(!ready())return;
                var selected=new HashSet<>(selected());
                check(selected.size()>=24,"meaningful multi-section workload: "+selected.size());
                if(selectedIdentity==null)selectedIdentity=Set.copyOf(selected);
                check(selectedIdentity.equals(selected),"identical selected slices in both backends");
                check(selected.stream().allMatch(p->cache().get(p).nativeTerrain==(WORK_ALLOCATION||FOLLOWUP||NATIVE[trial])),"selected backend handles every slice");
                record(now);stage++;begin(stage==1?"steady-diamond":"steady-stone");settleUntil=now+2_000_000_000L;
            }else if(now>=settleUntil){
                record(now);
                if(stage==1){PeekSession.demo=false;stage=2;begin("switch");}
                else{
                    if(trial==2||trial==3)try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(mc.gameDirectory.toPath().resolve("peek-compare-"+(WORK_ALLOCATION?(NATIVE[trial]?"auto-work":"fixed-work"):FOLLOWUP?(NATIVE[trial]?"skip-empty":"empty-passes"):(NATIVE[trial]?"sodium":"legacy"))+".png"));}
                    nextTrial(mc);
                }
            }
        }catch(Throwable failure){fail(mc,failure);}
    }
    private static boolean ready(){
        var snapshot=(PeekSceneSnapshot)field(terrain(),"snapshot");
        if(snapshot==null||snapshot.types().containsKey(ResourceLocation.withDefaultNamespace("stone"))!=PeekSession.demo)return false;
        if(!((Collection<?>)field(terrain(),"pending")).isEmpty()||!((Set<?>)field(terrain(),"dirty")).isEmpty())return false;
        if(((PeekRegionUpdates<?,?>)field(terrain(),"regions")).pending()!=0)return false;
        var backend=backend();if(backend!=null&&backend.pendingCount()!=0)return false;
        var selected=selected();return !selected.isEmpty()&&selected.stream().allMatch(cache()::containsKey);
    }
    private static void begin(String label){phase=label;spans.clear();lastFrame=phaseStart=System.nanoTime();firstReady=0;pendingPeak=0;mainCpu=cpu(Thread.currentThread().threadId());workerCpu=workers();
        gpuBefore=SodiumPeekBackend.gpuMetrics();stagesBefore=com.reality.common.diagnostics.PipelineMetrics.snapshot();
        com.reality.neoforge.creator.render.RenderPressureTelemetry.phase(label,trial,16);
    }
    private static void record(long now){
        check(!spans.isEmpty(),"frame samples exist");var sorted=spans.stream().sorted().toList();
        var row=new LinkedHashMap<String,Object>();row.put("trial",trial);row.put("warmup",trial<2);row.put("backend",WORK_ALLOCATION||FOLLOWUP||NATIVE[trial]?"sodium":"legacy");row.put("phase",phase);
        row.put("automaticWorkAllocation",WORK_ALLOCATION?NATIVE[trial]:null);
        row.put("workAllocationStatus",com.reality.neoforge.client.work.ClientWorkAllocation.status());
        row.put("workEstimates",backend()==null?null:backend().workDiagnostics());
        row.put("followup",FOLLOWUP);row.put("skipEmptyPasses",FOLLOWUP?NATIVE[trial]:null);
        row.put("gpuBefore",gpuBefore);row.put("gpuAfter",SodiumPeekBackend.gpuMetrics());
        row.put("stagesBefore",stagesBefore);row.put("stagesAfter",com.reality.common.diagnostics.PipelineMetrics.snapshot());
        row.put("elapsedMs",(now-phaseStart)/1_000_000d);row.put("firstCachedMs",firstReady==0?null:(firstReady-phaseStart)/1_000_000d);
        row.put("frames",sorted.size());row.put("medianFrameMs",percentile(sorted,.5));row.put("p95FrameMs",percentile(sorted,.95));row.put("p99FrameMs",percentile(sorted,.99));row.put("maxFrameMs",sorted.getLast());
        long cpu=cpu(Thread.currentThread().threadId());row.put("mainThreadCpuMs",mainCpu<0||cpu<mainCpu?null:(cpu-mainCpu)/1_000_000d);
        var end=workers();long total=0;boolean valid=workerCpu.keySet().equals(end.keySet());
        for(var entry:workerCpu.entrySet()){long value=end.getOrDefault(entry.getKey(),-1L);if(value<entry.getValue()||entry.getValue()<0)valid=false;else total+=value-entry.getValue();}
        row.put("sodiumWorkerCpuMs",valid?total/1_000_000d:null);row.put("selectedSlices",selected().size());row.put("cacheEstimateBytes",field(terrain(),"bytes"));row.put("pendingPeak",pendingPeak);
        row.put("nativeUploadsCumulative",backend()==null?0:backend().uploads());row.put("legacyRegionRefreshesCumulative",field(terrain(),"regionBuilds"));
        row.put("heapUsedBytes",ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
        row.put("directBufferBytes",ManagementFactory.getPlatformMXBeans(java.lang.management.BufferPoolMXBean.class).stream().filter(b->b.getName().equals("direct")).mapToLong(java.lang.management.BufferPoolMXBean::getMemoryUsed).sum());
        rows.add(row);RealityMod.LOGGER.info("SODIUM_PEEK_COMPARE_ROW {}",new com.google.gson.Gson().toJson(row));phase="";
    }
    private static double percentile(List<Double> values,double q){return values.get(Math.min(values.size()-1,(int)Math.ceil(values.size()*q)-1));}
    private static long cpu(long id){return threads.isThreadCpuTimeSupported()&&threads.isThreadCpuTimeEnabled()?threads.getThreadCpuTime(id):-1;}
    private static Map<Long,Long> workers(){var result=new HashMap<Long,Long>();for(var info:threads.getThreadInfo(threads.getAllThreadIds()))if(info!=null&&info.getThreadName().startsWith("Chunk Render Task Executor #"))result.put(info.getThreadId(),cpu(info.getThreadId()));return result;}
    private static PeekTerrain terrain(){return (PeekTerrain)field(null,"terrain");}
    private static SodiumPeekBackend backend(){return (SodiumPeekBackend)field(terrain(),"nativeTerrain");}
    @SuppressWarnings("unchecked") private static Map<BlockPos,PeekMesh> cache(){return (Map<BlockPos,PeekMesh>)field(terrain(),"cache");}
    @SuppressWarnings("unchecked") private static List<BlockPos> selected(){return (List<BlockPos>)field(terrain(),"selected");}
    private static Object field(Object instance,String name){try{var f=(instance==null?PeekRenderer.class:PeekTerrain.class).getDeclaredField(name);f.setAccessible(true);return f.get(instance);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static void save(Minecraft mc)throws Exception{
        var root=mc.gameDirectory.toPath();
        java.nio.file.Files.writeString(root.resolve("peek-comparison.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().serializeNulls().create().toJson(rows));
        java.nio.file.Files.writeString(root.resolve("peek-comparison-frames.csv"),"trial,native_backend,phase,frame_ms,followup,skip_empty_passes,automatic_work_allocation\n"+String.join("\n",frames)+"\n");
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static void fail(Minecraft mc,Throwable failure){RealityMod.LOGGER.error("SODIUM_PEEK_COMPARE_FAIL trial="+trial+" phase="+phase,failure);com.reality.neoforge.creator.render.RenderPressureTelemetry.close(false);finish(mc);}
    private static void finish(Minecraft mc){done=true;PeekSession.reset();com.reality.neoforge.creator.render.RenderPressureTelemetry.close(true);if(priorFlag==null)System.clearProperty("reality.sodiumPeekWindow");else System.setProperty("reality.sodiumPeekWindow",priorFlag);if(priorEmptyPasses==null)System.clearProperty("reality.peekEmptyLegacyPasses");else System.setProperty("reality.peekEmptyLegacyPasses",priorEmptyPasses);if(priorWorkAllocation==null)System.clearProperty("reality.automaticWorkAllocation");else System.setProperty("reality.automaticWorkAllocation",priorWorkAllocation);mc.stop();}
}
