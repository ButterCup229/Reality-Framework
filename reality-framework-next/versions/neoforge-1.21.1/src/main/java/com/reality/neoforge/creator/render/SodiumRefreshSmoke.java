package com.reality.neoforge.creator.render;

import com.google.gson.GsonBuilder;
import com.reality.neoforge.RealityMod;
import com.reality.common.diagnostics.PipelineMetrics;
import com.reality.neoforge.compat.sodium.SodiumMainWorld;
import com.reality.neoforge.client.refresh.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import java.nio.file.*;
import java.util.*;

/** Rendering-stage A/B only: immutable deterministic five palettes; no server/application speed claim. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class SodiumRefreshSmoke {
    private static final boolean ENABLED=Boolean.getBoolean("reality.sodiumRefreshSmoke");
    private static final List<SectionPos> POS=new ArrayList<>();
    private static final List<Integer> BEFORE=new ArrayList<>();
    private static final List<Double> FRAMES=new ArrayList<>();
    private static final List<Map<String,Object>> ROWS=new ArrayList<>();
    private static final boolean[] MODES={false,true,false,true,true,false,false,true};
    private static final BlockState[] STATES={Blocks.STONE.defaultBlockState(),Blocks.OAK_STAIRS.defaultBlockState(),
            Blocks.BRICK_STAIRS.defaultBlockState(),Blocks.OAK_LEAVES.defaultBlockState(),Blocks.GLASS.defaultBlockState()};
    private static boolean opened,setup,seeded,done,sampling;
    private static volatile boolean ready;
    private static volatile Throwable failure;
    private static long launch,seedAt,next,start,last,first,notified;
    private static int trial=-1,peakJobs,peakUploads;
    private static List<PipelineMetrics.Row> metricsBefore;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!ENABLED||done)return;var mc=Minecraft.getInstance();
        try{
            if(launch==0){
                launch=System.nanoTime();
                check(mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("run-sodium-refresh-smoke"),"isolated fixture");
                for(int x=60;x<68;x++)for(int y=8;y<12;y++)for(int z=64;z<68;z++)POS.add(SectionPos.of(x,y,z));
                RenderPressureTelemetry.open(mc,false);
            }
            if(System.nanoTime()-launch>300_000_000_000L)throw new AssertionError("Refresh probe timeout trial="+trial);
            mc.options.pauseOnLostFocus=false;mc.options.enableVsync().set(false);mc.options.framerateLimit().set(260);
            mc.options.renderDistance().set(12);mc.options.fov().set(100);mc.options.bobView().set(false);mc.options.hideGui=true;
            if(!opened&&mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen s&&mc.getOverlay()==null)s.onClose();
            if(!opened&&mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen&&mc.getOverlay()==null){opened=true;mc.createWorldOpenFlows().openWorld("CanvasQA",()->{throw new AssertionError("Fixture missing");});}
            if(mc.player==null||mc.level==null)return;if(failure!=null)throw new AssertionError("Fixture setup",failure);
            if(!setup){setup=true;var id=mc.player.getUUID();mc.getSingleplayerServer().execute(()->{try{
                var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                p.getAbilities().flying=true;p.onUpdateAbilities();p.teleportTo(1024,240,928);p.setNoGravity(true);ready=true;
            }catch(Throwable e){failure=e;}});return;}
            if(!ready||mc.player.getY()<230)return;mc.setScreen(null);mc.player.getAbilities().flying=true;mc.player.setNoGravity(true);mc.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);mc.player.setYRot(0);mc.player.setXRot(30);
            if(!seeded){
                for(var pos:POS)if(mc.level.getChunkSource().getChunk(pos.x(),pos.z(),false)==null)return;
                check(ClientRenderConfig.sections()==16,"default 16 sections/tick");
                write(mc,0,true);for(var pos:POS)mc.levelRenderer.setSectionDirty(pos.x(),pos.y(),pos.z());seeded=true;seedAt=System.nanoTime();return;
            }
            if(sampling){
                var load=SodiumMainWorld.sample();check(load.available(),"actual Sodium queue sample");peakJobs=Math.max(peakJobs,load.queued());peakUploads=Math.max(peakUploads,load.uploads());
                if(notified==0&&BlockVisualRefreshService.getInstance().getQueueSize()==0)notified=System.nanoTime();
            }else if(System.nanoTime()-seedAt>5_000_000_000L&&System.nanoTime()>=next){
                if(POS.stream().anyMatch(p->{var s=SodiumMainWorld.section(p);return !s.built()||s.busy();}))return;
                if(++trial==MODES.length){finish(mc);return;}
                System.setProperty("reality.sodiumRefreshBackpressure",Boolean.toString(MODES[trial]));
                BEFORE.clear();for(var pos:POS)BEFORE.add(SodiumMainWorld.section(pos).uploaded());
                // Every A/B pair replays the same target arrangement; five palettes across sections.
                write(mc,(trial/2)%2+1,false);
                metricsBefore=PipelineMetrics.snapshot();FRAMES.clear();first=notified=last=0;peakJobs=peakUploads=0;start=System.nanoTime();
                for(var pos:POS)BlockVisualRefreshService.getInstance().enqueueSection(pos);
                sampling=true;RealityMod.LOGGER.info("SODIUM_REFRESH_BEGIN trial={} backpressure={} sections={}",trial,MODES[trial],POS.size());
                RenderPressureTelemetry.phase("TRIAL",trial,16);
            }
        }catch(Throwable e){done=true;RealityMod.LOGGER.error("SODIUM_REFRESH_FAIL",e);RenderPressureTelemetry.close(false);mc.stop();}
    }
    @SubscribeEvent public static void frame(RenderLevelStageEvent event){
        if(!ENABLED||done||!sampling||event.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL)return;
        long now=System.nanoTime();if(last!=0)FRAMES.add((now-last)/1e6);last=now;
        int complete=0;for(int i=0;i<POS.size();i++){var s=SodiumMainWorld.section(POS.get(i));if(s.built()&&!s.busy()&&s.uploaded()>BEFORE.get(i))complete++;}
        if(complete>0&&first==0)first=now;
        if(complete!=POS.size()||BlockVisualRefreshService.getInstance().getQueueSize()!=0)return;
        var row=new LinkedHashMap<String,Object>();row.put("trial",trial);row.put("warmup",trial<2);row.put("backpressure",MODES[trial]);row.put("sections",complete);
        row.put("firstNewMeshMs",(first-start)/1e6);row.put("lastNewMeshMs",(now-start)/1e6);row.put("notificationsMs",notified==0?null:(notified-start)/1e6);
        var sorted=FRAMES.stream().mapToDouble(Double::doubleValue).sorted().toArray();row.put("frames",sorted.length);row.put("p95Ms",pct(sorted,.95));row.put("p99Ms",pct(sorted,.99));row.put("maxMs",pct(sorted,1));
        row.put("peakJobs",peakJobs);row.put("peakUploads",peakUploads);row.put("queue",SodiumMainWorld.diagnostics());
        row.put("heapBytes",java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
        row.put("stagesBefore",metricsBefore);row.put("stagesAfter",PipelineMetrics.snapshot());ROWS.add(row);
        RealityMod.LOGGER.info("SODIUM_REFRESH_RESULT {}",new com.google.gson.Gson().toJson(row));sampling=false;next=now+1_000_000_000L;
        // Restore the identical source outside measurement, so B does not measure an unchanged target.
        RenderPressureTelemetry.phase("RESTORE",trial,16);
        var mc=Minecraft.getInstance();write(mc,0,false);for(var pos:POS)mc.levelRenderer.setSectionDirty(pos.x(),pos.y(),pos.z());
    }
    private static void write(Minecraft mc,int offset,boolean clear){
        int i=0;for(var pos:POS){var chunk=mc.level.getChunkSource().getChunk(pos.x(),pos.z(),false);var section=chunk.getSections()[mc.level.getSectionIndexFromSectionY(pos.y())];
            if(clear)for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++)section.setBlockState(x,y,z,Blocks.AIR.defaultBlockState(),false);
            var state=STATES[(i+++offset)%STATES.length];for(int x=1;x<16;x+=2)for(int y=1;y<16;y+=2)for(int z=1;z<16;z+=2)section.setBlockState(x,y,z,state,false);
        }
    }
    private static double pct(double[] sorted,double p){return sorted.length==0?0:sorted[Math.min(sorted.length-1,(int)Math.ceil(sorted.length*p)-1)];}
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static void finish(Minecraft mc)throws Exception{
        check(ROWS.size()==8,"complete paired trials");
        for(var stage:List.of(PipelineMetrics.Stage.MODEL_COMPILE,PipelineMetrics.Stage.SODIUM_UPLOAD))check(PipelineMetrics.snapshot().stream().anyMatch(r->r.stage()==stage&&r.calls()>0),"actual stage "+stage);
        Files.writeString(mc.gameDirectory.toPath().resolve("sodium-refresh.json"),new GsonBuilder().setPrettyPrinting().create().toJson(ROWS));
        net.minecraft.client.Screenshot.grab(mc.gameDirectory,"sodium-refresh.png",mc.getMainRenderTarget(),m->{});
        RealityMod.LOGGER.info("SODIUM_REFRESH_PASS sections=128 trials=8 measured=6 five_palettes=true actual_upload_frames=true");done=true;RenderPressureTelemetry.close(true);mc.stop();
    }
}
