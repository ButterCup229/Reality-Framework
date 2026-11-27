package com.reality.neoforge.creator.content;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.editor.ExternalEditorClient;
import com.reality.neoforge.client.state.ClientCreatorPermissionState;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;

/** Exercises the world and held-stack entry points in one isolated editor session. */
final class NativeHeldEditorSmoke {
    private static final List<String> ITEMS=cases();
    private static List<String> cases(){
        var ids=new java.util.ArrayList<>(List.of("studio-first","minecraft:stick","minecraft:stripped_spruce_log","reality:timepiece","reality:creator_tool"));
        String extra=System.getenv("F8_EDITOR_EXTRA_ITEM");
        if(extra!=null&&!extra.isBlank())ids.add(ResourceLocation.parse(extra).toString());
        ids.add("studio-last");
        return List.copyOf(ids);
    }
    private static java.net.URI opened;
    private static boolean wandUsed;
    private static int index,ticks;
    private static boolean requested,advertised,finished;
    private static CompletableFuture<Void> handReady;

    static void tick(Minecraft mc){
        if(finished)return;
        Path dir=mc.gameDirectory.toPath().toAbsolutePath().normalize();
        if(!dir.getFileName().toString().equals("run-external-canvas-smoke"))throw new IllegalStateException("Expected isolated F8 fixture");
        Path portal=dir.resolve("f8-editor-session.local"),result=dir.resolve("f8-editor-browser.done");
        try{
            if(++ticks>4800)throw new AssertionError("F8 browser timeout at "+ITEMS.get(index));
            String id=ITEMS.get(index);
            String item=id.startsWith("studio-")?"reality:creator_tool":id;
            if(handReady==null){
                // Suppress the OS launch only. The real key and the real UI button still call the production opener.
                var launcher=ExternalEditorClient.class.getDeclaredField("launchUri");launcher.setAccessible(true);
                launcher.set(null,(java.util.function.Consumer<java.net.URI>)(uri->opened=uri));
                Files.deleteIfExists(portal);Files.deleteIfExists(result);
                var server=mc.getSingleplayerServer();
                handReady=server.submit(()->{
                    var actor=server.getPlayerList().getPlayerByName("CanvasQA");
                    server.getPlayerList().op(actor.getGameProfile());actor.setGameMode(GameType.CREATIVE);
                    actor.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(item)).orElseThrow(()->new IllegalStateException("Missing isolated fixture item: "+item))));
                    actor.containerMenu.broadcastChanges();
                });
            }
            if(!handReady.isDone())return;
            handReady.join();
            if(!requested){
                if(!ClientCreatorPermissionState.getInstance().isCreator()||!BuiltInRegistries.ITEM.getKey(mc.player.getMainHandItem().getItem()).toString().equals(item))return;
                if(id.startsWith("studio-")){
                    if(!wandUsed){mc.setScreen(null);wandUsed=true;mc.player.getMainHandItem().use(mc.level,mc.player,InteractionHand.MAIN_HAND);return;}
                    if(!(mc.screen instanceof com.reality.neoforge.client.ui.player.RealityPlayerScreen screen))return;
                    var button=screen.children().stream().filter(net.minecraft.client.gui.components.Button.class::isInstance)
                            .map(net.minecraft.client.gui.components.Button.class::cast).filter(b->b.active&&b.getMessage().getString().equals("打开外部编辑器")).findFirst();
                    if(button.isEmpty())return;requested=true;button.get().onPress();mc.setScreen(null);
                }else{
                    mc.setScreen(null);requested=true;net.minecraft.client.KeyMapping.click(com.reality.neoforge.client.key.RealityKeyMappings.BIND_HELD_KEY.getKey());
                }
            }
            if(id.equals("reality:creator_tool")){
                // The wand opens the world editor on use. It is reserved from ordinary item binding.
                if(opened!=null)throw new AssertionError("The creator tool unexpectedly entered stack editing");
                if(!ExternalEditorClient.status().contains("请将要绑定的实物拿在主手"))return;
                RealityMod.LOGGER.info("F8_WAND_TOOL_GUARD_PASS");
            }else{
                if(opened!=null&&!advertised){
                    Files.writeString(portal,id+"\n"+opened);advertised=true;
                    RealityMod.LOGGER.info("F8_EDITOR_READY {}",id);
                }
                if(!advertised||!Files.exists(result))return;
                if(!Files.readString(result).equals("PASS "+id))throw new AssertionError("Browser failed for "+id);
            }
            Files.deleteIfExists(portal);Files.deleteIfExists(result);opened=null;wandUsed=false;
            if(++index==ITEMS.size()){
                PlayerFeedbackSmoke.verify(mc);finished=true;ExternalEditorClient.close();RealityMod.LOGGER.info("F8_EDITOR_GAME_PASS");mc.stop();
            }else{ticks=0;handReady=null;requested=false;advertised=false;}
        }catch(Exception|AssertionError error){
            finished=true;
            try{Files.deleteIfExists(portal);}catch(java.io.IOException ignored){}
            ExternalEditorClient.close();RealityMod.LOGGER.error("F8_EDITOR_GAME_FAIL",error);mc.stop();
        }
    }
    private NativeHeldEditorSmoke(){}
}
