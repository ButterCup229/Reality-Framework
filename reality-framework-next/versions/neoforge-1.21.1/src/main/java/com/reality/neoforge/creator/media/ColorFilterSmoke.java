package com.reality.neoforge.creator.media;

import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.media.CanvasScreenEffect;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.media.ClientMediaPlayback;
import com.reality.neoforge.network.creator.MediaPlaybackPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import java.util.UUID;

/** Reads the actual graded world framebuffer before GUI rendering in an isolated client. */
@EventBusSubscriber(modid="reality", value=Dist.CLIENT)
public final class ColorFilterSmoke {
    private static final String SOURCE = "filter-qa";
    private static final long start = System.nanoTime();
    private static int stage, ticks;
    private static boolean done, coloredOverlay;
    private static long report;

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("reality.filterSmoke") || done) return;
        var mc = Minecraft.getInstance();
        if (!mc.gameDirectory.toPath().toAbsolutePath().normalize().endsWith("run-color-filter-smoke"))
            throw new AssertionError("isolated directory required");
        if (System.nanoTime()-start > 180_000_000_000L) throw new AssertionError("filter smoke timed out at " + stage);
        mc.options.pauseOnLostFocus = false;
        if (System.nanoTime()>report) {
            report=System.nanoTime()+15_000_000_000L;
            RealityMod.LOGGER.info("FILTER_WAIT stage={} ticks={} screen={} world={}",stage,ticks,
                    mc.screen==null ? "-" : mc.screen.getClass().getSimpleName(),mc.level!=null);
        }
        if (mc.level != null && mc.screen == null) ticks++;
    }

    @SubscribeEvent public static void sample(RenderGuiEvent.Pre event) throws Exception {
        if (!Boolean.getBoolean("reality.filterSmoke") || done || ticks < (stage==0 ? 45 : 12)) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.screen != null || mc.getOverlay()!=null) return;
        if (stage==1 && !coloredOverlay) return;
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            long chroma=0, red=0, other=0; int samples=0;
            for (int y=image.getHeight()/8; y<image.getHeight()*7/8; y+=8) {
                for (int x=image.getWidth()/8; x<image.getWidth()*7/8; x+=8) {
                    int p=image.getPixelRGBA(x,y), r=p&255, g=p>>8&255, b=p>>16&255;
                    chroma+=Math.max(Math.max(r,g),b)-Math.min(Math.min(r,g),b);
                    red+=r; other+=g+b; samples++;
                }
            }
            RealityMod.LOGGER.info("FILTER_PIXEL stage={} samples={} chroma={} red={} greenBlue={}", stage,samples,chroma,red,other);
            boolean valid = switch(stage) {
                case 0, 3 -> chroma > 2L*samples;
                case 1 -> chroma <= samples && red > 3L*samples;
                case 2 -> other <= samples && red > 3L*samples;
                default -> false;
            };
            if (!valid) throw new AssertionError("unexpected filter pixels at stage " + stage);
        }
        if (stage==0 && Boolean.getBoolean("reality.expectShader")) {
            var api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            if (!Boolean.TRUE.equals(api.getMethod("isShaderPackInUse").invoke(api.getMethod("getInstance").invoke(null))))
                throw new AssertionError("shader pack not active");
        }
        if (stage==0 || stage==1) {
            var screen = new CanvasScreenEffect("filter", false, 1, null, 0,100,0,1,
                    stage==0 ? 0xffffff : 0xff0000, 20,"none",4,0,0,0, stage==0 ? 0d : 1d);
            var action = new CanvasMediaAction("screen","","","replace","test",0,false,0,0,100,100,1,"cover",120,screen);
            ClientMediaPlayback.accept(new MediaPlaybackPayload(UUID.randomUUID(),SOURCE,"play",action));
            if (stage==0) {
                var edge=new CanvasScreenEffect("vignette",false,1,null,0,100,0,1,
                        0x7f22cc,20,"none",4,0,0,0);
                var overlay=new CanvasMediaAction("screen","","","replace","fear",0,false,0,0,100,100,1,"cover",120,edge);
                ClientMediaPlayback.accept(new MediaPlaybackPayload(UUID.randomUUID(),SOURCE,"play",overlay));
            }
        } else if (stage==2) {
            ClientMediaPlayback.accept(new MediaPlaybackPayload(UUID.randomUUID(),SOURCE,"stop_source",null));
        } else {
            done=true;
            RealityMod.LOGGER.info("COLOR_FILTER_CLIENT_PASS shader={} baseline grayscale colored HUD overlay tint stop/restore",Boolean.getBoolean("reality.expectShader"));
            mc.stop();
        }
        stage++;
        ticks=0;
    }

    @SubscribeEvent public static void afterHud(RenderGuiEvent.Post event) {
        if (!Boolean.getBoolean("reality.filterSmoke") || stage!=1 || coloredOverlay || ticks<3) return;
        event.getGuiGraphics().flush();
        try(var scene=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            int p=scene.getPixelRGBA(4,4);
            coloredOverlay=Math.abs((p & 255)-127)<8 && Math.abs((p>>8 & 255)-34)<8 && Math.abs((p>>16 & 255)-204)<8;
        }
    }
}
