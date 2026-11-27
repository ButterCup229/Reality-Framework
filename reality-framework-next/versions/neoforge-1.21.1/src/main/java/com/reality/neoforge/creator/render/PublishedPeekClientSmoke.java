package com.reality.neoforge.creator.render;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.content.ExternalEntityContentGameTests;

import com.google.gson.*;
import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.peek.*;
import com.reality.neoforge.client.render.block.ClientBlueprintBlocks;
import com.reality.neoforge.client.state.ClientEntityProjectionCache;
import com.reality.neoforge.entity.BlueprintEntityRuntime;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.*;
import java.util.*;

/** One opt-in client session in the existing CanvasQA world; excluded from the release JAR.
 * Checks real network, native dimensions and alternate-render copies, not creator/player usability. */
public final class PublishedPeekClientSmoke {
    private static final BlockPos WINDOW=new BlockPos(500,65,494),TARGET=new BlockPos(500,65,498);
    private static final BlockPos BUILDING=new BlockPos(499,65,497);
    private static java.nio.file.Path previousScenes;
    private static final VariableId SAN=VariableId.parse("entitycontent:san");
    private static int stage=-1,ticks;
    private static volatile Throwable failure;
    private static volatile boolean done;
    private static UUID entityId;
    private static JsonObject entityDocument;
    private static ItemStack source;
    private static CompoundTag entityData;
    private static float originalHealth;
    private static double originalSpeed;
    public static void tick(Minecraft mc){
        if(!Boolean.getBoolean("reality.publishedPeekSmoke"))return;
        if(failure!=null)throw new AssertionError("Published peek/body client QA failed",failure);
        if(++ticks>700)throw new AssertionError("Published peek/body timeout stage="+stage+"; "+PeekRenderer.status());
        if(stage==-1){stage=0;mc.options.framerateLimit().set(120);server(()->setup(mc));return;}
        if(!done||mc.getOverlay()!=null)return;
        // First-person windows are drawn on the held model. F1 would remove that model from the test.
        mc.options.hideGui=false;mc.player.setYRot(stage==0?-23:stage==3?180:0);mc.player.setXRot(stage==0?-13:2);
        if(ticks==120){var target=entity(mc);RealityMod.LOGGER.info("PUBLISHED_PEEK_CLIENT_WAIT stage={} active={} projected={} body={} view={} copies={}",stage,PublishedPeek.active(),projected(),target==null?"missing":target.getBbWidth()+"x"+target.getBbHeight()+" at "+target.position(),target==null?null:ClientEntityProjectionCache.get(target),read("com.reality.neoforge.client.peek.PeekEntities","copies"));shot(mc,"published-peek-check-"+stage);}
        if(stage==0){
            if(!PublishedPeek.active()||!projected()||!body(mc,1.2,2.4)||ticks<100)return;
            if(Boolean.getBoolean("reality.peekDeltaSmoke")){
                check(mc.getConnection().hasChannel(com.reality.neoforge.network.peek.PeekDeltaPayload.TYPE),"delta capability negotiated");
                check(((Number)read(PublishedPeek.class.getName(),"deltaRevision")).longValue()>1,"actual subscription deliveries received");
            }
            check(ClientBlueprintBlocks.visual(TARGET).is(Blocks.GLASS),"ordinary block view remains glass");
            var real=entity(mc);check(real!=null&&real.getType()==EntityType.PIG,"one real pig, no replacement entity");
            check(ClientEntityProjectionCache.get(real).disguise().isBlank()||ClientEntityProjectionCache.get(real).disguise().equals("minecraft:pig"),"ordinary observer is still a pig");
            var copies=(Map<?,?>)read("com.reality.neoforge.client.peek.PeekEntities","copies");
            if(!(copies.get(entityId) instanceof net.minecraft.world.entity.npc.Villager copy))return;
            check(copy.getVillagerData().getProfession()==net.minecraft.world.entity.npc.VillagerProfession.LIBRARIAN,"alternate native renderer keeps profession");
            check(((Number)read(PeekRenderer.class.getName(),"renderedFrames")).longValue()>0,"published pane actually rendered");
            check(aperture(ItemStack.class,new ItemStack(Blocks.GLASS))&&!aperture(ItemStack.class,new ItemStack(Blocks.DIRT)),"held glass transmits and held dirt is opaque");
            shot(mc,"published-peek-held");RealityMod.LOGGER.info("PUBLISHED_PEEK_CLIENT_HELD_PASS {}; shared body={}x{}",PeekRenderer.status(),real.getBbWidth(),real.getBbHeight());
            stage=1;ticks=0;server(()->{verifyServer();var p=player();p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);p.setItemInHand(InteractionHand.OFF_HAND,source.copy());p.containerMenu.broadcastChanges();});
        }else if(stage==1){
            if(!PublishedPeek.active()||ticks<35||mc.player.getOffhandItem().isEmpty()||!mc.player.getMainHandItem().isEmpty())return;
            check(projected(),"offhand still resolves alternate block");stage=2;ticks=0;
            server(()->{var p=player();p.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);p.containerMenu.broadcastChanges();});
        }else if(stage==2){
            // The actual client ray now selects the placed window, then selection survives looking away.
            if(!PublishedPeek.active()||ticks<60||!mc.player.getOffhandItem().isEmpty()||!Boolean.FALSE.equals(read(PeekSession.class.getName(),"hand")))return;
            if(!buildingProjected()){
                if(ticks==120)RealityMod.LOGGER.info("PEEK_BUILDING_WAIT enabled={} interested={} cached={}",
                        read(PeekBuildingCache.class.getName(),"enabled"),((List<?>)read(PeekBuildingCache.class.getName(),"interest")).size(),
                        ((Map<?,?>)read(PeekBuildingCache.class.getName(),"sections")).size());
                return;
            }
            check(mc.level.getBlockState(BUILDING).is(Blocks.STONE),"main world still shows original building phase");
            check(aperture(BlockPos.class,WINDOW)&&!aperture(BlockPos.class,BUILDING),"placed glass transmits and the solid building does not");
            check(projected(),"placed pane projects background");shot(mc,"published-peek-placed");stage=3;ticks=0;
        }else if(stage==3){
            if(Boolean.getBoolean("reality.peekDeltaSmoke")&&ticks==1)try{
                var field=PublishedPeek.class.getDeclaredField("deltaBaseline");field.setAccessible(true);field.set(null,null);
            }catch(ReflectiveOperationException e){throw new AssertionError(e);}
            if(ticks<40)return;check(PublishedPeek.active(),"turning away and forced baseline loss recover without deselecting source");
            stage=4;ticks=0;server(()->{verifyServer();entityDocument.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(0).getAsJsonObject().remove("sharedBody");ExternalContentDelivery.publish(player(),entityDocument,"entity-content");});
        }else if(stage==4){
            var nativeSize=EntityType.PIG.getDimensions();if(ticks<30||!body(mc,nativeSize.width(),nativeSize.height()))return;
            check(PublishedPeek.active(),"restoring shared body does not revoke unrelated window");stage=5;ticks=0;
            server(()->{verifyServer();var p=player();p.serverLevel().removeBlock(WINDOW,false);});
        }else if(stage==5){
            if(ticks<30||PublishedPeek.active())return;
            check(((Map<?,?>)read(PublishedPeek.class.getName(),"blocks")).isEmpty(),"revoked source clears projection cache");
            check(((Map<?,?>)read("com.reality.neoforge.client.peek.PeekEntities","copies")).isEmpty(),"revoked source releases render copies");
            stage=6;ticks=0;server(()->{verifyServer();var p=player();com.reality.neoforge.creator.building.BuildingSceneService.start(p.getServer(),previousScenes);p.serverLevel().removeBlock(BUILDING,false);p.serverLevel().removeBlock(TARGET,false);var real=p.serverLevel().getEntity(entityId);if(real!=null)real.discard();p.getInventory().clearContent();p.setGameMode(GameType.CREATIVE);});
        }else if(stage==6){
            mc.options.hideGui=false;RealityMod.LOGGER.info("PUBLISHED_PEEK_BODY_CLIENT_PASS main/offhand, placed window, turn-away persistence, target native renderer, shared size sync and restore, unchanged health/speed/SAN/NBT, source revocation, alternate building block and cache release; delta={} forced_resync={}",Boolean.getBoolean("reality.peekDeltaSmoke"),Boolean.getBoolean("reality.peekDeltaSmoke"));mc.stop();stage=7;
        }
    }
    private static void setup(Minecraft mc){
        var p=player();var level=p.serverLevel();p.connection.teleport(500.5,64,490.5,0,2);
        entityDocument=ExternalEntityContentGameTests.document();var root=entityDocument.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(0).getAsJsonObject();
        root.add("sharedBody",JsonParser.parseString("{\"mode\":\"custom\",\"width\":1.2,\"height\":2.4}"));ExternalContentDelivery.publish(p,entityDocument,"entity-content");
        var definition=ExternalContentCompiler.compile(entityDocument,"entity-content").entity();
        // Remove only this fixture's previous entities in the isolated test plot, including
        // leftovers from a failed run; otherwise native mob pushing invalidates the camera check.
        for(var previous:level.getEntitiesOfClass(LivingEntity.class,new net.minecraft.world.phys.AABB(480,63,480,540,80,540)))if(!(previous instanceof net.minecraft.world.entity.player.Player)&&previous.getPersistentData().hasUUID(BlueprintEntityRuntime.ID)&&previous.getPersistentData().getUUID(BlueprintEntityRuntime.ID).equals(definition.id()))previous.discard();
        var real=EntityType.PIG.create(level);check(real!=null,"pig constructed");real.setNoAi(true);real.setNoGravity(true);real.moveTo(501.5,64,498.5);real.getPersistentData().putUUID(BlueprintEntityRuntime.ID,definition.id());check(level.addFreshEntity(real),"pig spawned");entityId=real.getUUID();
        var optical=PublishedPeekGameTests.document();var paneNodes=optical.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes");
        for(var raw:paneNodes){var n=raw.getAsJsonObject();if(Set.of("root","block").contains(n.get("id").getAsString()))n.getAsJsonObject("props").addProperty("appearance","minecraft:glass");}
        ExternalContentDelivery.give(p,optical,"published-peek");source=p.getMainHandItem().copy();var item=BlueprintItem.definition(source,level).orElseThrow();
        for(var pos:List.of(WINDOW,TARGET)){level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());((BlueprintBlockEntity)level.getBlockEntity(pos)).initialize(item,item.placements().values().iterator().next(),source);level.sendBlockUpdated(pos,level.getBlockState(pos),level.getBlockState(pos),3);}
        RealityMod.getInstance().getHolderBridge().ofPlayer(p).set(SAN,50);p.setGameMode(GameType.SURVIVAL);
        installBuilding(p);
        entityData=real.getPersistentData().copy();originalHealth=real.getHealth();originalSpeed=real.getAttributeValue(Attributes.MOVEMENT_SPEED);
    }
    private static void installBuilding(ServerPlayer p){
        var level=p.serverLevel();var server=level.getServer();
        previousScenes=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        String id=UUID.randomUUID().toString(),phase=UUID.randomUUID().toString(),gate=UUID.randomUUID().toString();
        var point=new BuildingScene.Pos(BUILDING.getX(),BUILDING.getY(),BUILDING.getZ());
        var box=new BuildingScene.Box(point,point);
        var condition=new BuildingScene.Check(gate,"窗口值",0,"all",List.of(new BuildingScene.Condition("player",SAN.toString(),"<",20)));
        var flow=new BuildingScene.Flow(List.of(condition),List.of(
                new BuildingScene.Link(UUID.randomUUID().toString(),"root",gate),
                new BuildingScene.Link(UUID.randomUUID().toString(),gate,phase)));
        var cfg=new BuildingScene.Config(id,"窗口对照",level.dimension().location().toString(),box,Integer.MIN_VALUE,
                List.of(new BuildingScene.Phase(phase,"窗口内",0,"all",List.of(),box,false)),flow,false);
        level.setBlockAndUpdate(BUILDING,Blocks.STONE.defaultBlockState());
        var recording=BuildingScene.Recording.empty(cfg).edit("base",point,"minecraft:stone","minecraft:stone")
                .edit(phase,point,"minecraft:stone","minecraft:emerald_block").markInitialized("base").markInitialized(phase);
        var isolated=previousScenes.resolve("peek-building-"+id);
        try(var storage=new com.reality.common.creator.building.BuildingSceneStore(isolated)){
            var saved=storage.save(recording,0);storage.publish(id,saved.revision());
        }catch(java.io.IOException error){throw new AssertionError(error);}
        com.reality.neoforge.creator.building.BuildingSceneService.start(server,isolated);
        com.reality.neoforge.creator.building.BuildingSceneService.refresh(p);
    }
    private static boolean buildingProjected(){
        try{
            var clazz=Class.forName("com.reality.neoforge.client.peek.PeekSceneSnapshot");
            var capture=clazz.getDeclaredMethod("capture");capture.setAccessible(true);
            var visual=clazz.getDeclaredMethod("visual",BlockPos.class,net.minecraft.world.level.block.state.BlockState.class);visual.setAccessible(true);
            var actual=Minecraft.getInstance().level.getBlockState(BUILDING);
            return visual.invoke(capture.invoke(null),BUILDING,actual)==Blocks.EMERALD_BLOCK.defaultBlockState();
        }catch(ReflectiveOperationException error){throw new AssertionError(error);}
    }
    private static void verifyServer(){var p=player();var real=(LivingEntity)p.serverLevel().getEntity(entityId);check(real!=null,"original entity survives");check(real.getPersistentData().equals(entityData)&&real.getHealth()==originalHealth&&real.getAttributeValue(Attributes.MOVEMENT_SPEED)==originalSpeed,"view and dimensions never change real NBT, health or speed");check(RealityMod.getInstance().getPlayerStateManager().getPlayerStateService().get(p.getUUID()).orElseThrow().effectiveRaw(SAN).orElseThrow()==50,"real SAN remains 50");}
    private static LivingEntity entity(Minecraft mc){for(var e:mc.level.entitiesForRendering())if(e.getUUID().equals(entityId)&&e instanceof LivingEntity living)return living;return null;}
    private static boolean body(Minecraft mc,double width,double height){var e=entity(mc);return e!=null&&Math.abs(e.getBbWidth()-width)<.0001&&Math.abs(e.getBbHeight()-height)<.0001;}
    private static boolean projected(){var map=(Map<?,?>)read(PublishedPeek.class.getName(),"blocks");return map.get(TARGET)==Blocks.DIAMOND_BLOCK.defaultBlockState();}
    private static Object read(String type,String name){try{var field=Class.forName(type).getDeclaredField(name);field.setAccessible(true);return field.get(null);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static ServerPlayer player(){return Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");}
    private static void server(Runnable work){done=false;Minecraft.getInstance().getSingleplayerServer().execute(()->{try{work.run();}catch(Throwable error){failure=error;}finally{done=true;}});}
    private static boolean aperture(Class<?> parameter,Object value){
        try{
            var method=Class.forName("com.reality.neoforge.client.peek.PublishedMeshPeek").getDeclaredMethod("canSeeThrough",parameter);
            method.setAccessible(true);return (boolean)method.invoke(null,value);
        }catch(ReflectiveOperationException error){throw new AssertionError(error);}
    }
    private static void shot(Minecraft mc,String name){Screenshot.grab(mc.gameDirectory,name+".png",mc.getMainRenderTarget(),message->{});}
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    private PublishedPeekClientSmoke(){}
}
