package com.reality.neoforge.creator.building;

import com.google.gson.*;
import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import net.minecraft.client.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Opt-in isolated graphics/network check; never runs in a packaged client. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class BuildingInventoryClientSmoke {
    private static final BlockPos POS=new BlockPos(720,64,696);
    private static final String ID=UUID.randomUUID().toString();
    private static final int[] CAPACITIES={27,54,108};
    private static boolean opened,setup,done;private static volatile boolean ready;private static volatile Throwable failure;
    private static int settle,ticks;private static CompletableFuture<Void> check;private static JsonObject doc;
    private static CompletableFuture<Void> bindingCheck;
    private static Object call(Object owner,String method)throws Exception{return owner.getClass().getMethod(method).invoke(owner);}
    private static IItemHandlerModifiable slots(Object owner)throws Exception{return (IItemHandlerModifiable)call(owner,"getInventoryHandler");}
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static ServerPlayer actor(Minecraft mc){return mc.getSingleplayerServer().getPlayerList().getPlayerByName("BuildingQA");}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("reality.buildingInventorySmoke")||done)return;var mc=Minecraft.getInstance();
        try{
            require(mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("run-building-inventory-smoke"),"fixture directory");
            mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(5);mc.options.framerateLimit().set(60);
            if(!opened&&mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen&&mc.getOverlay()==null){opened=true;mc.createWorldOpenFlows().openWorld("BuildingContainersQA",()->{throw new AssertionError("missing isolated fixture");});}
            if(mc.player==null||mc.level==null)return;if(failure!=null)throw new AssertionError("server fixture",failure);
            if(!setup){setup=true;mc.getSingleplayerServer().execute(()->{try{setup(actor(mc));ready=true;}catch(Throwable error){failure=error;}});}
            if(!ready||++settle<100)return;
            int stage=ticks/120,phase=ticks++%120;
            if(stage==3){
                if(phase==0)mc.getSingleplayerServer().execute(()->{try{var player=actor(mc);var stack=new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("sophisticatedbackpacks:diamond_backpack")));com.reality.neoforge.compat.SophisticatedBuildingInventoryCompat.nativeIdentity(stack,true);player.setItemInHand(InteractionHand.MAIN_HAND,stack);}catch(Throwable error){failure=error;}});
                if(phase==20)com.reality.neoforge.client.editor.ExternalEditorClient.openNative("held",false);
                if(phase==65){var uri=com.reality.neoforge.client.editor.ExternalEditorClient.sessionUri();require(uri!=null,"authenticated editor opened for held native instance");bindingCheck=CompletableFuture.runAsync(()->{
                    try{var http=java.net.http.HttpClient.newHttpClient();var context=http.send(java.net.http.HttpRequest.newBuilder(uri.resolve("/api/context")).header("Authorization","Bearer "+uri.getFragment()).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());require(context.statusCode()==200,"context receipt");var receipt=JsonParser.parseString(context.body()).getAsJsonObject().getAsJsonObject("nativeSelection");require(receipt.get("itemId").getAsString().equals("sophisticatedbackpacks:diamond_backpack"),"native item selected over actual client/server channel");var body=new JsonObject();body.addProperty("kind","native");body.addProperty("operation","read");body.addProperty("id",receipt.get("id").getAsString());body.addProperty("revision",0);var applied=http.send(java.net.http.HttpRequest.newBuilder(uri.resolve("/api/instance")).header("Authorization","Bearer "+uri.getFragment()).header("Content-Type","application/json").PUT(java.net.http.HttpRequest.BodyPublishers.ofString(body.toString())).build(),java.net.http.HttpResponse.BodyHandlers.ofString());require(applied.statusCode()==200&&JsonParser.parseString(applied.body()).getAsJsonObject().get("id").getAsString().equals(receipt.get("id").getAsString()),"native selection reread through authenticated HTTP and game payloads");var refreshed=http.send(java.net.http.HttpRequest.newBuilder(uri.resolve("/api/context")).header("Authorization","Bearer "+uri.getFragment()).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());require(refreshed.statusCode()==200&&!JsonParser.parseString(refreshed.body()).getAsJsonObject().getAsJsonObject("nativeSelection").has("shared"),"context never exposes withdrawn public inventory setting");}catch(Exception error){throw new RuntimeException(error);}
                });}
                if(phase==110){require(bindingCheck!=null&&bindingCheck.isDone(),"binding bridge deadline");bindingCheck.join();check=mc.getSingleplayerServer().submit(()->{var player=actor(mc);require(player.getMainHandItem().getCount()==1&&com.reality.neoforge.creator.content.NativeObjectBindings.bound(player.serverLevel(),player.getMainHandItem()),"native hand unchanged and selected identity retained");});}
                return;
            }
            if(stage==4){check.join();done=true;RealityMod.LOGGER.info("BUILDING_SBP_CLIENT_PASS native menus 27/54/108, last-slot sync, actual client clicks, held binding and authenticated HTTP/game round trip");mc.stop();return;}
            if(phase==0)mc.getSingleplayerServer().execute(()->{try{open(actor(mc),POS.east(stage));}catch(Throwable error){failure=error;}});
            if(phase==35){require(mc.screen!=null&&mc.screen.getClass().getName().contains("BackpackScreen"),"native backpack screen: "+mc.screen);
                var inv=slots(call(mc.player.containerMenu,"getStorageWrapper"));require(inv.getSlots()==CAPACITIES[stage],"client native capacity");
                require(mc.player.containerMenu.getSlot(CAPACITIES[stage]-1).getItem().getCount()==9,"last slot synchronized");
                Screenshot.grab(mc.gameDirectory,"sbp-"+CAPACITIES[stage]+"-slots.png",mc.getMainRenderTarget(),message->{});
            }
            if(phase==45)mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId,CAPACITIES[stage]-1,0,ClickType.PICKUP,mc.player);
            if(phase==60){require(mc.player.containerMenu.getCarried().getCount()==9,"actual native client pickup");mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId,CAPACITIES[stage]-1,0,ClickType.PICKUP,mc.player);}
            if(phase==80)check=mc.getSingleplayerServer().submit(()->{try{
                var player=actor(mc);require(player.containerMenu.getSlot(CAPACITIES[stage]-1).getItem().getCount()==9,"server received native clicks");
                var nativeInv=slots(call(player.serverLevel().getBlockEntity(POS.east(stage)),"getBackpackWrapper"));require(nativeInv.getStackInSlot(nativeInv.getSlots()-1).getCount()==7,"original physical inventory unchanged");
                RealityMod.LOGGER.info("BUILDING_SBP_CLIENT_STAGE_PASS capacity={}",CAPACITIES[stage]);
            }catch(Exception error){throw new RuntimeException(error);}});
            if(phase==95){require(check!=null&&check.isDone(),"server inspection deadline");check.join();mc.player.closeContainer();}
        }catch(Throwable error){done=true;RealityMod.LOGGER.error("BUILDING_SBP_CLIENT_FAIL",error);mc.stop();}
    }
    private static void open(ServerPlayer player,BlockPos pos){
        var event=new PlayerInteractEvent.RightClickBlock(player,InteractionHand.MAIN_HAND,pos,new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false));
        BuildingSceneService.right(event);BuildingSceneService.isolatedContainer(event);require(event.isCanceled()&&event.getCancellationResult().consumesAction(),"RF native menu open");
    }
    private static JsonObject request(ServerPlayer player,String op)throws Exception{
        var json=new JsonObject();json.addProperty("operation","read");long revision=0;
        for(var raw:BuildingSceneService.execute(player,json,null).getAsJsonArray("entries")){var entry=raw.getAsJsonObject();if(entry.get("id").getAsString().equals(ID))revision=entry.get("revision").getAsLong();}
        json.addProperty("operation",op);json.addProperty("sceneId",ID);json.addProperty("cardId","base");json.addProperty("expectedRevision",revision);return json;
    }
    private static void setup(ServerPlayer player)throws Exception{
        var server=player.getServer();server.getPlayerList().op(player.getGameProfile());player.setGameMode(GameType.CREATIVE);
        BuildingSceneService.start(server,RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir().resolve("sbp-client-"+ID));
        var commands=player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        for(String command:List.of("fill 716 63 688 730 63 702 stone","fill 716 64 688 730 72 702 air","tp @s 720.5 64 693 0 25","time set noon","gamerule doMobSpawning false"))server.getCommands().performPrefixedCommand(commands,command);
        var cells=new LinkedHashMap<BlockPos,BuildingScene.Cell>();int index=0;
        for(String tier:List.of("backpack","iron_backpack","diamond_backpack")){
            var id=ResourceLocation.fromNamespaceAndPath("sophisticatedbackpacks",tier);var pos=POS.east(index++);var block=BuiltInRegistries.BLOCK.get(id);player.level().setBlockAndUpdate(pos,block.defaultBlockState());
            var entity=player.level().getBlockEntity(pos);entity.getClass().getMethod("setBackpack",ItemStack.class).invoke(entity,new ItemStack(BuiltInRegistries.ITEM.get(id)));
            var wrapper=call(entity,"getBackpackWrapper");wrapper.getClass().getMethod("setContentsUuid",UUID.class).invoke(wrapper,UUID.randomUUID());wrapper.getClass().getMethod("setPersistent",boolean.class).invoke(wrapper,true);
            var inv=slots(wrapper);inv.setStackInSlot(inv.getSlots()-1,new ItemStack(Items.GOLD_INGOT,7));cells.put(pos,new BuildingScene.Cell(net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(block.defaultBlockState())));
        }
        var box=new BuildingScene.Box(new BuildingScene.Pos(720,64,696),new BuildingScene.Pos(722,64,696));
        var config=new BuildingScene.Config(ID,"independent backpacks",player.level().dimension().location().toString(),box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true,false,"edit","card");
        doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
        BuildingSceneService.execute(player,request(player,"record"),doc);BuildingSceneService.recordCells(player,cells);
        for(int i=0;i<3;i++){open(player,POS.east(i));var inv=slots(call(player.containerMenu,"getStorageWrapper"));inv.setStackInSlot(inv.getSlots()-1,new ItemStack(Items.DIAMOND,9));player.closeContainer();}
        BuildingSceneService.execute(player,request(player,"publish"),doc);BuildingSceneService.flushPendingSaves();BuildingSceneService.execute(player,request(player,"stop"),null);
    }
}
