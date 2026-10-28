package com.reality.neoforge.creator.building;

import com.reality.neoforge.creator.render.RenderPressureTelemetry;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.refresh.BlockVisualRefreshService;
import com.reality.neoforge.client.refresh.ClientRenderConfig;
import com.reality.neoforge.mixin.client.TerrainRenderAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Opt-in rendering-only pressure measurement. Palettes are changed only in the isolated
 * client's RAM, outside the timed interval. No production world, server distribution,
 * block entity or lighting benchmark, and no rendered-mesh cache is claimed.
 *
 * Native compiled-object publication follows the upload futures. Inspecting its identity
 * AFTER_LEVEL measures new mesh availability in a rendered frame, not a drained send queue.
 */
@EventBusSubscriber(modid="reality", value=Dist.CLIENT)
public final class BuildingRefreshPressureSmoke {
    private static final boolean ENABLED=Boolean.getBoolean("reality.buildingRefreshPressure")
            && !Boolean.getBoolean("reality.refreshMixedView");
    private static final boolean COMPLEX=Boolean.getBoolean("reality.refreshComplexModels");
    private static final boolean UNCAPPED=Boolean.getBoolean("reality.refreshUncapped");
    private static final boolean SPARSE=Boolean.getBoolean("reality.refreshSparse");
    private static final int WARMUPS=UNCAPPED?5:3;
    private static final int EDGE=8, COUNT=EDGE*EDGE*EDGE;
    // Three unscored warm-ups, then balanced/reversed orders: six measurements per budget.
    private static final int[] BUDGETS=UNCAPPED
            ?new int[]{4,8,16,32,64, 4,8,16,32,64, 64,32,16,8,4, 8,32,4,64,16,
                16,64,4,32,8, 32,16,64,4,8, 8,4,64,16,32}
            :new int[]{4,8,16, 4,8,16, 16,8,4, 8,4,16, 16,4,8, 4,16,8, 8,16,4};
    private static final List<SectionPos> positions=new ArrayList<>();
    private static final List<SectionRenderDispatcher.RenderSection> sections=new ArrayList<>();
    private static final List<SectionRenderDispatcher.CompiledSection> before=new ArrayList<>();
    private static final List<Double> frames=new ArrayList<>();
    private static final List<Double> idleFrames=new ArrayList<>();
    private static final BlockVisualRefreshService refresh=BlockVisualRefreshService.getInstance();
    private static boolean opened,starting,seeded,initialized,finished,sampling,pendingFrameReport;
    private static volatile boolean ready;
    private static volatile Throwable failure;
    private static long launch,readyAt,settleAt,start,lastFrame,firstMesh,dispatchDone,nextAt;
    private static long idleLastFrame;
    private static long stableChecks,scanNanos,maxScanNanos;
    private static int trial=-1,initialWait,peakBuild,peakUpload,visibleCount;
    private static double editMillis;
    private static BlockState expected=material(false);
    private static BlockVisualRefreshService.DispatchDiagnostics dispatchBefore;
    private static Field viewArea,visibleSections;
    private static Method lookup;
    private static ModConfigSpec.IntValue budgetConfig;
    private static ModConfigSpec.EnumValue<ClientRenderConfig.RefreshOrder> orderConfig;
    private static ModConfigSpec.IntValue backgroundConfig;
    private static ClientRenderConfig.RefreshOrder savedOrder;
    private static int savedBackground;
    private static int savedBudget;
    private static java.nio.file.Path rawFrames;

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if(!ENABLED||finished)return;
        var mc=Minecraft.getInstance();
        try {
            long now=System.nanoTime();
            if(launch==0) {
                launch=now;
                if(!mc.gameDirectory.toPath().toRealPath().getFileName().toString().equals("run-building-scene-smoke"))
                    throw new AssertionError("Not an isolated fixture directory");
                if(ModList.get().isLoaded("sodium"))throw new AssertionError("Native completion probe cannot measure Sodium");
                for(int x=60;x<60+EDGE;x++)for(int y=8;y<8+EDGE;y++)for(int z=62;z<62+EDGE;z++)
                    positions.add(SectionPos.of(x,y,z));
                viewArea=LevelRenderer.class.getDeclaredField("viewArea");viewArea.setAccessible(true);
                visibleSections=LevelRenderer.class.getDeclaredField("visibleSections");visibleSections.setAccessible(true);
                var field=ClientRenderConfig.class.getDeclaredField("SECTIONS");field.setAccessible(true);
                budgetConfig=(ModConfigSpec.IntValue)field.get(null);savedBudget=budgetConfig.get();
                var requestedOrder=ClientRenderConfig.RefreshOrder.valueOf(System.getProperty("reality.refreshOrder","NEAR_FIRST"));
                int requestedBackground=Integer.parseInt(System.getProperty("reality.refreshBackgroundSections","4"));
                if(requestedBackground<1||requestedBackground>64)throw new AssertionError("Invalid offscreen test budget");
                field=ClientRenderConfig.class.getDeclaredField("ORDER");field.setAccessible(true);
                orderConfig=(ModConfigSpec.EnumValue<ClientRenderConfig.RefreshOrder>)field.get(null);savedOrder=orderConfig.get();
                field=ClientRenderConfig.class.getDeclaredField("BACKGROUND_SECTIONS");field.setAccessible(true);
                backgroundConfig=(ModConfigSpec.IntValue)field.get(null);savedBackground=backgroundConfig.get();
                orderConfig.set(requestedOrder);backgroundConfig.set(requestedBackground);
                RenderPressureTelemetry.open(mc,SPARSE);
                rawFrames=mc.gameDirectory.toPath().resolve("refresh-pressure-frames-"+System.currentTimeMillis()+".csv");
                java.nio.file.Files.writeString(rawFrames,"label,trial,budget,frame_ms\n");
                if(ClientRenderConfig.nanos()!=1_000_000
                        ||ClientRenderConfig.order()!=requestedOrder||ClientRenderConfig.backgroundSections()!=requestedBackground
                        ||ClientRenderConfig.interval()!=4)
                    throw new AssertionError("Expected requested progressive order/background budget, 1ms, interval=4 configuration");
                RealityMod.LOGGER.info("REFRESH_PRESSURE_SCHEDULE order={} background_sections={} all_targets_visible=true",
                        requestedOrder,requestedBackground);
                RealityMod.LOGGER.info("REFRESH_PRESSURE_SETUP sections={} cells={} nonair={} model={} resolution=1100x700 cap={} vsync=false distance=14 fov=100 dispatch_ms=1 native_only=true client_palette_only=true includes_final_frame=true raw={}",
                        COUNT,COUNT*4096,COUNT*512,COMPLEX?"inner_corner_stairs":"full_cube",UNCAPPED?"unlimited":"60",rawFrames);
            }
            if(now-launch>600_000_000_000L)throw new AssertionError("Overall pressure timeout");
            mc.options.pauseOnLostFocus=false;mc.options.enableVsync().set(false);
            // Vanilla skips limitDisplayFPS when the option is 260; it means unlimited, not 260 FPS.
            mc.options.framerateLimit().set(UNCAPPED?260:60);mc.options.renderDistance().set(14);
            mc.options.fov().set(100);mc.options.bobView().set(false);mc.options.hideGui=true;
            if(!opened&&mc.screen instanceof TitleScreen&&mc.getOverlay()==null) {
                opened=true;mc.createWorldOpenFlows().openWorld("BuildingQA",()->{throw new AssertionError("Missing isolated BuildingQA");});
            }
            if(failure!=null)throw new AssertionError("Server fixture preparation failed",failure);
            if(mc.player==null||mc.level==null)return;
            if(!starting) {
                starting=true;mc.getSingleplayerServer().execute(()->{
                    try {
                        var server=mc.getSingleplayerServer();var player=server.getPlayerList().getPlayerByName("BuildingQA");
                        player.setGameMode(GameType.CREATIVE);player.getAbilities().flying=true;
                        player.setNoGravity(true);player.onUpdateAbilities();
                        player.teleportTo(player.serverLevel(),1024,300,928,Set.of(),0,30);
                        var command=player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
                        for(var text:List.of("time set noon","weather clear","gamerule doMobSpawning false"))
                            server.getCommands().performPrefixedCommand(command,text);
                        ready=true;
                    }catch(Throwable error){failure=error;}
                });
                return;
            }
            if(!ready)return;
            mc.setScreen(null);mc.player.getAbilities().flying=true;mc.player.setNoGravity(true);
            mc.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);mc.player.setYRot(0);mc.player.setXRot(30);
            if(readyAt==0)readyAt=now;
            if(now-readyAt<20_000_000_000L)return;
            if(Math.abs(mc.player.getY()-300)>1||Math.abs(mc.player.getX()-1024)>1||Math.abs(mc.player.getZ()-928)>1)
                throw new AssertionError("Camera moved or fell: "+mc.player.position());
            if(!seeded) {
                for(var pos:positions)if(mc.level.getChunkSource().getChunk(pos.x(),pos.z(),false)==null)return;
                var area=viewArea.get(mc.levelRenderer);
                lookup=area.getClass().getDeclaredMethod("getRenderSectionAt",BlockPos.class);lookup.setAccessible(true);
                for(var pos:positions) {
                    var section=(SectionRenderDispatcher.RenderSection)lookup.invoke(area,pos.origin());
                    if(section==null||!section.getOrigin().equals(pos.origin()))throw new AssertionError("Bad section lookup "+pos);
                    sections.add(section);
                }
                writePalettes(mc,true);
                for(var pos:positions)mc.levelRenderer.setSectionDirty(pos.x(),pos.y(),pos.z());
                seeded=true;settleAt=now;
                RealityMod.LOGGER.info("REFRESH_PRESSURE_SEEDED palette_ms={}",editMillis);
                return;
            }
            if(!initialized) {
                boolean all=true;
                for(var section:sections)if(section.getCompiled().isEmpty(RenderType.solid())||section.isDirty()){all=false;break;}
                if(!all) {
                    if(++initialWait%200==0)RealityMod.LOGGER.info("REFRESH_PRESSURE_INITIAL_WAIT nonempty={} dirty={} dispatcher={}",
                            sections.stream().filter(s->!s.getCompiled().isEmpty(RenderType.solid())).count(),
                            sections.stream().filter(SectionRenderDispatcher.RenderSection::isDirty).count(),dispatcher(mc).getStats());
                    if(now-settleAt>120_000_000_000L)throw new AssertionError("Initial meshes did not complete");
                    return;
                }
                if(now-settleAt<15_000_000_000L)return;
                verifyVisible(mc);
                initialized=true;nextAt=now+5_000_000_000L;idleFrames.clear();idleLastFrame=0;
                RenderPressureTelemetry.phase("SETTLE",-1,0);
                Screenshot.grab(mc.gameDirectory,COMPLEX?"refresh-pressure-stairs-512.png":"refresh-pressure-512.png",mc.getMainRenderTarget(),message->{});
                // Read actual uploaded geometry, not a model-based triangle estimate.
                var indexCount=com.mojang.blaze3d.vertex.VertexBuffer.class.getDeclaredField("indexCount");
                indexCount.setAccessible(true);long indices=0;
                for(var section:sections)indices+=indexCount.getInt(section.getBuffer(RenderType.solid()));
                if(indices<COUNT*512*36L)throw new AssertionError("Unexpectedly low geometry pressure: "+indices);
                RealityMod.LOGGER.info("REFRESH_PRESSURE_READY visible={} triangles={} dispatcher={}",visibleCount,indices/3,dispatcher(mc).getStats());
                if(mc.getWindow().getFramerateLimit()!=(UNCAPPED?260:60)||mc.options.enableVsync().get())
                    throw new AssertionError("Frame limit/VSync mismatch");
                return;
            }
            if(sampling) {
                var diagnostics=refresh.dispatchDiagnostics();
                if(diagnostics.pending()==0&&dispatchDone==0)dispatchDone=now;
                peakBuild=Math.max(peakBuild,dispatcher(mc).getToBatchCount());peakUpload=Math.max(peakUpload,dispatcher(mc).getToUpload());
                if(now-start>90_000_000_000L)throw new AssertionError("Trial timeout trial="+trial+" pending="+diagnostics
                        +" unchanged="+unchanged()+" dispatcher="+dispatcher(mc).getStats());
            }else if(now>=nextAt) {
                if(trial==-1)logFrames("BASELINE",idleFrames);
                if(++trial>=BUDGETS.length) {
                    finished=true;restoreSchedule();
                    RealityMod.LOGGER.info("REFRESH_PRESSURE_PASS trials={} measured={} targets={} mesh_cache=false no_deployment=true",BUDGETS.length,BUDGETS.length-WARMUPS,COUNT);
                    RenderPressureTelemetry.close(true);
                    mc.stop();return;
                }
                startTrial(mc);
            }
        }catch(Throwable error){fail(mc,error);}
    }

    private static void startTrial(Minecraft mc)throws Exception {
        verifyVisible(mc);
        if(refresh.getQueueSize()!=0)throw new AssertionError("Unrelated pending refresh tasks");
        budgetConfig.set(BUDGETS[trial]);
        logFrames("PRE",idleFrames);
        expected=material(trial%2==0);
        before.clear();
        for(var section:sections) {
            if(section.isDirty())throw new AssertionError("Unsettled section before trial");
            before.add(section.getCompiled());
        }
        RenderPressureTelemetry.phase("APPLY",trial,BUDGETS[trial]);
        writePalettes(mc,false); // deliberately excluded: tests notification/mesh stage, not application.
        frames.clear();lastFrame=firstMesh=dispatchDone=stableChecks=scanNanos=maxScanNanos=0;
        peakBuild=peakUpload=0;dispatchBefore=refresh.dispatchDiagnostics();
        start=System.nanoTime();
        for(var pos:positions)refresh.enqueueSection(pos);
        sampling=true;
        RenderPressureTelemetry.phase("TRIAL",trial,BUDGETS[trial]);
        RealityMod.LOGGER.info("REFRESH_PRESSURE_START trial={} budget={} warmup={} palette_ms={}",trial,BUDGETS[trial],trial<WARMUPS,editMillis);
    }

    private static void writePalettes(Minecraft mc,boolean clear) {
        long began=System.nanoTime();
        for(var pos:positions) {
            var chunk=mc.level.getChunkSource().getChunk(pos.x(),pos.z(),false);
            if(chunk==null)throw new AssertionError("Target chunk unloaded");
            var palette=chunk.getSections()[mc.level.getSectionIndexFromSectionY(pos.y())];
            if(clear)for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++)
                palette.setBlockState(x,y,z,Blocks.AIR.defaultBlockState(),false);
            if(SPARSE&&!clear)palette.setBlockState(1,1,1,expected,false);
            else for(int x=1;x<16;x+=2)for(int y=1;y<16;y+=2)for(int z=1;z<16;z+=2)
                    palette.setBlockState(x,y,z,expected,false);
        }
        editMillis=(System.nanoTime()-began)/1e6;
    }

    @SubscribeEvent public static void frame(RenderFrameEvent.Pre event) {
        if(!ENABLED||finished||!initialized)return;
        long now=System.nanoTime();
        if(pendingFrameReport) {
            // AFTER_LEVEL is inside the frame. Wait for the NEXT frame start to include
            // the complete final upload/render frame in FPS and worst-frame statistics.
            if(lastFrame!=0)frames.add((now-lastFrame)/1e6);
            pendingFrameReport=false;logFrames("TRIAL",frames);
            RenderPressureTelemetry.phase("SETTLE",trial,BUDGETS[trial]);
        }
        if(!sampling) {
            // Give the renderer at least one second to settle, then sample the final two
            // seconds before EACH trial, so FPS loss has a paired steady-scene baseline.
            if(now<nextAt-2_000_000_000L)return;
            RenderPressureTelemetry.phase("PRE",trial+1,trial+1<BUDGETS.length?BUDGETS[trial+1]:0);
            if(idleLastFrame!=0)idleFrames.add((now-idleLastFrame)/1e6);idleLastFrame=now;return;
        }
        if(lastFrame!=0)frames.add((now-lastFrame)/1e6);lastFrame=now;
    }

    @SubscribeEvent public static void visible(RenderLevelStageEvent event) {
        if(!ENABLED||finished||!sampling||event.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL)return;
        var mc=Minecraft.getInstance();
        try {
            long checkStart=System.nanoTime();int left=unchanged();
            if(left<COUNT&&firstMesh==0)firstMesh=checkStart;
            long scanTime=System.nanoTime()-checkStart;scanNanos+=scanTime;maxScanNanos=Math.max(maxScanNanos,scanTime);stableChecks++;
            if(left!=0||refresh.getQueueSize()!=0)return;
            long done=System.nanoTime();
            if(dispatchDone==0)dispatchDone=done;
            for(int i=0;i<COUNT;i++) {
                var pos=positions.get(i);
                if(mc.level.getBlockState(pos.origin().offset(1,1,1))!=expected)
                    throw new AssertionError("Palette overwritten during trial "+pos);
                if(sections.get(i).getCompiled().isEmpty(RenderType.solid()))
                    throw new AssertionError("Missing uploaded solid mesh "+pos);
            }
            verifyVisible(mc);
            var delta=refresh.dispatchDiagnostics();
            RealityMod.LOGGER.info(String.format(Locale.ROOT,
                    "REFRESH_PRESSURE_RESULT trial=%d budget=%d warmup=%s targets=%d visible=%d first_ms=%.3f dispatch_ms=%.3f last_mesh_ms=%.3f dispatch_cpu_ms=%.3f dispatch_ticks=%d dispatched=%d peak_build=%d peak_upload=%d palette_ms=%.3f check_mean_ms=%.5f check_max_ms=%.5f",
                    trial,BUDGETS[trial],trial<WARMUPS,COUNT,visibleCount,(firstMesh-start)/1e6,(dispatchDone-start)/1e6,(done-start)/1e6,
                    (delta.totalNanos()-dispatchBefore.totalNanos())/1e6,delta.ticks()-dispatchBefore.ticks(),
                    delta.sections()-dispatchBefore.sections(),peakBuild,peakUpload,editMillis,scanNanos/1e6/Math.max(1,stableChecks),maxScanNanos/1e6));
            pendingFrameReport=true;
            sampling=false;nextAt=done+3_000_000_000L;idleFrames.clear();idleLastFrame=0;
        }catch(Throwable error){fail(mc,error);}
    }

    private static int unchanged() {
        int left=0;
        for(int i=0;i<COUNT;i++)if(sections.get(i).getCompiled()==before.get(i))left++;
        return left;
    }
    private static void verifyVisible(Minecraft mc)throws Exception {
        var visible=(List<?>)visibleSections.get(mc.levelRenderer);visibleCount=0;
        var frustum=((TerrainRenderAccess)mc.levelRenderer).reality$frustum();
        for(var section:sections)if(visible.contains(section)&&frustum.isVisible(section.getBoundingBox()))visibleCount++;
        if(visibleCount!=COUNT)throw new AssertionError("Not every pressure target is visible: "+visibleCount+"/"+COUNT);
    }
    private static SectionRenderDispatcher dispatcher(Minecraft mc) {
        return ((TerrainRenderAccess)mc.levelRenderer).reality$dispatcher();
    }
    private static void logFrames(String label,List<Double> samples) {
        if(samples.isEmpty())throw new AssertionError("No frame samples");
        var sorted=new ArrayList<>(samples);Collections.sort(sorted);
        double average=samples.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        RealityMod.LOGGER.info(String.format(Locale.ROOT,
                "REFRESH_PRESSURE_FRAMES label=%s trial=%d budget=%d samples=%d mean_fps=%.3f p50_ms=%.3f p95_ms=%.3f p99_ms=%.3f max_ms=%.3f gt33=%d gt50=%d gt100=%d",
                label,trial,trial<0?0:BUDGETS[trial],sorted.size(),1000/average,percentile(sorted,.50),percentile(sorted,.95),percentile(sorted,.99),
                sorted.getLast(),sorted.stream().filter(v->v>33.333).count(),sorted.stream().filter(v->v>50).count(),sorted.stream().filter(v->v>100).count()));
        var raw=new StringBuilder();
        for(double ms:samples)raw.append(label).append(',').append(trial).append(',').append(trial<0?0:BUDGETS[trial]).append(',').append(ms).append('\n');
        try{java.nio.file.Files.writeString(rawFrames,raw,java.nio.file.StandardOpenOption.APPEND);}
        catch(java.io.IOException error){throw new IllegalStateException("Failed to archive frame samples",error);}
    }
    private static double percentile(List<Double> sorted,double p) {return sorted.get(Math.max(0,(int)Math.ceil(sorted.size()*p)-1));}
    private static BlockState material(boolean alternate) {
        if(!COMPLEX)return (alternate?Blocks.WHITE_CONCRETE:Blocks.GRAY_CONCRETE).defaultBlockState();
        return (alternate?Blocks.OAK_STAIRS:Blocks.SPRUCE_STAIRS).defaultBlockState()
                .setValue(net.minecraft.world.level.block.StairBlock.SHAPE,net.minecraft.world.level.block.state.properties.StairsShape.INNER_LEFT);
    }
    private static void fail(Minecraft mc,Throwable error) {
        finished=true;restoreSchedule();
        RealityMod.LOGGER.error("REFRESH_PRESSURE_FAIL",error);mc.stop();
        RenderPressureTelemetry.close(false);
    }

    private static void restoreSchedule() {
        if(budgetConfig!=null)budgetConfig.set(savedBudget);
        if(orderConfig!=null&&savedOrder!=null)orderConfig.set(savedOrder);
        if(backgroundConfig!=null)backgroundConfig.set(savedBackground);
    }
}
