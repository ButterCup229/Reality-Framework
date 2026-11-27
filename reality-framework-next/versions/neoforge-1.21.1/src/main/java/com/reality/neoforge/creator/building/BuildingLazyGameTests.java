package com.reality.neoforge.creator.building;

import com.google.gson.*;
import com.reality.common.creator.building.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_building_lazy_qa") @PrefixGameTestTemplate(false)
public final class BuildingLazyGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static BuildingScene.Pos point(BlockPos p){return new BuildingScene.Pos(p.getX(),p.getY(),p.getZ());}
    private static JsonObject document(BuildingScene.Config config){
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));return doc;
    }
    @GameTest(template="empty",timeoutTicks=300)
    public static void switch_apply_then_natural_load_preserves_original_and_inventory(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var server=level.getServer();
        var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var directory=root.resolve("building-lazy-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var viewer=new ExternalEditorGameTests.Actor(level);viewer.admin=true;viewer.setGameMode(GameType.CREATIVE);
        var offline=ExternalEditorGameTests.onlineForTest(server,actor,viewer);
        var near=helper.absolutePos(new BlockPos(2,2,2));actor.setPos(near.getX(),near.getY()+2,near.getZ());
        // These chunks are deliberately absent. Normal switch/apply must leave them absent.
        var remote=near.offset(-282,0,-267);var remoteChunk=new net.minecraft.world.level.ChunkPos(remote);
        String id=UUID.randomUUID().toString(),other=UUID.randomUUID().toString(),checkId=UUID.randomUUID().toString();
        var flow=new BuildingScene.Flow(List.of(new BuildingScene.Check(checkId,"unused",1,"all",List.of())),List.of(
                new BuildingScene.Link(UUID.randomUUID().toString(),"root",checkId),new BuildingScene.Link(UUID.randomUUID().toString(),checkId,other)));
        var box=new BuildingScene.Box(point(near.offset(-282,-4,-267)),point(near.offset(375,238,319)));
        var oldBox=new BuildingScene.Box(point(near),point(near));
        var initial=new BuildingScene.Config(id,"lazy",level.dimension().location().toString(),oldBox,0,
                List.of(new BuildingScene.Phase(other,"alternate",1,"all",List.of(),oldBox,true)),flow,true);
        var expanded=new BuildingScene.Config(id,"lazy",initial.dimension(),box,0,
                List.of(new BuildingScene.Phase(other,"alternate",1,"all",List.of(),box,true)),flow,true);
        var data=BuildingScene.Recording.empty(initial).edit("base",point(near),"minecraft:stone","minecraft:glass").markInitialized("base")
                .configure(expanded).edit("base",point(remote),"minecraft:air","minecraft:chest[facing=north,type=single,waterlogged=false]");
        try{
            level.setBlockAndUpdate(near,Blocks.STONE.defaultBlockState());
            check(level.getChunkSource().getChunkNow(remoteChunk.x,remoteChunk.z)==null,"fixture remote column is absent");
            try(var saved=new BuildingSceneStore(directory)){saved.save(data,0);}
            BuildingSceneService.start(server,directory);
            var doc=document(expanded);
            var record=BuildingAxiomGameTests.act(actor,"record",id,doc);
            check(!record.has("scan")&&record.get("recording").getAsString().equals(id),"select enlarged card immediately");
            check(level.getChunkSource().getChunkNow(remoteChunk.x,remoteChunk.z)==null,"record never loads remote column");
            check(BuildingSceneService.visual(actor,near,level.getBlockState(near)).is(Blocks.GLASS),"known local structure survives expansion");
            BuildingSceneService.refresh(viewer);
            check(BuildingSceneService.visual(viewer,near,level.getBlockState(near)).is(Blocks.STONE),"unapplied draft remains personal");
            var applied=BuildingAxiomGameTests.act(actor,"publish",id,doc);
            check(!applied.has("scan")&&!applied.has("upload"),"sparse card applies without scanning the large volume");
            check(level.getChunkSource().getChunkNow(remoteChunk.x,remoteChunk.z)==null,"apply never loads remote column");
            BuildingSceneService.refresh(viewer);
            check(BuildingSceneService.visual(viewer,near,level.getBlockState(near)).is(Blocks.GLASS),"published structure reaches second viewer");
            BuildingAxiomGameTests.act(actor,"reload",id,doc);
            check(level.getChunkSource().getChunkNow(remoteChunk.x,remoteChunk.z)==null,"Reload never loads remote column");

            // Simulate approaching the remote column. Only the test loads it.
            level.getChunk(remoteChunk.x,remoteChunk.z);actor.setPos(remote.getX(),remote.getY()+2,remote.getZ());
            BuildingSceneService.loaded(new net.neoforged.neoforge.event.level.ChunkEvent.Load(level.getChunkAt(remote),false));
            BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));
            check(level.getBlockState(remote).is(Blocks.CHEST),"functional backing installs after natural chunk load");
            var chest=(ChestBlockEntity)level.getBlockEntity(remote);chest.setItem(0,new ItemStack(Items.DIAMOND,7));
            BuildingSceneService.sent(new net.neoforged.neoforge.event.level.ChunkWatchEvent.Sent(actor,level.getChunkAt(remote),level));
            var untouched=remote.above(2);level.setBlockAndUpdate(untouched,Blocks.STONE.defaultBlockState());
            BuildingSceneService.refresh(actor);
            check(BuildingSceneService.visual(actor,untouched,level.getBlockState(untouched)).isAir(),"newly observed blank area overlays real blocks");
            var layers=BuildingSceneService.cacheLayers(actor,net.minecraft.core.SectionPos.of(untouched));
            check(!layers.isEmpty(),"newly observed coverage participates in normal cached rendering");
            check(level.getBlockState(untouched).is(Blocks.STONE),"blank overlay never overwrites original stone");

            BuildingAxiomGameTests.act(actor,"withdraw",id,doc);
            check(level.getBlockState(remote).isAir(),"withdraw restores original remote coordinate");
            check(BuildingSceneService.visual(actor,untouched,level.getBlockState(untouched)).is(Blocks.STONE),"withdraw reveals original range");
            BuildingAxiomGameTests.act(actor,"publish",id,doc);
            var restored=(ChestBlockEntity)level.getBlockEntity(remote);
            check(restored!=null&&restored.getItem(0).getCount()==7,"reapply retains shared inventory");
            actor.admin=false;
            try{BuildingAxiomGameTests.act(actor,"record",id,doc);throw new GameTestAssertException("permission bypass");}
            catch(IllegalStateException expected){check(expected.getMessage().contains("权限"),"creator permission still required");}
            actor.admin=true;BuildingSceneService.flushPendingSaves();
            try(var saved=new BuildingSceneStore(directory)){check(saved.get(id).draft().original().size()==2,"no huge synthetic air snapshot persisted");}
            RealityMod.LOGGER.info("BUILDING_LAZY_PASS unloaded switch/apply/reload, enlarged range, personal/published views, observed cache layers, original stone, delayed chest, inventory restore, permission");
            helper.succeed();
        }finally{offline.run();actor.discard();viewer.discard();BuildingSceneService.start(server,root);}
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void observing_another_column_only_queues_the_added_slice(GameTestHelper helper){
        var box=new BuildingScene.Box(new BuildingScene.Pos(0,64,0),new BuildingScene.Pos(31,79,15));
        var cfg=new BuildingScene.Config(UUID.randomUUID().toString(),"lazy delta","minecraft:overworld",box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var data=BuildingScene.Recording.empty(cfg);
        var first=new BuildingScene.Pos(0,4,0);var second=new BuildingScene.Pos(1,4,0);
        var before=new BuildingProjectionMap(List.of(data.projectionSlices("base",List.of(first))),List.of(false),text->Blocks.AIR.defaultBlockState(),state->false);
        check(before.get(new BlockPos(0,64,0)).isAir(),"resolve first observed slice");
        var after=new BuildingProjectionMap(List.of(data.projectionSlices("base",List.of(first,second))),List.of(false),text->Blocks.AIR.defaultBlockState(),state->false);
        var delta=after.difference(before);
        check(delta.size()==4096&&!delta.contains(new BlockPos(0,64,0))&&delta.contains(new BlockPos(16,64,0)),"only the newly observed slice is sent");
        check(after.get(new BlockPos(0,64,0)).isAir()&&after.resolvedSections()==0,"existing expanded slice is reused");
        RealityMod.LOGGER.info("BUILDING_LAZY_DELTA_PASS one added column, one queued slice, existing expansion reused");helper.succeed();
    }
    private BuildingLazyGameTests(){}
}
