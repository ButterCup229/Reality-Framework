package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Isolated real-server regression. Never launches the user's play client. */
@GameTestHolder("reality_building_range_qa") @PrefixGameTestTemplate(false)
public final class BuildingRangeGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static BuildingScene.Pos point(BlockPos p){return new BuildingScene.Pos(p.getX(),p.getY(),p.getZ());}
    private static JsonObject request(String op,String id,long revision){var r=new JsonObject();r.addProperty("operation",op);r.addProperty("sceneId",id);r.addProperty("expectedRevision",revision);r.addProperty("cardId","base");return r;}
    private static JsonObject document(BuildingScene.Config... configs){var scene=new JsonArray();for(var c:configs)scene.add(new Gson().toJsonTree(c));var studio=new JsonObject();studio.add("buildingScenes",scene);var content=new JsonObject();content.add("studio",studio);var out=new JsonObject();out.add("privateContent",content);return out;}
    @FunctionalInterface private interface Checked {void run()throws Exception;}
    @GameTest(template="empty",timeoutTicks=300)
    public static void deletion_revokes_published_and_editor_views_without_touching_real_world(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("building-delete-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var b=new ExternalEditorGameTests.Actor(level);
        var removeA=ExternalEditorGameTests.onlineForTest(server,a);var removeB=ExternalEditorGameTests.onlineForTest(server,b);
        try{
            BuildingSceneService.start(server,isolated);var pos=h.absolutePos(new BlockPos(2,2,2));var chestPos=pos.east();level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());level.setBlockAndUpdate(chestPos,Blocks.CHEST.defaultBlockState());
            var chest=(net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(chestPos);chest.setItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND,7));
            String id=UUID.randomUUID().toString(),orphan=UUID.randomUUID().toString();var box=new BuildingScene.Box(point(pos),point(chestPos));
            var cfg=new BuildingScene.Config(id,"已上传配置",level.dimension().location().toString(),box,0,List.of(new BuildingScene.Phase(orphan,"未连接卡",0,"all",List.of(),box,true)),new BuildingScene.Flow(List.of(),List.of()),true);
            var doc=document(cfg);BuildingSceneService.execute(a,request("record",id,0),doc);BuildingSceneService.record(a,pos,Blocks.GLASS.defaultBlockState());
            long revision=revision(a,id);BuildingSceneService.execute(a,request("publish",id,revision),doc);BuildingSceneService.refresh(b);
            check(BuildingSceneService.visual(b,pos,level.getBlockState(pos)).is(Blocks.GLASS),"other player sees published card");
            var changed=new BuildingScene.Config(id,"尚未上传的重命名",cfg.dimension(),box,0,cfg.phases(),cfg.flow(),true);doc=document(changed);
            BuildingSceneService.execute(a,request("record",id,revision(a,id)),doc);BuildingSceneService.record(a,pos,Blocks.GOLD_BLOCK.defaultBlockState());
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GOLD_BLOCK),"administrator sees own saved construction");BuildingSceneService.refresh(b);check(BuildingSceneService.visual(b,pos,level.getBlockState(pos)).is(Blocks.GOLD_BLOCK),"already applied building construction is live for other viewers");
            var deletion=request("delete",id,revision(a,id));var ids=new JsonArray();ids.add("base");deletion.add("cardIds",ids);var reply=BuildingSceneService.execute(a,deletion,null);
            check(reply.get("recording").getAsString().isEmpty(),"deleting active card ends editing");
            for(var viewer:List.of(a,b)){check(BuildingSceneService.visual(viewer,pos,level.getBlockState(pos)).is(Blocks.STONE),"deletion immediately restores real world for every viewer");check(BuildingSceneService.visual(viewer,chestPos,level.getBlockState(chestPos)).is(Blocks.CHEST),"real functional block is visible again");check(!BuildingSceneService.managed(viewer,pos),"deleted projection no longer locks building interactions");}
            check(level.getBlockEntity(chestPos)==chest&&chest.getItem(0).getCount()==7,"original inventory and block entity are untouched");
            try(var disk=new BuildingSceneStore(isolated)){var row=disk.get(id);check(!row.enabled(),"deleting entry stops publication");check(row.published().config().name().equals("尚未上传的重命名"),"already applied building settings are live before deletion");check(row.draft().config().entryCard().isEmpty(),"orphan is not promoted to a fallback");check(row.draft().config().phases().size()==1,"other card remains editable");}
            BuildingSceneService.start(server,isolated);BuildingSceneService.refresh(b);check(BuildingSceneService.visual(b,pos,level.getBlockState(pos)).is(Blocks.STONE),"deleted card stays off after reload");
            var all=request("delete",id,revision(a,id));all.addProperty("all",true);BuildingSceneService.execute(a,all,null);
            try(var disk=new BuildingSceneStore(isolated)){check(disk.get(id)==null,"library deletion removes the stored scene too");}
            RealityMod.LOGGER.info("BUILDING_DELETE_SERVER_PASS published/editor revoked, no orphan fallback, native blocks/inventory unchanged, no implicit publication, restart and full deletion");h.succeed();
        }finally{removeA.run();removeB.run();a.discard();b.discard();BuildingSceneService.start(server,root);}
    }
    private static long revision(net.minecraft.server.level.ServerPlayer p,String id)throws Exception{for(var raw:BuildingSceneService.execute(p,request("read",id,0),null).getAsJsonArray("entries")){var row=raw.getAsJsonObject();if(row.get("id").getAsString().equals(id))return row.get("revision").getAsLong();}return 0;}
    @GameTest(template="empty",timeoutTicks=600)
    public static void large_two_point_air_card_switch_preserves_previous_draft_and_batches(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("building-range-"+UUID.randomUUID());
        var p=new ExternalEditorGameTests.Actor(level);p.admin=true;p.setGameMode(GameType.CREATIVE);var unregister=ExternalEditorGameTests.onlineForTest(server,p);
        Runnable cleanup=()->{unregister.run();p.discard();BuildingSceneService.start(server,root);};
        java.util.function.Consumer<Checked> run=action->{try{action.run();}catch(Exception e){cleanup.run();throw new GameTestAssertException(e.toString());}};
        var pos=h.absolutePos(new BlockPos(2,2,2));int x=(pos.getX()>>4)<<4,z=(pos.getZ()>>4)<<4,y=level.getMinBuildHeight();
        String oldId=UUID.randomUUID().toString(),largeId=UUID.randomUUID().toString();
        var oldConfig=new BuildingScene.Config(oldId,"上一张卡",level.dimension().location().toString(),new BuildingScene.Box(point(pos),point(pos)),100,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        // Reversed corners, 65,792 cells; one loaded chunk, valid dimension height.
        var largeConfig=new BuildingScene.Config(largeId,"大范围空白卡",oldConfig.dimension(),new BuildingScene.Box(new BuildingScene.Pos(x+15,y+256,z+15),new BuildingScene.Pos(x,y,z)),0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var doc=document(oldConfig,largeConfig);
        java.util.function.Supplier<JsonObject> read=()->{try{return BuildingSceneService.execute(p,request("read",oldId,0),null);}catch(Exception e){throw new GameTestAssertException(e.toString());}};
        h.startSequence().thenExecute(()->run.accept(()->{
            BuildingSceneService.start(server,isolated);level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
            BuildingSceneService.execute(p,request("record",oldId,0),doc);BuildingSceneService.record(p,pos,Blocks.GOLD_BLOCK.defaultBlockState());
            BuildingSceneService.flushPendingSaves();long previous=new BuildingSceneStore(isolated).get(oldId).revision();BuildingSceneService.execute(p,request("publish",oldId,previous),doc);
            previous=new BuildingSceneStore(isolated).get(oldId).revision();BuildingSceneService.execute(p,request("record",oldId,previous),doc);
            var pending=BuildingSceneService.execute(p,request("preview",largeId,0),doc);check(pending.has("scan"),"large capture is queued instead of freezing in one call");check(pending.get("recording").getAsString().equals(oldId),"previous recording stays selected until successful commit");
        })).thenWaitUntil(()->{check(!read.get().has("scan"),"scan still running");}).thenExecute(()->run.accept(()->{
            var result=read.get();check(result.get("previewScene").getAsString().equals(largeId),"large preview completed");check(result.get("recording").getAsString().isEmpty(),"successful preview ends previous edit");
            BuildingSceneService.flushPendingSaves();var saved=new BuildingSceneStore(isolated);check(saved.get(oldId).draft().base().get(point(pos).key()).block().equals("minecraft:gold_block"),"previous auto-saved edit retained");
            check(saved.get(largeId).draft().base().size()==65792,"complete region exceeds both old cell limits");check(saved.get(largeId).draft().blockCount("base")==0,"blank card is all air and counts zero");check(saved.get(largeId).published()==null,"preview never publishes");
            check(BuildingSceneService.visual(p,pos,level.getBlockState(pos)).isAir(),"explicit blank preview wins over overlapping higher-priority published building");check(level.getBlockState(pos).is(Blocks.STONE),"native world unchanged");
            // Switching initialized cards is immediate, including after server-side reload.
            BuildingSceneService.start(server,isolated);
            long started=System.nanoTime();var switched=BuildingSceneService.execute(p,request("record",largeId,saved.get(largeId).revision()),doc);
            check(!switched.has("scan")&&switched.get("recording").getAsString().equals(largeId),"switch enters edit without rescanning after restart");
            check(!switched.getAsJsonArray("entries").get(0).getAsJsonObject().has("cells"),"status does not compute block counts");
            int builds=BuildingSceneService.fullBuilds(p);
            // Real RightClickBlock handler, not just a direct data mutation.
            p.setPos(pos.getX()+4,pos.getY()+3,pos.getZ()+4);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIRT));
            var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),net.minecraft.core.Direction.UP,pos,false);
            var place=new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock(p,net.minecraft.world.InteractionHand.MAIN_HAND,pos,hit);
            BuildingSceneService.right(place);check(place.isCanceled(),"editing intercepts actual placement");
            check(BuildingSceneService.visual(p,pos,level.getBlockState(pos)).is(Blocks.DIRT),"placement after switch is stored in the selected air card");check(level.getBlockState(pos).is(Blocks.STONE),"placing still leaves original world untouched");
            for(int i=0;i<128;i++)BuildingSceneService.record(p,pos,i%2==0?Blocks.GLASS.defaultBlockState():Blocks.DIRT.defaultBlockState());
            check(BuildingSceneService.fullBuilds(p)==builds,"continuous construction uses coordinate deltas, no whole-view rebuild");
            read.get();BuildingSceneService.flushPendingSaves();var afterPlace=new BuildingSceneStore(isolated);check(afterPlace.get(largeId).draft().base().get(point(pos).key()).block().equals("minecraft:dirt"),"placement auto-saved");
            var again=BuildingSceneService.execute(p,request("record",largeId,afterPlace.get(largeId).revision()),doc);check(!again.has("scan"),"same card switch never scans");
            check(new BuildingSceneStore(isolated).get(largeId).revision()==afterPlace.get(largeId).revision(),"unchanged switch never rewrites recording");
            RealityMod.LOGGER.info("BUILDING_SWITCH_EDIT_PASS switch+place+save={}ms no scan, real right-click placement, no counts",(System.nanoTime()-started)/1_000_000);
            long revision=saved.get(oldId).revision();BuildingSceneService.execute(p,request("record",oldId,revision),doc);
            // Import can be clicked during editing; it ends editing only after a successful read.
            BuildingSceneService.flushPendingSaves();revision=new BuildingSceneStore(isolated).get(oldId).revision();BuildingSceneService.execute(p,request("capture",oldId,revision),doc);BuildingSceneService.flushPendingSaves();
            check(read.get().get("recording").getAsString().isEmpty(),"import is no longer locked by recording");check(new BuildingSceneStore(isolated).get(oldId).draft().base().get(point(pos).key()).block().equals("minecraft:stone"),"import uses real world, not gold preview");
            revision=new BuildingSceneStore(isolated).get(oldId).revision();BuildingSceneService.execute(p,request("record",oldId,revision),doc);
            // Invalid target dimension must not clear the current editing card.
            var invalid=new BuildingScene.Config(UUID.randomUUID().toString(),"无效目标","test:missing",oldConfig.box(),0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
            boolean denied=false;try{BuildingSceneService.execute(p,request("preview",invalid.id(),0),document(invalid));}catch(IllegalArgumentException expected){denied=true;}
            check(denied&&read.get().get("recording").getAsString().equals(oldId),"failed switch preserves active editing");
            RealityMod.LOGGER.info("BUILDING_RANGE_SERVER_PASS reversed corners, 65792 cells, batched progress, default air, non-air count, edit-to-preview, edit-to-import, failed-switch preservation, native world unchanged");cleanup.run();
        })).thenSucceed();
    }
}
