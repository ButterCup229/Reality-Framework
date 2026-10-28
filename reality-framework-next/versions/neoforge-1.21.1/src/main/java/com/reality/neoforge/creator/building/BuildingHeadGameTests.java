package com.reality.neoforge.creator.building;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Real building placement and native public data; no skin network service is required. */
@GameTestHolder("reality_building_head_qa") @PrefixGameTestTemplate(false)
public final class BuildingHeadGameTests {
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject act(ExternalEditorGameTests.Actor actor,String op,String id,JsonObject doc)throws Exception{
        var body=new JsonObject();body.addProperty("operation","read");body.addProperty("sceneId",id);body.addProperty("expectedRevision",0);
        for(var value:BuildingSceneService.execute(actor,body,null).getAsJsonArray("entries")){
            var row=value.getAsJsonObject();if(row.get("id").getAsString().equals(id))body.addProperty("expectedRevision",row.get("revision").getAsLong());
        }
        body.addProperty("operation",op);if(op.equals("record"))body.addProperty("cardId","base");
        return BuildingSceneService.execute(actor,body,doc);
    }
    private static ItemStack head(String name){
        var profile=new GameProfile(UUID.randomUUID(),name);
        profile.getProperties().put("textures",new Property("textures","fixture-"+name,"fixture-signature"));
        var stack=new ItemStack(Items.PLAYER_HEAD);stack.set(DataComponents.PROFILE,new ResolvableProfile(profile));return stack;
    }
    private static void profile(SkullBlockEntity skull,ItemStack expected,String message){
        check(skull!=null&&skull.getOwnerProfile()!=null,message+": missing owner profile");
        var want=expected.get(DataComponents.PROFILE).gameProfile();var got=skull.getOwnerProfile().gameProfile();
        check(got.getId().equals(want.getId())&&Objects.equals(got.getName(),want.getName())
                &&got.getProperties().get("textures").equals(want.getProperties().get("textures")),message+": skin identity/texture changed");
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void head_profiles_reach_other_viewers_and_survive_shared_backing_restore(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var isolated=root.resolve("building-head-"+UUID.randomUUID());String id=UUID.randomUUID().toString();
        var a=new ExternalEditorGameTests.Actor(level);var b=new ExternalEditorGameTests.Actor(level);a.admin=b.admin=true;
        a.setGameMode(GameType.CREATIVE);b.setGameMode(GameType.CREATIVE);var unregister=ExternalEditorGameTests.onlineForTest(server,a,b);
        var pos=h.absolutePos(new BlockPos(2,2,2));var wall=pos.east(2);var anchor=wall.north();
        var box=new BuildingScene.Box(new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ()),new BuildingScene.Pos(wall.getX(),wall.getY(),wall.getZ()));
        var config=new BuildingScene.Config(id,"Head QA",level.dimension().location().toString(),box,-100,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
        try{
            BuildingSceneService.start(server,isolated);
            for(var p:BlockPos.betweenClosed(pos.offset(-1,0,-1),wall.offset(1,2,1)))level.setBlock(p,Blocks.AIR.defaultBlockState(),18);
            level.setBlock(pos.below(),Blocks.STONE.defaultBlockState(),18);level.setBlock(anchor,Blocks.STONE.defaultBlockState(),18);
            level.setBlock(pos.east().below(),Blocks.STONE.defaultBlockState(),18);
            level.setBlock(pos.east(),Blocks.PLAYER_HEAD.defaultBlockState(),18);
            var originalHead=(SkullBlockEntity)level.getBlockEntity(pos.east());
            for(var player:List.of(a,b)){player.setPos(pos.getX()-2,pos.getY(),pos.getZ()+3);player.setXRot(0);player.setYRot(180);}
            act(a,"record",id,doc);act(b,"record",id,doc);
            var first=head("HeadOwnerA");a.setItemInHand(InteractionHand.MAIN_HAND,first);
            var floorHit=new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0,.5,0),Direction.UP,pos.below(),false);
            BuildingPlacement.place(a,InteractionHand.MAIN_HAND,floorHit);
            profile((SkullBlockEntity)level.getBlockEntity(pos),first,"floor head server commit");
            var second=head("HeadOwnerB");b.setItemInHand(InteractionHand.MAIN_HAND,second);
            BuildingPlacement.place(b,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(anchor).add(0,0,.5),Direction.SOUTH,anchor,false));
            check(level.getBlockState(wall).is(Blocks.PLAYER_WALL_HEAD),"wall fixture uses native wall head placement");
            profile((SkullBlockEntity)level.getBlockEntity(wall),second,"wall head server commit");
            BuildingPlacement.place(b,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.east().below()).add(0,.5,0),Direction.UP,pos.east().below(),false));
            check(level.getBlockEntity(pos.east())==originalHead&&originalHead.getOwnerProfile()==null,"original-world head data is never overwritten by a card");
            for(var entry:Map.of(pos,first,wall,second).entrySet()){
                var source=(SkullBlockEntity)level.getBlockEntity(entry.getKey());var packet=ClientboundBlockEntityDataPacket.create(source);
                for(var player:List.of(a,b))check(!BuildingSceneService.suppressNativePacket(player,packet),"both editors receive visible head data");
                var receiver=new SkullBlockEntity(entry.getKey(),source.getBlockState());receiver.loadWithComponents(packet.getTag().copy(),level.registryAccess());
                profile(receiver,entry.getValue(),"remote native packet reconstruction");
                check(!packet.getTag().contains("Items"),"public head update contains no container inventory");
            }
            act(b,"original",id,doc);
            check(BuildingSceneService.suppressNativePacket(b,ClientboundBlockEntityDataPacket.create(level.getBlockEntity(pos))),"hidden head never leaks data into original view");
            act(b,"record",id,doc);
            BuildingPlacement.destroy(a,pos);a.setItemInHand(InteractionHand.MAIN_HAND,second);BuildingPlacement.place(a,InteractionHand.MAIN_HAND,floorHit);
            profile((SkullBlockEntity)level.getBlockEntity(pos),first,"same coordinate preserves existing shared profile");
            var outside=wall.east(2);level.setBlock(outside,Blocks.AIR.defaultBlockState(),18);level.setBlock(outside.below(),Blocks.STONE.defaultBlockState(),18);
            boolean rejected=false;try{BuildingPlacement.place(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(outside.below()).add(0,.5,0),Direction.UP,outside.below(),false));}catch(IllegalArgumentException|IllegalStateException expected){rejected=true;}
            check(rejected&&level.getBlockEntity(outside)==null&&!BuildingPlacement.active(),"rejected placement neither installs profile nor leaves scope active");
            act(a,"publish",id,doc);act(a,"withdraw",id,doc);
            var saved=BuildingNativeBackings.of(level).save(new CompoundTag(),level.registryAccess());
            var restored=BuildingNativeBackings.load(saved.copy(),level.registryAccess());
            restored.update(level,id,Map.of(pos,Blocks.PLAYER_HEAD.defaultBlockState()),Set.of(pos),key->key.equals(id));
            profile((SkullBlockEntity)level.getBlockEntity(pos),first,"coordinate persistence round trip");
            restored.forget(level,id,key->false);
            check(first.get(DataComponents.PROFILE)!=null&&first.getCount()==1,"recording does not mutate held head");
            RealityMod.LOGGER.info("BUILDING_HEAD_PROFILE_PASS floor/wall placement, two viewer public data, hidden view suppression, shared coordinate preservation, rejection, backing persistence");h.succeed();
        }finally{unregister.run();a.discard();b.discard();BuildingSceneService.start(server,root);}
    }
}
