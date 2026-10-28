package com.reality.neoforge.client.peek;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.animation.TimepieceItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Opt-in real-world test in a disposable copy of the GameTest world; excluded from the release. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class TimepieceWorldSmoke {
    private static boolean started, setup;
    private static int ticks;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if(!Boolean.getBoolean("reality.timepieceWorldSmoke"))return;
        var mc=Minecraft.getInstance();
        if(!mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("run-timepiece-world-smoke"))throw new AssertionError("Unsafe smoke directory");
        mc.options.pauseOnLostFocus=false;
        if(!started && mc.screen instanceof TitleScreen && mc.getOverlay()==null) {
            started=true;
            mc.createWorldOpenFlows().openWorld("TimepieceQA",()->{throw new AssertionError("QA world did not load");});
        }
        if(mc.player==null||mc.level==null)return;
        if(!setup) {
            setup=true;
            mc.getSingleplayerServer().execute(()->{
                var server=mc.getSingleplayerServer();
                var player=server.getPlayerList().getPlayerByName("TimepieceQA");
                player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                var source=player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
                for(String command:java.util.List.of("tp @s 500 65 500 0 15","time set noon","weather clear",
                        "fill 480 63 480 520 63 520 minecraft:grass_block",
                        "fill 480 64 512 520 80 512 minecraft:dirt"))
                    server.getCommands().performPrefixedCommand(source,command);
                player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                player.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(RealityMod.TIMEPIECE.get()));
                player.inventoryMenu.broadcastChanges();
            });
        }
        ticks++;
        mc.player.setYRot(0);mc.player.setXRot(15);
        if(ticks==50)shot("baseline");
        if(ticks==60){PeekSession.startTimepiece(true);toggle();}
        if(ticks==250){
            check(TimepieceItem.isOpen(mc.player.getOffhandItem()),"native use opens offhand");
            check(PeekRenderer.timepieceTexture()>=0,"alternate framebuffer ready");
            var rect=PeekRenderer.timepieceRect;
            check(rect!=null && !rect.empty(),"animated aperture exists");
            var target=mc.getMainRenderTarget();
            check(rect.pixels()<target.width*(long)target.height*.65,"not a full-screen secondary scene");
            RealityMod.LOGGER.info("TIMEPIECE_WORLD_OPEN {}",PeekRenderer.status());shot("open-demo");
        }
        if(ticks==270)toggle();
        if(ticks==300){check(!TimepieceItem.isOpen(mc.player.getOffhandItem()),"second use closes");
            check(PeekRenderer.timepieceTexture()<0,"closed has no peek");shot("closed");}
        if(ticks==310)toggle();
        if(ticks==350){check(PeekRenderer.timepieceTexture()>=0,"reopen resumes preview");PeekSession.reset();}
        if(ticks==355)toggle();
        if(ticks==370)toggle();
        if(ticks==400){check(!PeekSession.enabled,"off remains disabled after reopening");shot("disabled");}
        if(ticks==410){
            PeekSession.startTimepiece(true);
            mc.getSingleplayerServer().execute(()->{
                var p=mc.getSingleplayerServer().getPlayerList().getPlayerByName("TimepieceQA");
                var stack=p.getOffhandItem();p.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
                p.setItemInHand(InteractionHand.MAIN_HAND,stack);p.inventoryMenu.broadcastChanges();
            });
        }
        if(ticks==500){shot("open-mainhand");check(PeekRenderer.timepieceTexture()>=0,"mainhand preview ready");
            RealityMod.LOGGER.info("TIMEPIECE_WORLD_SMOKE_PASS native offhand use, demo scene, cropped aperture, close/reopen/off");
            mc.stop();}
    }
    private static void toggle(){
        var mc=Minecraft.getInstance();mc.getSingleplayerServer().execute(()->{
            var player=mc.getSingleplayerServer().getPlayerList().getPlayerByName("TimepieceQA");
            var stack=player.getOffhandItem();player.gameMode.useItem(player,player.serverLevel(),stack,InteractionHand.OFF_HAND);
            player.releaseUsingItem();
        });
    }
    private static void shot(String name){var mc=Minecraft.getInstance();Screenshot.grab(mc.gameDirectory,
            "timepiece-"+name+".png",mc.getMainRenderTarget(),message->{});}
    private static void check(boolean result,String reason){if(!result)throw new AssertionError(reason);}
}
