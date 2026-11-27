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
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.*;

/** Requires the real local Axiom + Connector + Forgified Fabric API in run-axiom-test/mods. */
@GameTestHolder("reality_axiom_native_qa") @PrefixGameTestTemplate(false)
public final class AxiomNativeGameTests {
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    @SuppressWarnings("unchecked")
    @GameTest(template="empty",timeoutTicks=200)
    public static void actual_axiom_packets_route_into_card(GameTestHelper h)throws Throwable{
        check(net.neoforged.fml.ModList.get().isLoaded("axiom"),"real Axiom must be loaded, not an API fixture");
        var level=h.getLevel();var server=level.getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var off=ExternalEditorGameTests.onlineForTest(server,a);
        var previousOwner=server.getSingleplayerProfile();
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
            // Axiom passes this region as an initially empty OUTPUT selection.
            // Its contents must not filter the incoming buffer, and the caller
            // may release it as soon as the synchronous apply method returns.
            var regionType=Class.forName("com.moulberry.axiom.render.regions.ChunkedBooleanRegion");
            // Looking up all reflected methods also resolves Axiom's client-only
            // render signatures. Exact handles exercise its real server-safe API.
            var lookup=MethodHandles.publicLookup();
            var constructRegion=lookup.findConstructor(regionType,MethodType.methodType(void.class))
                    .asType(MethodType.methodType(Object.class));
            var contains=lookup.findVirtual(regionType,"contains",MethodType.methodType(boolean.class,int.class,int.class,int.class))
                    .asType(MethodType.methodType(boolean.class,Object.class,int.class,int.class,int.class));
            var count=lookup.findVirtual(regionType,"count",MethodType.methodType(int.class))
                    .asType(MethodType.methodType(int.class,Object.class));
            var closeRegion=lookup.findVirtual(regionType,"close",MethodType.methodType(void.class))
                    .asType(MethodType.methodType(void.class,Object.class));
            Object output=(Object)constructRegion.invokeExact();
            try{
                check(!(boolean)contains.invokeExact(output,pos.getX(),pos.getY(),pos.getZ()),"output selection starts empty at target");
                set.invoke(buffer,pos.getX(),pos.getY(),pos.getZ(),Blocks.DIAMOND_BLOCK.defaultBlockState());
                apply.invoke(null,buffer,level,output,a);
                check((int)count.invokeExact(output)>0,"apply returns requested coordinates in output selection");
                check(BuildingExternalEdits.busy(id),"non-null empty output region queues the real paste");
                BuildingAxiomGameTests.drain(a,id);
                check(level.getBlockState(pos).is(Blocks.STONE)&&BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.DIAMOND_BLOCK),"empty output selection must not discard buffer edits");
            }finally{closeRegion.invokeExact(output);}
            output=(Object)constructRegion.invokeExact();
            try{
                check(!(boolean)contains.invokeExact(output,pos.getX(),pos.getY(),pos.getZ()),"second output selection starts empty at target");
                set.invoke(buffer,pos.getX(),pos.getY(),pos.getZ(),Blocks.LAPIS_BLOCK.defaultBlockState());
                apply.invoke(null,buffer,level,output,a);
                check((int)count.invokeExact(output)>0,"caller receives output coordinates before deferred commit");
                check(BuildingExternalEdits.busy(id),"closed-output fixture leaves work queued after apply returns");
            }finally{closeRegion.invokeExact(output);}
            set.invoke(buffer,pos.getX(),pos.getY(),pos.getZ(),Blocks.OBSIDIAN.defaultBlockState());
            BuildingAxiomGameTests.drain(a,id);
            check(level.getBlockState(pos).is(Blocks.STONE)&&BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.LAPIS_BLOCK),"caller closing output region and changing source buffer must not affect deferred building snapshot");
            // Opening Axiom EditorUI changes the server player to SPECTATOR. Exercise
            // the real packet and at least two building ticks before attempting paste.
            var modePacket=Class.forName("com.moulberry.axiom.packets.AxiomServerboundSetGameMode");
            Object openEditor=modePacket.getConstructor(GameType.class).newInstance(GameType.SPECTATOR);
            modePacket.getMethod("handle",MinecraftServer.class,ServerPlayer.class).invoke(openEditor,server,a);
            check(a.isSpectator(),"actual Axiom game-mode packet enters spectator editor mode");
            for(int tick=0;tick<2;tick++)BuildingSceneService.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,server));
            check(BuildingSceneService.externalRecording(a),"opening Axiom editor must retain the selected building card through ticks");
            check(BuildingAxiomGameTests.act(a,"record",id,doc).get("recording").getAsString().equals(id),"web may select editing mode while Axiom editor is already open");
            apply.invoke(null,buffer,level,null,a);check(BuildingExternalEdits.busy(id),"registered Axiom editor may paste while spectator");BuildingAxiomGameTests.drain(a,id);
            check(BuildingSceneService.externalRecording(a),"paste completion does not exit card editing");
            // Axiom's local Dispatcher calls the static apply method directly, without a
            // network-session registration. Model the server-owned host identity, not a client flag.
            active.remove(a.getUUID());server.setSingleplayerProfile(a.getGameProfile());
            var permission=Class.forName("com.moulberry.axiom.restrictions.AxiomPermission");var build=permission.getField("BUILD_SECTION").get(null);
            var axiom=Class.forName("com.moulberry.axiom.AxiomServer");
            check((boolean)axiom.getMethod("hasPermission",ServerPlayer.class,permission).invoke(null,a,build),"host has native Axiom build permission");
            check(!(boolean)axiom.getMethod("canUseAxiom",ServerPlayer.class,permission).invoke(null,a,build),"fixture has no Axiom network registration");
            set.invoke(buffer,pos.getX(),pos.getY(),pos.getZ(),Blocks.EMERALD_BLOCK.defaultBlockState());
            apply.invoke(null,buffer,level,null,a);check(BuildingExternalEdits.busy(id),"local owner paste must not require an Axiom network session");BuildingAxiomGameTests.drain(a,id);
            check(level.getBlockState(pos).is(Blocks.STONE)&&BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.EMERALD_BLOCK),"local paste changes only the selected card");
            check(BuildingAxiomGameTests.act(a,"read",id,null).get("recording").getAsString().equals(id),"web read still reports the selected card after spectator paste");
            active.add(a.getUUID());
            Object closeEditor=modePacket.getConstructor(GameType.class).newInstance(GameType.CREATIVE);
            modePacket.getMethod("handle",MinecraftServer.class,ServerPlayer.class).invoke(closeEditor,server,a);
            BuildingSceneService.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,server));
            check(a.isCreative()&&BuildingSceneService.externalRecording(a),"closing Axiom preserves card selection for normal building");
            active.remove(a.getUUID());
            // Same name is not the host identity; a connected guest still needs its session.
            server.setSingleplayerProfile(new com.mojang.authlib.GameProfile(UUID.randomUUID(),a.getGameProfile().getName()));
            apply.invoke(null,buffer,level,null,a);check(!BuildingExternalEdits.busy(id),"same-name guest cannot borrow host authorization");
            server.setSingleplayerProfile(a.getGameProfile());a.admin=false;
            apply.invoke(null,buffer,level,null,a);check(!BuildingExternalEdits.busy(id),"local route retains creator permission");a.admin=true;a.setGameMode(GameType.SURVIVAL);
            apply.invoke(null,buffer,level,null,a);check(!BuildingExternalEdits.busy(id),"local route still rejects survival mode");a.setGameMode(GameType.CREATIVE);
            server.setSingleplayerProfile(previousOwner);active.add(a.getUUID());
            var single=Class.forName("com.moulberry.axiom.packets.AxiomServerboundSetBlock");var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
            Object packet=single.getConstructor(Map.class,boolean.class,int.class,boolean.class,BlockHitResult.class,InteractionHand.class,int.class).newInstance(Map.of(pos,Blocks.GOLD_BLOCK.defaultBlockState()),false,0,false,hit,InteractionHand.MAIN_HAND,-1);
            single.getMethod("handle",MinecraftServer.class,ServerPlayer.class).invoke(packet,server,a);BuildingAxiomGameTests.drain(a,id);
            check(level.getBlockState(pos).is(Blocks.STONE)&&BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GOLD_BLOCK),"real single-block packet goes into card");
            var read=Class.forName("com.moulberry.axiom.packets.AxiomServerboundRequestChunkData");var sections=new LongOpenHashSet();sections.add(BlockPos.asLong(pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4));
            Object request=read.getConstructor(long.class,ResourceKey.class,LongSet.class,LongSet.class,boolean.class).newInstance(1L,level.dimension(),new LongOpenHashSet(),sections,true);
            read.getMethod("handle",MinecraftServer.class,ServerPlayer.class).invoke(request,server,a);
            for(String name:List.of("FixArea","TickBlocks","SpawnEntity","DeleteEntity","ManipulateEntity"))Class.forName("com.moulberry.axiom.packets.AxiomServerbound"+name);
            modePacket.getMethod("handle",MinecraftServer.class,ServerPlayer.class).invoke(openEditor,server,a);
            apply.invoke(null,buffer,level,null,a);check(BuildingExternalEdits.busy(id),"spectator batch queued before permission revocation");
            a.admin=false;BuildingAxiomGameTests.drain(a,id);
            check(!BuildingSceneService.externalRecording(a),"revoking creator permission still exits editor mode");
            check(level.getBlockState(pos).is(Blocks.STONE),"revoked spectator batch never writes original world");a.admin=true;
            RealityMod.LOGGER.info("AXIOM_613_NATIVE_PASS real editor spectator transition, ticks retain selected card, remote/local spectator paste, empty and caller-closed output regions, return to creative, buffer + setblock handlers, guest isolation, creator permissions, original world unchanged");h.succeed();
        }finally{server.setSingleplayerProfile(previousOwner);active.remove(a.getUUID());off.run();a.discard();BuildingSceneService.start(server,root);}
    }
}
