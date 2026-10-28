package com.reality.neoforge.client.peek;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.content.ExternalShaderSmoke;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import java.util.*;

/** Opt-in, disposable CanvasQA scene only. Excluded from the release JAR. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class PeekTerrainClientSmoke {
    private static final List<Double> FRAMES=new ArrayList<>();
    private static int ticks;private static long lastFrame,settledBuilds,settledUploads,firstWalkBuilds;
    private static String measurement="";private static int[] reference;
    private static boolean comparePending,sameFramePassed;
    private static int[] isolatedScene;
    static void beforeScene(){if(enabled()&&comparePending)isolatedScene=fullPixels();}
    static void afterScene(){if(enabled()&&comparePending&&isolatedScene!=null){check(Arrays.equals(isolatedScene,fullPixels()),"secondary rendering leaves EVERY main framebuffer pixel intact");RealityMod.LOGGER.info("PEEK_IRIS_MAIN_ISOLATION_PASS full framebuffer unchanged");isolatedScene=null;}}
    static void beforePane(){if(enabled()&&comparePending){var mc=Minecraft.getInstance();reference=pixels(mc);shot(mc,"sameframe-native");}}
    static void afterPane(){if(enabled()&&comparePending){var mc=Minecraft.getInstance();shot(mc,"sameframe-peek");compare(pixels(mc));comparePending=false;sameFramePassed=true;}}
    public static boolean enabled(){return Boolean.getBoolean("reality.peekTerrainSmoke");}
    public static void setup(ServerPlayer player){
        var level=player.serverLevel();
        for(var entity:level.getEntities((net.minecraft.world.entity.Entity)null,new net.minecraft.world.phys.AABB(480,63,480,540,100,540),e->!(e instanceof net.minecraft.world.entity.player.Player)))entity.discard();
        var commands=player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        for(var command:List.of("gamerule doMobSpawning false","gamerule doDaylightCycle false","gamerule randomTickSpeed 0",
                "time set noon","weather clear","tp @s 500.5 64 490.5 0 0",
                "fill 488 64 518 512 77 518 minecraft:stone",
                "fill 494 64 501 497 70 503 minecraft:oak_leaves[persistent=true]",
                "fill 500 64 501 503 70 503 minecraft:oak_leaves[persistent=true]",
                "fill 498 64 506 500 64 515 minecraft:short_grass",
                "fill 498 65 511 500 65 511 minecraft:glass",
                "fill 499 63 504 501 63 506 minecraft:water",
                "setblock 499 64 500 minecraft:chest[facing=north]",
                "summon minecraft:pig 501 64 499 {NoAI:1b,Silent:1b,Invulnerable:1b}"))
            player.server.getCommands().performPrefixedCommand(commands,command);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SPYGLASS));
        player.containerMenu.broadcastChanges();
    }
    @SubscribeEvent public static void frame(RenderFrameEvent.Post event){
        if(!enabled()||measurement.isEmpty())return;
        long now=System.nanoTime();if(lastFrame!=0)FRAMES.add((now-lastFrame)/1_000_000d);lastFrame=now;
    }
    public static void tick(Minecraft mc){
        if(Boolean.getBoolean("reality.peekIrisLifecycle")){PeekIrisLifecycleSmoke.tick(mc);return;}
        if(++ticks>800)throw new AssertionError("Peek terrain QA timeout");
        mc.player.setYRot(0);mc.player.setXRot(0);
        if(ticks==1){
            ExternalShaderSmoke.requireShaders();mc.options.hideGui=true;mc.options.bobView().set(false);
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            mc.options.enableVsync().set(false);mc.options.framerateLimit().set(260);mc.options.renderDistance().set(8);
        }
        if(ticks==80)begin("native");
        if(ticks==140){
            finish();reference=pixels(mc);shot(mc,"native");
            PeekSession.enabled=true;PeekSession.hand=true;PeekSession.demo=false;PeekSession.timepiece=false;
            PeekSession.dimension=mc.level.dimension().location().toString();PeekRenderer.invalidate();
            check(PeekSession.visible(),"QA camera/held spyglass is ready: "+mc.options.getCameraType()+" / "+mc.player.getMainHandItem()+" / creative="+mc.player.isCreative());
        }
        if(ticks==220)begin("peek-settled");
        if(ticks==280){
            finish();check(PeekSession.visible(),"window is active");shot(mc,"peek");
            if(PeekIrisPipeline.enabled())comparePending=true;else compare(pixels(mc));
            settledBuilds=count("builtSections");settledUploads=count("regionBuilds");
            check(settledBuilds>0&&settledUploads>0,"real sections were compiled and uploaded");
        }
        if(ticks==320){
            if(PeekIrisPipeline.enabled())check(sameFramePassed&&!comparePending,"shader comparison captured the same frame, without wind/time drift");
            check(count("builtSections")==settledBuilds,"stationary cached scene must not recompile");
            check(count("regionBuilds")==settledUploads,"stationary cached scene must not reupload");
            RealityMod.LOGGER.info("PEEK_TERRAIN_STATIONARY_PASS {}",PeekRenderer.status());
            PeekSession.hand=false;PeekSession.center=new Vec3(500.5,65.62,493.5);
            PeekSession.normal=new Vec3(0,0,1);PeekSession.right=new Vec3(-1,0,0);begin("window-first-walk");
        }
        if(ticks>320&&ticks<=640){
            double x=500.5+Math.sin((ticks-320)%160/160.0*Math.PI*2)*1.25;
            mc.player.setPos(x,64,490.5);
            if(ticks==480){finish();firstWalkBuilds=count("builtSections");begin("window-cached-walk");}
        }
        if(ticks==640){
            finish();check(PeekSession.enabled,"moving window remains enabled");
            // Both circuits visit identical camera positions. Allow two boundary sections for rounding.
            check(count("builtSections")-firstWalkBuilds<=2,"repeated walk reuses compiled terrain");
            check(count("bytes")<=PeekWarmup.VIEW_MAX_BYTES,"cache stays within its byte budget");
            shot(mc,"walk");RealityMod.LOGGER.info("PEEK_TERRAIN_CLIENT_PASS native pixel comparison, cutout filters, stationary no rebuild/upload, repeated window movement, cache budget; {}",PeekRenderer.status());
            PeekSession.reset();mc.options.hideGui=false;mc.stop();
        }
    }
    private static long count(String field){
        try{var holder=PeekRenderer.class.getDeclaredField("terrain");holder.setAccessible(true);
            var member=PeekTerrain.class.getDeclaredField(field);member.setAccessible(true);return member.getLong(holder.get(null));
        }catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }
    private static void begin(String label){measurement=label;FRAMES.clear();lastFrame=0;}
    private static void finish(){
        var values=FRAMES.stream().sorted().toList();check(values.size()>20,"frame samples present");
        RealityMod.LOGGER.info("PEEK_TERRAIN_FRAMETIME {} frames={} medianMs={} p95Ms={}",measurement,values.size(),values.get(values.size()/2),values.get((int)(values.size()*.95)));
        measurement="";
    }
    private static int[] pixels(Minecraft mc){
        try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
            int x0=image.getWidth()*35/100,x1=image.getWidth()*65/100,y0=image.getHeight()*35/100,y1=image.getHeight()*65/100;
            var result=new int[(x1-x0)*(y1-y0)];int i=0;
            for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++)result[i++]=image.getPixelRGBA(x,y);
            return result;
        }
    }
    private static int[] fullPixels(){try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){var result=new int[image.getWidth()*image.getHeight()];for(int y=0,i=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)result[i++]=image.getPixelRGBA(x,y);return result;}}
    private static void compare(int[] actual){
        check(actual.length==reference.length,"same framebuffer size");double sum=0;int large=0;var shiftSum=new long[3];
        for(int i=0;i<actual.length;i++){
            int error=0;for(int shift=0;shift<24;shift+=8){int diff=(actual[i]>>shift&255)-(reference[i]>>shift&255);error+=Math.abs(diff);shiftSum[shift/8]+=diff;}
            sum+=error/3.0;if(error>72)large++;
        }
        double mean=sum/actual.length,fraction=(double)large/actual.length;
        RealityMod.LOGGER.info("PEEK_TERRAIN_COMPARE meanPixelError={} largeDifferenceFraction={} signedRGB={},{},{}",mean,fraction,shiftSum[0]/(double)actual.length,shiftSum[1]/(double)actual.length,shiftSum[2]/(double)actual.length);
        check(mean<1.5&&fraction<.005,"native/peek material pixels agree without blue contamination");
    }
    private static void shot(Minecraft mc,String label){Screenshot.grab(mc.gameDirectory,"peek-terrain-"+label+".png",mc.getMainRenderTarget(),message->{});}
    private static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
}
