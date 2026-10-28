package com.reality.neoforge.creator.building;

import com.reality.neoforge.creator.render.RenderPressureTelemetry;

import com.google.gson.GsonBuilder;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.refresh.BlockVisualRefreshService;
import com.reality.neoforge.client.refresh.ClientRenderConfig;
import com.reality.neoforge.mixin.client.TerrainRenderAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/** Isolated, opt-in native rendering benchmark. Never makes offscreen sections artificially
 * visible or forces their compilation. A drained notification queue is NOT a ready mesh.
 * The old all-visible workload remains separate and unchanged. */
@EventBusSubscriber(modid="reality", value=Dist.CLIENT)
public final class BuildingMixedViewPressureSmoke {
    private static final boolean ENABLED=Boolean.getBoolean("reality.buildingRefreshPressure")
            && Boolean.getBoolean("reality.refreshMixedView");
    private static final int HALF=256, TOTAL=512, WARMUPS=4;
    private record Mode(String name, ClientRenderConfig.RefreshOrder order,int budget,int background) {}
    private record Trial(Mode mode,String scenario,boolean warmup) {}
    private record Frame(String phase,double ms) {}
    private static final List<Mode> MODES=List.of(
            new Mode("NEAR16",ClientRenderConfig.RefreshOrder.NEAR_FIRST,16,16),
            new Mode("VISIBLE16",ClientRenderConfig.RefreshOrder.VISIBLE_FIRST,16,16),
            new Mode("VISIBLE4",ClientRenderConfig.RefreshOrder.VISIBLE_FIRST,16,4),
            new Mode("LOW4",ClientRenderConfig.RefreshOrder.NEAR_FIRST,4,4));
    private static final List<SectionPos> positions=new ArrayList<>(); // [front 256, back 256]
    private static final List<SectionRenderDispatcher.RenderSection> sections=new ArrayList<>();
    private static final List<SectionRenderDispatcher.CompiledSection> before=new ArrayList<>();
    private static final List<Trial> trials=new ArrayList<>();
    private static final List<Frame> frames=new ArrayList<>();
    private static final List<Double> idle=new ArrayList<>();
    private static final BlockVisualRefreshService refresh=BlockVisualRefreshService.getInstance();
    private static boolean opened,starting,seeded,initialized,finished,sampling,pendingReport;
    private static volatile boolean ready;
    private static volatile Throwable failure;
    private static int seedView,view,trial=-1,behindReadyAtTurn,peakBuild,peakUpload;
    private static long launch,readyAt,seedAt,nextAt,start,lastFrame,idleLastFrame,firstFront,lastFront,
            queueDone,turnAt,backReady,returnAt,returnReady,done,scanNanos,scanMax,scans;
    private static double paletteMs;
    private static String phase="SETTLE",lastFramePhase="SETTLE";
    private static BlockState expected=material(false);
    private static Field viewArea,visibleSections;
    private static ModConfigSpec.IntValue budgetConfig,backgroundConfig;
    private static ModConfigSpec.EnumValue<ClientRenderConfig.RefreshOrder> orderConfig;
    private static int savedBudget,savedBackground;
    private static ClientRenderConfig.RefreshOrder savedOrder;
    private static Path output;
    private static BlockVisualRefreshService.DispatchDiagnostics dispatchBefore;

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if(!ENABLED||finished)return;
        var mc=Minecraft.getInstance();
        try {
            long now=System.nanoTime();
            if(launch==0)setup(mc,now);
            if(now-launch>900_000_000_000L)throw new AssertionError("Mixed workload timeout");
            mc.options.pauseOnLostFocus=false;mc.options.enableVsync().set(false);
            mc.options.framerateLimit().set(260);mc.options.renderDistance().set(14);
            mc.options.fov().set(100);mc.options.bobView().set(false);mc.options.hideGui=true;
            if(!opened&&mc.screen instanceof TitleScreen&&mc.getOverlay()==null){
                opened=true;mc.createWorldOpenFlows().openWorld("BuildingQA",()->{throw new AssertionError("Missing isolated BuildingQA");});
            }
            if(failure!=null)throw new AssertionError("Server fixture preparation failed",failure);
            if(mc.player==null||mc.level==null)return;
            if(!starting){
                starting=true;mc.getSingleplayerServer().execute(()->{
                    try{
                        var server=mc.getSingleplayerServer();var p=server.getPlayerList().getPlayerByName("BuildingQA");
                        p.setGameMode(GameType.CREATIVE);p.getAbilities().flying=true;p.setNoGravity(true);p.onUpdateAbilities();
                        p.teleportTo(p.serverLevel(),1024,192,1056,Set.of(),0,0);
                        var source=p.createCommandSourceStack().withPermission(4).withSuppressedOutput();
                        for(var c:List.of("time set noon","weather clear","gamerule doMobSpawning false"))server.getCommands().performPrefixedCommand(source,c);
                        ready=true;
                    }catch(Throwable error){failure=error;}
                });return;
            }
            if(!ready)return;
            mc.setScreen(null);mc.player.getAbilities().flying=true;mc.player.setNoGravity(true);
            mc.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);orient(mc);
            if(readyAt==0)readyAt=now;
            if(now-readyAt<20_000_000_000L)return;
            if(mc.player.position().distanceToSqr(1024,192,1056)>1)throw new AssertionError("Camera moved or fell");
            if(!seeded){seed(mc,now);return;}
            if(!initialized){
                if(now-seedAt>150_000_000_000L)throw new AssertionError("Initial front/back meshes did not settle");
                if(!groupReady(seedView,null)||visibleCount(mc,seedView)!=HALF)return;
                if(seedView==0){seedView=1;view=1;orient(mc);return;}
                if(now-seedAt<15_000_000_000L)return;
                // Both sides compiled through ordinary camera visibility, not a forced build path.
                for(var s:sections)if(s.isDirty()||s.getCompiled().isEmpty(RenderType.solid()))throw new AssertionError("Initial mesh lost");
                long indices=0;var field=com.mojang.blaze3d.vertex.VertexBuffer.class.getDeclaredField("indexCount");field.setAccessible(true);
                for(var s:sections)indices+=field.getInt(s.getBuffer(RenderType.solid()));
                if(indices<TOTAL*512*36L)throw new AssertionError("Insufficient geometry: "+indices);
                view=0;orient(mc);initialized=true;nextAt=now+4_000_000_000L;
                RealityMod.LOGGER.info("MIXED_PRESSURE_READY targets={} front={} back={} triangles={}",TOTAL,HALF,HALF,indices/3);
                return;
            }
            if(sampling){
                peakBuild=Math.max(peakBuild,dispatcher(mc).getToBatchCount());peakUpload=Math.max(peakUpload,dispatcher(mc).getToUpload());
                if(now-start>45_000_000_000L)throw new AssertionError("Mixed trial timeout: "+trial+" view="+view+" pending="+refresh.getQueueSize());
                return;
            }
            if(pendingReport||now<nextAt)return;
            if(++trial>=trials.size()){
                finished=true;restore();
                RealityMod.LOGGER.info("MIXED_PRESSURE_PASS trials={} measured={} targets={} no_deployment=true",trials.size(),trials.size()-WARMUPS,TOTAL);
                RenderPressureTelemetry.close(true);mc.stop();return;
            }
            begin(mc);
        }catch(Throwable error){fail(mc,error);}
    }

    @SuppressWarnings("unchecked") private static void setup(Minecraft mc,long now)throws Exception{
        launch=now;
        if(!mc.gameDirectory.toPath().toRealPath().getFileName().toString().equals("run-building-scene-smoke"))throw new AssertionError("Not isolated fixture");
        for(var id:List.of("sodium","embeddium","rubidium","iris","oculus"))if(ModList.get().isLoaded(id))throw new AssertionError("Native workload only: "+id);
        if(System.getProperty("reality.renderTelemetryDir")==null)throw new AssertionError("Use the mixed-view runner with a fresh output directory");
        output=Path.of(System.getProperty("reality.renderTelemetryDir"));
        viewArea=LevelRenderer.class.getDeclaredField("viewArea");viewArea.setAccessible(true);
        visibleSections=LevelRenderer.class.getDeclaredField("visibleSections");visibleSections.setAccessible(true);
        var field=ClientRenderConfig.class.getDeclaredField("SECTIONS");field.setAccessible(true);budgetConfig=(ModConfigSpec.IntValue)field.get(null);savedBudget=budgetConfig.get();
        field=ClientRenderConfig.class.getDeclaredField("BACKGROUND_SECTIONS");field.setAccessible(true);backgroundConfig=(ModConfigSpec.IntValue)field.get(null);savedBackground=backgroundConfig.get();
        field=ClientRenderConfig.class.getDeclaredField("ORDER");field.setAccessible(true);orderConfig=(ModConfigSpec.EnumValue<ClientRenderConfig.RefreshOrder>)field.get(null);savedOrder=orderConfig.get();
        for(int side=0;side<2;side++)for(int x=60;x<68;x++)for(int y=8;y<16;y++)for(int z=0;z<4;z++)
            positions.add(SectionPos.of(x,y,side==0?70+z:61-z));
        int repeats=Integer.getInteger("reality.refreshMixedRepeats",3);
        if(repeats<1||repeats>6)throw new AssertionError("Invalid repetitions");
        for(var mode:MODES)trials.add(new Trial(mode,"INTERLEAVED",true));
        // Alternate mode order within one JVM to reduce sequential warm-up/thermal bias.
        for(int r=0;r<repeats;r++)for(var scenario:List.of("INTERLEAVED","BACKLOG","EARLY_TURN"))for(int m=0;m<4;m++)
            trials.add(new Trial(MODES.get(r%2==0?m:3-m),scenario,false));
        RenderPressureTelemetry.open(mc,false);
        Files.writeString(output.resolve("mixed-trials.jsonl"),"",StandardOpenOption.CREATE_NEW);
        Files.writeString(output.resolve("mixed-frames.csv"),"trial,mode,scenario,phase,frame_ms\n",StandardOpenOption.CREATE_NEW);
        RealityMod.LOGGER.info("MIXED_PRESSURE_SETUP targets={} front={} back={} repeats={} cap=unlimited vsync=false native_only=true",TOTAL,HALF,HALF,repeats);
    }

    private static void seed(Minecraft mc,long now)throws Exception{
        for(var pos:positions)if(mc.level.getChunkSource().getChunk(pos.x(),pos.z(),false)==null)return;
        var area=viewArea.get(mc.levelRenderer);var lookup=area.getClass().getDeclaredMethod("getRenderSectionAt",BlockPos.class);lookup.setAccessible(true);
        for(var pos:positions){
            var s=(SectionRenderDispatcher.RenderSection)lookup.invoke(area,pos.origin());
            if(s==null||!s.getOrigin().equals(pos.origin()))throw new AssertionError("Bad section lookup "+pos);
            sections.add(s);
        }
        palettes(mc,true);
        for(var pos:positions)mc.levelRenderer.setSectionDirty(pos.x(),pos.y(),pos.z());
        seeded=true;seedAt=now;
    }

    private static void begin(Minecraft mc)throws Exception{
        var t=trials.get(trial);view=0;orient(mc);
        if(visibleCount(mc,0)!=HALF||visibleCount(mc,1)!=0)throw new AssertionError("Expected exactly 256 front visible and back excluded");
        if(refresh.getQueueSize()!=0)throw new AssertionError("Unrelated pending refresh");
        if(idle.isEmpty())throw new AssertionError("Missing paired baseline");
        before.clear();for(var s:sections){if(s.isDirty())throw new AssertionError("Dirty before trial");before.add(s.getCompiled());}
        budgetConfig.set(t.mode.budget);backgroundConfig.set(t.mode.background);orderConfig.set(t.mode.order);
        RenderPressureTelemetry.phase("APPLY",trial,t.mode.budget);
        expected=material(trial%2==0);palettes(mc,false);
        frames.clear();lastFrame=firstFront=lastFront=queueDone=turnAt=backReady=returnAt=returnReady=done=scanNanos=scanMax=scans=0;
        peakBuild=peakUpload=behindReadyAtTurn=0;dispatchBefore=refresh.dispatchDiagnostics();start=System.nanoTime();
        if(t.scenario.equals("BACKLOG")){for(int i=HALF;i<TOTAL;i++)refresh.enqueueSection(positions.get(i));for(int i=0;i<HALF;i++)refresh.enqueueSection(positions.get(i));}
        else for(int i=0;i<HALF;i++){refresh.enqueueSection(positions.get(i));refresh.enqueueSection(positions.get(i+HALF));}
        sampling=true;phase="FRONT";RenderPressureTelemetry.phase(phase,trial,t.mode.budget);
        RealityMod.LOGGER.info("MIXED_PRESSURE_START trial={} mode={} scenario={} warmup={}",trial,t.mode.name,t.scenario,t.warmup);
    }

    @SubscribeEvent public static void rendered(RenderLevelStageEvent event){
        if(!ENABLED||finished||!sampling||event.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL)return;
        var mc=Minecraft.getInstance();
        try{
            long now=System.nanoTime(),began=now;var t=trials.get(trial);
            int front=changed(0),back=changed(1);
            long elapsed=System.nanoTime()-began;scanNanos+=elapsed;scanMax=Math.max(scanMax,elapsed);scans++;
            if(queueDone==0&&refresh.getQueueSize()==0)queueDone=now;
            if(view==0&&turnAt==0){
                if(front>0&&firstFront==0)firstFront=now;
                if(front==HALF&&lastFront==0)lastFront=now;
                if(t.scenario.equals("EARLY_TURN")?now-start>=400_000_000L:lastFront!=0&&queueDone!=0){
                    behindReadyAtTurn=back;turnAt=now;view=1;phase="BACK";orient(mc);RenderPressureTelemetry.phase(phase,trial,t.mode.budget);
                }
                return;
            }
            // Frustum must actually point at the new group; publication alone is insufficient.
            if(view==1&&visibleCount(mc,1)==HALF){
                if(back==HALF&&backReady==0)backReady=now;
                if(backReady!=0&&queueDone!=0){returnAt=now;view=0;phase="RETURN";orient(mc);RenderPressureTelemetry.phase(phase,trial,t.mode.budget);}
                return;
            }
            if(returnAt!=0&&view==0&&front==HALF&&back==HALF&&visibleCount(mc,0)==HALF&&refresh.getQueueSize()==0){
                returnReady=done=now;
                for(int i=0;i<TOTAL;i++){
                    if(!sections.get(i).getOrigin().equals(positions.get(i).origin())||sections.get(i).getCompiled().isEmpty(RenderType.solid())
                            ||mc.level.getBlockState(positions.get(i).origin().offset(1,1,1))!=expected)throw new AssertionError("Wrong final target "+i);
                }
                sampling=false;pendingReport=true;
            }
        }catch(Throwable error){fail(mc,error);}
    }

    @SubscribeEvent public static void frame(RenderFrameEvent.Pre event){
        if(!ENABLED||finished||!initialized)return;
        try{
            long now=System.nanoTime();
            if(sampling||pendingReport){
                if(lastFrame!=0)frames.add(new Frame(lastFramePhase,(now-lastFrame)/1e6));
                lastFrame=now;lastFramePhase=phase;
                if(pendingReport){
                    pendingReport=false;report();RenderPressureTelemetry.phase("SETTLE",trial,trials.get(trial).mode.budget);
                    nextAt=now+3_000_000_000L;idle.clear();idleLastFrame=0;lastFrame=0;
                }
            }else if(now>=nextAt-2_000_000_000L){
                RenderPressureTelemetry.phase("PRE",trial+1,trial+1<trials.size()?trials.get(trial+1).mode.budget:0);
                if(idleLastFrame!=0)idle.add((now-idleLastFrame)/1e6);idleLastFrame=now;
            }
        }catch(Throwable error){fail(Minecraft.getInstance(),error);}
    }

    private static void report()throws Exception{
        var t=trials.get(trial);var d=refresh.dispatchDiagnostics();var row=new LinkedHashMap<String,Object>();
        row.put("trial",trial);row.put("mode",t.mode.name);row.put("scenario",t.scenario);row.put("warmup",t.warmup);
        row.put("budget",t.mode.budget);row.put("background",t.mode.background);row.put("targets",TOTAL);row.put("front_visible",HALF);
        row.put("first_front_ms",fromStart(firstFront));row.put("front_ready_ms",fromStart(lastFront));row.put("queue_drained_ms",fromStart(queueDone));
        row.put("turn_ms",fromStart(turnAt));row.put("back_ready_after_turn_ms",(backReady-turnAt)/1e6);
        row.put("back_ready_before_turn",behindReadyAtTurn);row.put("return_ready_ms",(returnReady-returnAt)/1e6);row.put("all_ready_ms",(done-start)/1e6);
        row.put("dispatched",d.sections()-dispatchBefore.sections());row.put("dispatch_wall_ms",(d.totalNanos()-dispatchBefore.totalNanos())/1e6);
        row.put("palette_ms_excluded",paletteMs);row.put("scan_mean_ms",scanNanos/1e6/Math.max(1,scans));row.put("scan_max_ms",scanMax/1e6);
        row.put("peak_build",peakBuild);row.put("peak_upload",peakUpload);row.put("pre",frameStats(idle));
        for(var label:List.of("FRONT","BACK","RETURN"))row.put(label.toLowerCase(),frameStats(frames.stream().filter(f->f.phase.equals(label)).map(Frame::ms).toList()));
        row.put("frames",frameStats(frames.stream().map(Frame::ms).toList()));
        if((long)row.get("dispatched")!=TOTAL)throw new AssertionError("Unexpected dispatch count "+row);
        Files.writeString(output.resolve("mixed-trials.jsonl"),new GsonBuilder().serializeNulls().create().toJson(row)+"\n",StandardOpenOption.APPEND);
        var raw=new StringBuilder();for(var f:frames)raw.append(trial).append(',').append(t.mode.name).append(',').append(t.scenario).append(',').append(f.phase).append(',').append(f.ms).append('\n');
        Files.writeString(output.resolve("mixed-frames.csv"),raw,StandardOpenOption.APPEND);
        RealityMod.LOGGER.info("MIXED_PRESSURE_RESULT {}",new GsonBuilder().serializeNulls().create().toJson(row));
    }
    private static Double fromStart(long time){return time==0?null:(time-start)/1e6;}
    private static java.util.Map<String,Object> frameStats(List<Double> values){
        var row=new LinkedHashMap<String,Object>();row.put("samples",values.size());if(values.isEmpty())return row;
        var sorted=values.stream().sorted().toList();row.put("fps",1000/values.stream().mapToDouble(Double::doubleValue).average().orElseThrow());
        row.put("p95_ms",sorted.get((int)Math.ceil(sorted.size()*.95)-1));row.put("max_ms",sorted.getLast());return row;
    }
    private static int changed(int group){
        int count=0;for(int i=group*HALF;i<(group+1)*HALF;i++)if(sections.get(i).getCompiled()!=before.get(i)&&!sections.get(i).isDirty())count++;return count;
    }
    private static boolean groupReady(int group,Object ignored){
        for(int i=group*HALF;i<(group+1)*HALF;i++)if(sections.get(i).isDirty()||sections.get(i).getCompiled().isEmpty(RenderType.solid()))return false;return true;
    }
    private static int visibleCount(Minecraft mc,int group)throws Exception{
        var visible=(List<?>)visibleSections.get(mc.levelRenderer);var frustum=((TerrainRenderAccess)mc.levelRenderer).reality$frustum();int count=0;
        for(int i=group*HALF;i<(group+1)*HALF;i++){var s=sections.get(i);if(visible.contains(s)&&frustum.isVisible(s.getBoundingBox()))count++;}return count;
    }
    private static void orient(Minecraft mc){float yaw=view==0?0:180;mc.player.setYRot(yaw);mc.player.yRotO=yaw;mc.player.setXRot(0);mc.player.xRotO=0;}
    private static void palettes(Minecraft mc,boolean clear){
        long began=System.nanoTime();for(var p:positions){
            var c=mc.level.getChunkSource().getChunk(p.x(),p.z(),false);if(c==null)throw new AssertionError("Chunk unloaded");
            var palette=c.getSections()[mc.level.getSectionIndexFromSectionY(p.y())];
            if(clear)for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++)palette.setBlockState(x,y,z,Blocks.AIR.defaultBlockState(),false);
            for(int x=1;x<16;x+=2)for(int y=1;y<16;y+=2)for(int z=1;z<16;z+=2)palette.setBlockState(x,y,z,expected,false);
        }paletteMs=(System.nanoTime()-began)/1e6;
    }
    private static BlockState material(boolean alternate){return (alternate?Blocks.OAK_STAIRS:Blocks.SPRUCE_STAIRS).defaultBlockState().setValue(StairBlock.SHAPE,StairsShape.INNER_LEFT);}
    private static SectionRenderDispatcher dispatcher(Minecraft mc){return ((TerrainRenderAccess)mc.levelRenderer).reality$dispatcher();}
    private static void restore(){if(budgetConfig!=null)budgetConfig.set(savedBudget);if(backgroundConfig!=null)backgroundConfig.set(savedBackground);if(orderConfig!=null)orderConfig.set(savedOrder);}
    private static void fail(Minecraft mc,Throwable error){finished=true;restore();RealityMod.LOGGER.error("MIXED_PRESSURE_FAIL",error);RenderPressureTelemetry.close(false);mc.stop();}
}
