package com.reality.neoforge.client.peek;

import com.reality.neoforge.RealityMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.util.concurrent.CompletableFuture;

/** Opt-in isolated CanvasQA lifecycle; never shipped. */
public final class PeekIrisLifecycleSmoke {
    private static int step,ticks,total;
    private static Object original;
    private static CompletableFuture<?> reload;
    private static long handDraws;
    static boolean injectFailure;
    static void checkpoint(){if(injectFailure){injectFailure=false;throw new IllegalStateException("QA_EXPECTED_SECONDARY_VIEW_FAILURE");}}
    static void tick(Minecraft mc){
        if(++total>1800)throw new AssertionError("Iris lifecycle timeout step="+step);
        if(mc.getOverlay()!=null)return;
        ticks++;mc.player.setYRot(0);mc.player.setXRot(0);
        if(step==0&&ticks==30){
            mc.options.hideGui=true;mc.options.bobView().set(false);mc.options.enableVsync().set(false);mc.options.framerateLimit().set(120);
            PeekSession.start(true,false);next();
        }else if(step==1&&ticks>=90){
            check(PeekSession.enabled&&PeekIrisPipeline.enabled(),"shader window stays active");
            original=read(PeekIrisPipeline.class,"pipeline");check(original!=null&&((Number)read(PeekIrisPipeline.class,"shadowFrames")).longValue()>0,"independent shadows actually run");
            check(!((java.util.Map<?,?>)read(PeekEntities.class,"copies")).isEmpty(),"real entity proxy rendered");
            check(!((java.util.Map<?,?>)read(PeekBlockEntities.class,"copies")).isEmpty(),"native special block proxy rendered");
            mc.getWindow().setWindowed(960,540);next();
        }else if(step==2&&ticks>=60){
            var target=(com.mojang.blaze3d.pipeline.RenderTarget)read(PeekRenderer.class,"target");
            check(target.width==mc.getMainRenderTarget().width&&target.height==mc.getMainRenderTarget().height,"secondary target resizes with actual framebuffer");
            shot(mc,"resized");reload=mc.reloadResourcePacks();next();
        }else if(step==3&&ticks>=60&&reload.isDone()){
            reload.join();check(PeekSession.enabled&&read(PeekIrisPipeline.class,"pipeline")!=null,"resource reload recovers secondary pipeline");
            toggle(mc,false);next();
        }else if(step==4&&ticks>=60){
            check(!PeekIrisPipeline.enabled()&&PeekSession.enabled,"shader OFF returns to native peek without losing source");
            shot(mc,"native-fallback");toggle(mc,true);next();
        }else if(step==5&&ticks>=90){
            check(PeekIrisPipeline.enabled()&&PeekSession.enabled&&read(PeekIrisPipeline.class,"pipeline")!=original,"shader ON creates fresh independent targets");
            shot(mc,"shaders-restored");mc.options.hideGui=false;
            var server=mc.getSingleplayerServer();server.execute(()->{
                var player=server.getPlayerList().getPlayer(mc.player.getUUID());var item=new ItemStack(RealityMod.TIMEPIECE.get());
                CustomData.update(DataComponents.CUSTOM_DATA,item,data->data.putBoolean("reality:timepiece_open",true));
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,item);player.containerMenu.broadcastChanges();
            });
            handDraws=((Number)read(PeekHandOverlay.class,"draws")).longValue();PeekSession.startTimepiece(false);next();
        }else if(step==6&&ticks>=120){
            check(PeekSession.timepieceVisible(),"open timepiece remains visible");
            check(((Number)read(PeekHandOverlay.class,"draws")).longValue()>handDraws+5,"hand aperture actually composited after Iris final pass");
            shot(mc,"timepiece");RealityMod.LOGGER.info("PEEK_IRIS_LIFECYCLE_PASS resize, resource reload, shader OFF/ON, entity/special-block shadows, deferred hand aperture");
            injectFailure=true;next();
        }else if(step==7&&ticks>=25){
            check(!injectFailure&&!PeekSession.enabled,"injected rendering failure disables only peek");
            check(read(PeekIrisPipeline.class,"pipeline")==null&&!PeekIrisPipeline.active(),"failure releases secondary pipeline and reentrancy guard");
            var manager=invoke("net.irisshaders.iris.Iris","getPipelineManager");var main=invoke(manager,"getPipelineNullable");
            check(main!=null,"normal shader pipeline survives");
            shot(mc,"failure-main-intact");RealityMod.LOGGER.info("PEEK_IRIS_RECOVERY_PASS injected exception, main view survives, secondary resources released");
            mc.getWindow().setWindowed(1280,720);mc.stop();next();
        }
    }
    private static void toggle(Minecraft mc,boolean enabled){try{Class.forName("net.irisshaders.iris.Iris").getMethod("toggleShaders",Minecraft.class,boolean.class).invoke(null,mc,enabled);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static Object invoke(Object target,String name){try{var type=target instanceof String s?Class.forName(s):target.getClass();return type.getMethod(name).invoke(target instanceof String?null:target);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static Object read(Class<?> type,String name){try{var field=type.getDeclaredField(name);field.setAccessible(true);return field.get(null);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static void next(){step++;ticks=0;}
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static void shot(Minecraft mc,String label){Screenshot.grab(mc.gameDirectory,"peek-lifecycle-"+label+".png",mc.getMainRenderTarget(),ignored->{});}
    private PeekIrisLifecycleSmoke(){}
}
