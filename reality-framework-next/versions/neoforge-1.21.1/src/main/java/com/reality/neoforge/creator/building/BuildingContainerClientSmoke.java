package com.reality.neoforge.creator.building;

import com.reality.neoforge.creator.variables.ExternalVariableService;
import com.google.gson.*;
import com.reality.common.creator.building.BuildingScene;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.client.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Native shared chest and ticking furnace remain untouched while the structure changes. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class BuildingContainerClientSmoke {
    private static final BlockPos POS=new BlockPos(720,64,696),WALL=POS.east(2);
    private static final VariableId VIEW=VariableId.parse("buildingfunctionsmoke:view");
    private static final String ID=UUID.randomUUID().toString();
    private static final String[] NAMES={"open-original","take-half","switch-open","reopen-other-state","disable-open","enable-open","return-state","machine-running"};
    private static final String[] WALLS={"dirt","dirt","glass","glass","stone","glass","dirt","dirt"};
    private static boolean opened,setup,done;private static volatile boolean ready;private static volatile Throwable failure;private static int settle,ticks,failures;
    private static JsonObject doc;private static CompletableFuture<String> inspection;private static ChestBlockEntity original;
    @SubscribeEvent public static void tick(ClientTickEvent.Post e){
        if(!Boolean.getBoolean("reality.buildingContainerSmoke")||done)return;var mc=Minecraft.getInstance();
        try{
            if(!mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("run-building-container-smoke"))throw new AssertionError("Unsafe fixture directory");
            mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(5);mc.options.framerateLimit().set(60);
            if(!opened&&mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen&&mc.getOverlay()==null){opened=true;mc.createWorldOpenFlows().openWorld("BuildingContainersQA",()->{throw new AssertionError("Missing fixture world");});}
            if(mc.player==null||mc.level==null)return;if(failure!=null)throw new AssertionError("Server fixture",failure);
            mc.mouseHandler.releaseMouse();
            if(!setup){setup=true;mc.getSingleplayerServer().execute(()->{try{setup(actor(mc));ready=true;}catch(Throwable error){failure=error;}});}
            if(!ready||++settle<80)return;int stage=ticks/90,phase=ticks++%90;
            if(stage>=NAMES.length){done=true;RealityMod.LOGGER.info("BUILDING_FUNCTIONAL_CLIENT_{} failures={}",failures==0?"PASS":"FAIL",failures);mc.stop();return;}
            if(phase==0)mc.getSingleplayerServer().execute(()->{try{prepare(actor(mc),stage);}catch(Throwable error){failure=error;}});
            if(mc.screen==null){var d=new Vec3(720.5,64.5,696).subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));}
            if(phase==25){
                if(stage==0||stage==3){if(mc.screen!=null||!(mc.hitResult instanceof BlockHitResult hit)||hit.getType()!=HitResult.Type.BLOCK||!hit.getBlockPos().equals(POS))throw new AssertionError("Wrong native chest aim: "+mc.hitResult);KeyMapping.click(mc.options.keyUse.getKey());}
                if(stage==1){if(!(mc.player.containerMenu instanceof ChestMenu))throw new AssertionError("Native chest menu not open");mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId,0,1,ClickType.PICKUP,mc.player);}
            }
            if(phase==60)inspection=mc.getSingleplayerServer().submit(()->{
                var p=actor(mc);if(p.serverLevel().getBlockEntity(POS)!=original)throw new AssertionError("Original chest instance replaced");
                if(!p.serverLevel().getChunkAt(WALL).getBlockState(WALL).is(Blocks.STONE))throw new AssertionError("Real wall changed");
                if(stage==7&&((FurnaceBlockEntity)p.serverLevel().getBlockEntity(POS.east())).getItem(2).isEmpty())throw new AssertionError("Native furnace did not continue smelting");
                String wall=BuiltInRegistries.BLOCK.getKey(BuildingSceneService.visual(p,WALL,p.level().getBlockState(WALL)).getBlock()).getPath();int slot=p.containerMenu instanceof ChestMenu?p.containerMenu.getSlot(0).getItem().getCount():-1;
                if(slot!=original.getItem(0).getCount())throw new AssertionError("Menu is not the original shared inventory");return wall+":"+slot;
            });
            if(phase==72){
                if(!inspection.isDone())throw new AssertionError("Server fixture timeout");String server=inspection.join(),client=BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(WALL).getBlock()).getPath()+":"+(mc.player.containerMenu instanceof ChestMenu?mc.player.containerMenu.getSlot(0).getItem().getCount():-1),expected=WALLS[stage]+":"+(stage==0?8:4);
                boolean pass=server.equals(expected)&&client.equals(expected)&&mc.level.getBlockEntity(POS) instanceof ChestBlockEntity;
                if(!pass)failures++;RealityMod.LOGGER.info("BUILDING_FUNCTIONAL_CLIENT_RESULT stage={} ok={} server={} client={} expected={}",NAMES[stage],pass,server,client,expected);mc.player.displayClientMessage(Component.literal("QA "+NAMES[stage]+" "+(pass?"PASS":"FAIL")),true);
            }
            if(phase==80)Screenshot.grab(mc.gameDirectory,"building-shared-"+NAMES[stage]+".png",mc.getMainRenderTarget(),m->{});
        }catch(Throwable error){done=true;RealityMod.LOGGER.error("BUILDING_FUNCTIONAL_CLIENT_FAIL",error);mc.stop();}
    }
    private static ServerPlayer actor(Minecraft mc){return mc.getSingleplayerServer().getPlayerList().getPlayerByName("BuildingQA");}
    private static JsonObject request(ServerPlayer p,String op)throws Exception{var r=new JsonObject();r.addProperty("operation","read");long revision=0;for(var e:BuildingSceneService.execute(p,r,null).getAsJsonArray("entries"))if(e.getAsJsonObject().get("id").getAsString().equals(ID))revision=e.getAsJsonObject().get("revision").getAsLong();r.addProperty("operation",op);r.addProperty("sceneId",ID);r.addProperty("expectedRevision",revision);return r;}
    private static void prepare(ServerPlayer p,int stage)throws Exception{
        if(stage==2)RealityMod.getInstance().getHolderBridge().ofPlayer(p).set(VIEW,1);
        if(stage==3)p.closeContainer();
        if(stage==4||stage==5){var r=request(p,"enable");r.addProperty("enabled",stage==5);BuildingSceneService.execute(p,r,doc);}
        if(stage==6)RealityMod.getInstance().getHolderBridge().ofPlayer(p).set(VIEW,0);
    }
    private static void setup(ServerPlayer p)throws Exception{
        var server=p.getServer();server.getPlayerList().op(p.getGameProfile());p.setGameMode(GameType.CREATIVE);p.getInventory().clearContent();var source=p.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        for(int x=716>>4;x<=730>>4;x++)for(int z=688>>4;z<=702>>4;z++)p.serverLevel().getChunk(x,z);
        for(var c:List.of("fill 716 63 688 730 63 702 stone","fill 716 64 688 730 72 702 air","time set noon","weather clear","gamerule doMobSpawning false","tp @s 720.5 64 693 0 25"))server.getCommands().performPrefixedCommand(source,c);
        p.level().setBlockAndUpdate(POS,Blocks.CHEST.defaultBlockState());p.level().setBlockAndUpdate(POS.east(),Blocks.FURNACE.defaultBlockState());p.level().setBlockAndUpdate(WALL,Blocks.STONE.defaultBlockState());
        original=(ChestBlockEntity)p.level().getBlockEntity(POS);original.setItem(0,new ItemStack(Items.DIAMOND,8));var furnace=(FurnaceBlockEntity)p.level().getBlockEntity(POS.east());furnace.setItem(0,new ItemStack(Items.RAW_IRON,3));furnace.setItem(1,new ItemStack(Items.COAL,2));
        var config=new BuildingScene.Config(ID,"功能方块不随建筑变化",p.level().dimension().location().toString(),new BuildingScene.Box(new BuildingScene.Pos(720,64,696),new BuildingScene.Pos(722,64,696)),BuildingScene.LOWEST_PRIORITY,List.of(new BuildingScene.Phase(UUID.randomUUID().toString(),"另一状态",10,"all",List.of(new BuildingScene.Condition("player",VIEW.toString(),">=",1)))));
        doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[{\"id\":\"buildingfunctionsmoke:view\",\"name\":\"测试视角\",\"domain\":\"player\",\"initial\":0}],\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));ExternalVariableService.execute(p,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());
        var holder=RealityMod.getInstance().getHolderBridge().ofPlayer(p);holder.set(VIEW,0);BuildingSceneService.execute(p,request(p,"capture"),doc);BuildingSceneService.execute(p,request(p,"record"),doc);BuildingSceneService.record(p,WALL,Blocks.DIRT.defaultBlockState());holder.set(VIEW,1);BuildingSceneService.record(p,WALL,Blocks.GLASS.defaultBlockState());holder.set(VIEW,0);BuildingSceneService.execute(p,request(p,"publish"),doc);p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
    }
}
