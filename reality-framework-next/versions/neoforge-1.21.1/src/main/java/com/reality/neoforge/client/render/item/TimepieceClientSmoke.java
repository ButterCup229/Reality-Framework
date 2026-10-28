package com.reality.neoforge.client.render.item;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.animation.TimepieceItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;

/** Opt-in GPU smoke screen, separate run directory, excluded from playable JAR. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class TimepieceClientSmoke {
    private static boolean started;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if(!Boolean.getBoolean("reality.timepieceSmoke")||started)return;
        var mc=Minecraft.getInstance();
        if(mc.screen != null && mc.getOverlay()==null &&
                (mc.screen instanceof TitleScreen || mc.screen.getClass().getSimpleName().contains("Accessibility"))){
            RealityMod.LOGGER.info("Timepiece smoke entering from {}",mc.screen.getClass().getSimpleName());
            started=true;mc.setScreen(new Probe());
        }
    }
    private static final class Probe extends Screen {
        private final ItemStack stack=new ItemStack(RealityMod.TIMEPIECE.get());
        private int ticks,frames;
        private final float[][] minima=new float[3][5], maxima=new float[3][5];
        private final float[][] coreMin=new float[3][5], coreMax=new float[3][5];
        { for(var row:minima)java.util.Arrays.fill(row,Float.POSITIVE_INFINITY);
          for(var row:maxima)java.util.Arrays.fill(row,Float.NEGATIVE_INFINITY);
          for(var row:coreMin)java.util.Arrays.fill(row,Float.POSITIVE_INFINITY);
          for(var row:coreMax)java.util.Arrays.fill(row,Float.NEGATIVE_INFINITY); }
        Probe(){super(Component.literal("GeckoLib integration smoke"));}
        @Override public void tick(){
            ticks++;
            var item=RealityMod.TIMEPIECE.get();
            if(ticks==15||ticks==45||ticks==75){
                String clip=ticks==15?"open":ticks==45?"close":"activate";
                if(ticks==15||ticks==45) net.minecraft.world.item.component.CustomData.update(
                        net.minecraft.core.component.DataComponents.CUSTOM_DATA,stack,
                        tag->tag.putBoolean("reality:timepiece_open",ticks==15));
                var manager=item.getAnimatableInstanceCache().getManagerForId(GeoItem.getId(stack));
                manager.stopTriggeredAnimation(TimepieceItem.CONTROLLER,null);
                manager.tryTriggerAnimation(TimepieceItem.CONTROLLER,clip);
            }
            if(ticks==24||ticks==58) Screenshot.grab(minecraft.gameDirectory,"timepiece-v3-"+(ticks==24?"open":"closed")+".png",minecraft.getMainRenderTarget(),c->{});
            if(ticks==105){
                if(frames<30)throw new AssertionError("Not enough rendered frames");
                for(int phase=0;phase<3;phase++)for(int view=0;view<5;view++) {
                    float movement=maxima[phase][view]-minima[phase][view];
                    if(!(movement>.2f))throw new AssertionError("Bone did not animate phase="+phase+" view="+view+" range="+movement);
                    RealityMod.LOGGER.info("TIMEPIECE_BONE_MOTION phase={} view={} rangeRadians={}",phase,view,movement);
                    float coreMovement=coreMax[phase][view]-coreMin[phase][view];
                    if(!(coreMovement>.2f))throw new AssertionError("Core stopped during phase="+phase+" view="+view);
                    RealityMod.LOGGER.info("TIMEPIECE_CORE_MOTION phase={} view={} rangeRadians={}",phase,view,coreMovement);
                }
                Screenshot.grab(minecraft.gameDirectory,"timepiece-smoke.png",minecraft.getMainRenderTarget(),c->RealityMod.LOGGER.info("Timepiece screenshot: {}",c.getString()));
                RealityMod.LOGGER.info("TIMEPIECE_CLIENT_SMOKE_PASS frames={} GUI + first-person left/right + third-person left/right; open/close/activate",frames);
                minecraft.stop();
            }
        }
        @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float delta){
            graphics.fill(0,0,width,height,0xff16222c);
            graphics.drawString(font,"Timepiece V3 / gameplay reference / moving spherical core",12,12,0xffe6d5a4);
            if(GeoRenderProvider.of(stack).getGeoItemRenderer()==null)throw new AssertionError("Missing Geo renderer");
            var contexts=new ItemDisplayContext[]{ItemDisplayContext.GUI,ItemDisplayContext.FIRST_PERSON_LEFT_HAND,ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,ItemDisplayContext.THIRD_PERSON_LEFT_HAND,ItemDisplayContext.THIRD_PERSON_RIGHT_HAND};
            for(int i=0;i<contexts.length;i++){
                var pose=graphics.pose();pose.pushPose();pose.translate(width*(i+1)/6f,height*.55,150);pose.scale(70,-70,70);
                minecraft.getItemRenderer().renderStatic(stack,contexts[i],15728880,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,pose,graphics.bufferSource(),null,0);
                graphics.flush();pose.popPose();
                if(ticks>=15&&ticks<105){
                    int phase=ticks<45?0:ticks<75?1:2;
                    var model=((TimepieceRenderer)GeoRenderProvider.of(stack).getGeoItemRenderer()).getGeoModel();
                    var bone=model.getBone(phase==2?"pulse":"optics").orElseThrow();
                    float value=phase==2?bone.getRotZ():bone.getRotX();
                    minima[phase][i]=Math.min(minima[phase][i],value);
                    maxima[phase][i]=Math.max(maxima[phase][i],value);
                    float coreRotation=model.getBone("core_outer").orElseThrow().getRotY();
                    coreMin[phase][i]=Math.min(coreMin[phase][i],coreRotation);
                    coreMax[phase][i]=Math.max(coreMax[phase][i],coreRotation);
                }
            }
            frames++;
        }
    }
}
