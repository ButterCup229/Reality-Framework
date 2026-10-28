package com.reality.neoforge.creator.building;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.variables.ExternalVariableService;

import com.google.gson.*;
import com.reality.common.creator.building.BuildingScene;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.client.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Opt-in isolated native input, packet, light and chunk re-entry check. Never shipped. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class BuildingSceneClientSmoke {
    private static final BlockPos POS=new BlockPos(700,64,696),REFERENCE=POS.east(3);
    private static final VariableId YEAR=VariableId.parse("buildingsmoke:year"),VIEW=VariableId.parse("buildingsmoke:view");
    private static final String ID=UUID.randomUUID().toString();
    private static final String[] NAMES={"baseline-1000","item-to-1200","break-1200","place-dirt-1200","return-1000","return-1200","year-1300","break-1300","place-glass-1300","upload-1200","viewer-1300","disabled","enabled","away","chunk-return","server-light-refresh"};
    private static final String[] EXPECTED={"white_concrete","white_concrete","air","dirt","white_concrete","dirt","white_concrete","air","glass","dirt","glass","white_concrete","glass",null,"glass","glass"};
    private static boolean opened,setup,finished;private static volatile boolean ready;private static volatile Throwable failure;private static int settle,ticks,failures;
    private static JsonObject document;private static CompletableFuture<String> inspection;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("reality.buildingSceneSmoke")||finished)return;var mc=Minecraft.getInstance();
        try{
            if(!mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("run-building-scene-smoke"))throw new AssertionError("Unsafe test directory");
            mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(5);mc.options.framerateLimit().set(60);
            if(!opened&&mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen&&mc.getOverlay()==null){opened=true;mc.createWorldOpenFlows().openWorld("BuildingQA",()->{throw new AssertionError("Isolated fixture world missing");});}
            if(mc.player==null||mc.level==null)return;if(failure!=null)throw new AssertionError("Server fixture failed",failure);
            if(!setup){setup=true;mc.getSingleplayerServer().execute(()->{try{setup(actor(mc));ready=true;}catch(Throwable error){failure=error;}});}
            if(!ready||++settle<80)return;
            int stage=ticks/120,phase=ticks++%120;
            if(stage>=NAMES.length){finished=true;RealityMod.LOGGER.info("BUILDING_SCENE_CLIENT_{} failures={}",failures==0?"PASS":"FAIL",failures);mc.stop();return;}
            if(phase==0){mc.setScreen(null);mc.getSingleplayerServer().execute(()->{try{prepare(actor(mc),stage);}catch(Throwable error){failure=error;}});}
            if(phase<30&&stage!=13)aim(mc,stage==1?new Vec3(700.5,90,696.5):stage==3||stage==8?new Vec3(700.5,64,696.5):new Vec3(700.5,64.5,696));
            if(phase==30&&Set.of(1,2,3,7,8).contains(stage)){
                BlockPos expected=stage==1?null:stage==3||stage==8?POS.below():POS;
                if(expected!=null&&(!(mc.hitResult instanceof BlockHitResult h)||h.getType()!=HitResult.Type.BLOCK||!h.getBlockPos().equals(expected)))throw new AssertionError("Wrong test aim at "+NAMES[stage]+": "+mc.hitResult);
                if(expected==null&&mc.hitResult.getType()!=HitResult.Type.MISS)throw new AssertionError("Item must be used in air");
                KeyMapping.click((stage==2||stage==7?mc.options.keyAttack:mc.options.keyUse).getKey());
            }
            if(phase==85){inspection=mc.getSingleplayerServer().submit(()->{
                var p=actor(mc);if(stage==13)return "away";
                if(!p.level().getBlockState(POS).is(Blocks.WHITE_CONCRETE))throw new AssertionError("Real world was modified by recorded input");
                if(stage==1&&RealityMod.getInstance().getHolderBridge().ofLevel(p.level()).get(YEAR)!=1200)throw new AssertionError("Native item did not change world value");
                return BuiltInRegistries.BLOCK.getKey(BuildingSceneService.visual(p,POS,p.level().getBlockState(POS)).getBlock()).toString();
            });}
            if(phase==100){
                if(!inspection.isDone())throw new AssertionError("Server check timeout");String server=inspection.join();if(stage==13)return;
                String actual=BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(POS).getBlock()).toString(),expected="minecraft:"+EXPECTED[stage];boolean ok=server.equals(expected)&&actual.equals(expected);
                int sky=mc.level.getBrightness(LightLayer.SKY,POS),reference=mc.level.getBrightness(LightLayer.SKY,REFERENCE);if(EXPECTED[stage].equals("glass"))ok&=sky==reference;
                if(!ok)failures++;RealityMod.LOGGER.info("BUILDING_SCENE_CLIENT_RESULT stage={} ok={} expected={} server={} client={} sky={} reference={}",NAMES[stage],ok,expected,server,actual,sky,reference);
                mc.player.displayClientMessage(Component.literal("QA "+NAMES[stage]+" | "+actual+" | sky="+sky+" | "+(ok?"PASS":"FAIL")),true);
            }
            if(phase==108&&stage!=13)Screenshot.grab(mc.gameDirectory,"building-"+NAMES[stage]+".png",mc.getMainRenderTarget(),m->{});
        }catch(Throwable error){finished=true;RealityMod.LOGGER.error("BUILDING_SCENE_CLIENT_FAIL",error);mc.stop();}
    }
    private static ServerPlayer actor(Minecraft mc){return mc.getSingleplayerServer().getPlayerList().getPlayerByName("BuildingQA");}
    private static void aim(Minecraft mc,Vec3 at){var d=at.subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));}
    private static JsonObject request(String operation){var r=new JsonObject();r.addProperty("operation",operation);r.addProperty("sceneId",ID);return r;}
    private static JsonObject operate(ServerPlayer p,String operation)throws Exception{var r=request(operation);if(Set.of("record","publish","enable").contains(operation)){long revision=0;for(var e:BuildingSceneService.execute(p,request("read"),null).getAsJsonArray("entries"))if(e.getAsJsonObject().get("id").getAsString().equals(ID))revision=e.getAsJsonObject().get("revision").getAsLong();r.addProperty("expectedRevision",revision);}return r;}
    private static void prepare(ServerPlayer p,int stage)throws Exception{
        var bridge=RealityMod.getInstance().getHolderBridge();
        if(stage==2)p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.DIRT));
        if(stage==4)bridge.ofLevel(p.level()).set(YEAR,1000);
        if(stage==5||stage==9)bridge.ofLevel(p.level()).set(YEAR,1200);
        if(stage==6)bridge.ofLevel(p.level()).set(YEAR,1300);
        if(stage==7)p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.GLASS));
        if(stage==9)BuildingSceneService.execute(p,operate(p,"publish"),document);
        if(stage==10)bridge.ofPlayer(p).set(VIEW,2);
        if(stage==11||stage==12){var r=operate(p,"enable");r.addProperty("enabled",stage==12);BuildingSceneService.execute(p,r,document);}
        if(stage==13||stage==14)p.teleportTo(p.serverLevel(),stage==13?2000.5:700.5,64,stage==13?2000:693,Set.of(),0,25);
        if(stage==15)p.connection.send(new ClientboundLightUpdatePacket(new ChunkPos(POS),p.serverLevel().getLightEngine(),null,null));
    }
    private static void setup(ServerPlayer p)throws Exception{
        var server=p.getServer();server.getPlayerList().op(p.getGameProfile());p.setGameMode(GameType.CREATIVE);p.getInventory().clearContent();
        var source=p.createCommandSourceStack().withPermission(4).withSuppressedOutput();for(var command:List.of("fill 696 63 688 706 63 702 stone","fill 696 64 688 706 73 702 air","time set noon","weather clear","gamerule doMobSpawning false","tp @s 700.5 64 693 0 25"))server.getCommands().performPrefixedCommand(source,command);
        p.level().setBlockAndUpdate(POS,Blocks.WHITE_CONCRETE.defaultBlockState());p.level().setBlockAndUpdate(REFERENCE,Blocks.GLASS.defaultBlockState());
        var phases=new ArrayList<BuildingScene.Phase>();for(int year:List.of(1000,1200,1300)){var conditions=new ArrayList<BuildingScene.Condition>();conditions.add(new BuildingScene.Condition("world",YEAR.toString(),"==",year));if(year==1300)conditions.add(new BuildingScene.Condition("player",VIEW.toString(),">=",2));phases.add(new BuildingScene.Phase(UUID.randomUUID().toString(),year+" 年",year==1300?20:10,"any",conditions));}
        var config=new BuildingScene.Config(ID,"年代建筑",p.level().dimension().location().toString(),new BuildingScene.Box(new BuildingScene.Pos(698,64,695),new BuildingScene.Pos(702,70,700)),BuildingScene.LOWEST_PRIORITY,phases);
        document=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[{"id":"buildingsmoke:year","name":"年代","domain":"world","initial":1000},{"id":"buildingsmoke:view","name":"个人视角","domain":"player","initial":0}],"buildingScenes":[],"canvas":{"boards":[{"id":"year-control","name":"年代控制","nodes":[{"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},{"id":"click","type":"function","ability":"use","parentId":"root","enabled":true,"params":{}},{"id":"effect","type":"effect","effect":"add","target":"world","ref":"buildingsmoke:year","value":200}],"edges":[{"from":"root","to":"click","port":"next","mount":true},{"from":"click","to":"effect","port":"next"}]}]}}}
          }
          """).getAsJsonObject();document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
        ExternalContentDelivery.give(p,document,"year-control");ExternalVariableService.execute(p,document,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());var bridge=RealityMod.getInstance().getHolderBridge();bridge.ofLevel(p.level()).set(YEAR,1000);bridge.ofPlayer(p).set(VIEW,0);
        BuildingSceneService.execute(p,operate(p,"record"),document);
    }
}
