package com.reality.neoforge.creator.building;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Requires the real local Axiom + Connector + Forgified Fabric API in run-axiom-test/mods. */
@GameTestHolder("reality_axiom_native_qa") @PrefixGameTestTemplate(false)
public final class AxiomNativeGameTests {
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    @SuppressWarnings("unchecked")
    @GameTest(template="empty",timeoutTicks=200)
    public static void actual_axiom_packets_route_into_card(GameTestHelper h)throws Exception{
        check(net.neoforged.fml.ModList.get().isLoaded("axiom"),"real Axiom must be loaded, not an API fixture");
        var level=h.getLevel();var server=level.getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var off=ExternalEditorGameTests.onlineForTest(server,a);
        Object axiomServer=Class.forName("com.moulberry.axiom.hooks.MinecraftServerExt").getMethod("axiom$getAxiomServer").invoke(server);
        var active=(Set<UUID>)axiomServer.getClass().getField("activeAxiomPlayers").get(axiomServer);active.add(a.getUUID());
        String id=UUID.randomUUID().toString();var pos=h.absolutePos(new BlockPos(2,2,2));a.setPos(Vec3.atCenterOf(pos));
        var box=new BuildingScene.Box(new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ()),new BuildingScene.Pos(pos.getX()+15,pos.getY()+15,pos.getZ()+15));
        var cfg=new BuildingScene.Config(id,"Native Axiom QA",level.dimension().location().toString(),box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(cfg));
        try{
            BuildingSceneService.start(server,root.resolve("axiom-native-"+id));level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
            for(int x=0;x<=16;x+=16)for(int z=0;z<=16;z+=16)level.getChunkAt(pos.offset(x,0,z));
            var status=BuildingAxiomGameTests.act(a,"record",id,doc);for(int n=0;status.has("scan")&&n<100;n++){BuildingSceneService.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,server));status=BuildingAxiomGameTests.act(a,"read",id,null);}check(!status.has("scan"),"fixture range initialized");
            var type=Class.forName("com.moulberry.axiom.world_modification.BlockBuffer");Object buffer=type.getConstructor().newInstance();var set=type.getMethod("set",int.class,int.class,int.class,BlockState.class);
            for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++)set.invoke(buffer,pos.getX()+x,pos.getY()+y,pos.getZ()+z,Blocks.GLASS.defaultBlockState());
            var buffers=Class.forName("com.moulberry.axiom.packets.AxiomServerboundSetBuffer");var apply=buffers.getMethod("applyBlockBufferServer",type,ServerLevel.class,Class.forName("com.moulberry.axiom.render.regions.ChunkedBooleanRegion"),ServerPlayer.class);
            apply.invoke(null,buffer,level,null,a);check(BuildingExternalEdits.busy(id),"real buffer mixin must queue, not write native chunks");BuildingAxiomGameTests.drain(a,id);
            check(level.getBlockState(pos).is(Blocks.STONE)&&BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GLASS),"native Axiom buffer preserved original and edited card");
            var single=Class.forName("com.moulberry.axiom.packets.AxiomServerboundSetBlock");var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
            Object packet=single.getConstructor(Map.class,boolean.class,int.class,boolean.class,BlockHitResult.class,InteractionHand.class,int.class).newInstance(Map.of(pos,Blocks.GOLD_BLOCK.defaultBlockState()),false,0,false,hit,InteractionHand.MAIN_HAND,-1);
            single.getMethod("handle",MinecraftServer.class,ServerPlayer.class).invoke(packet,server,a);BuildingAxiomGameTests.drain(a,id);
            check(level.getBlockState(pos).is(Blocks.STONE)&&BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GOLD_BLOCK),"real single-block packet goes into card");
            var read=Class.forName("com.moulberry.axiom.packets.AxiomServerboundRequestChunkData");var sections=new LongOpenHashSet();sections.add(BlockPos.asLong(pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4));
            Object request=read.getConstructor(long.class,ResourceKey.class,LongSet.class,LongSet.class,boolean.class).newInstance(1L,level.dimension(),new LongOpenHashSet(),sections,true);
            read.getMethod("handle",MinecraftServer.class,ServerPlayer.class).invoke(request,server,a);
            for(String name:List.of("FixArea","TickBlocks","SpawnEntity","DeleteEntity","ManipulateEntity"))Class.forName("com.moulberry.axiom.packets.AxiomServerbound"+name);
            a.admin=false;apply.invoke(null,buffer,level,null,a);check(!BuildingExternalEdits.busy(id),"revoked permission cannot enqueue native Axiom editing");a.admin=true;
            RealityMod.LOGGER.info("AXIOM_613_NATIVE_PASS real Connector, native block buffer + setblock handlers, copy/read handler, optional mixin linkage, revoked permission, original world unchanged");h.succeed();
        }finally{active.remove(a.getUUID());off.run();a.discard();BuildingSceneService.start(server,root);}
    }
}
