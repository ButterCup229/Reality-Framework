package com.reality.neoforge.creator.building;

import com.google.gson.*;
import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_building_play_qa") @PrefixGameTestTemplate(false)
public final class BuildingPlayGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static JsonObject request(String operation,String id,long revision){var body=new JsonObject();body.addProperty("operation",operation);body.addProperty("sceneId",id);body.addProperty("cardId","base");body.addProperty("expectedRevision",revision);return body;}
    private static JsonObject row(ExternalEditorGameTests.Actor actor,String id)throws Exception{
        var status=BuildingSceneService.execute(actor,request("read",id,0),null);
        for(var element:status.getAsJsonArray("entries")){var row=element.getAsJsonObject();if(row.get("id").getAsString().equals(id))return row;}return null;
    }
    private static JsonObject act(ExternalEditorGameTests.Actor actor,String op,String id,JsonObject document)throws Exception{
        var row=row(actor,id);return BuildingSceneService.execute(actor,request(op,id,row==null?0:row.get("revision").getAsLong()),document);
    }
    private static BuildingScene.Pos point(BlockPos p){return new BuildingScene.Pos(p.getX(),p.getY(),p.getZ());}
    private static JsonObject document(BuildingScene.Config config){
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
        var value=new Gson().toJsonTree(config).getAsJsonObject();value.addProperty("interactionMode","edit");
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(value);return doc;
    }
    @GameTest(template="empty",timeoutTicks=160)
    public static void gameplay_reset_restores_native_data_but_not_player_inventory(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("building-play-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var unregister=ExternalEditorGameTests.onlineForTest(server,actor);
        String id=UUID.randomUUID().toString();var pos=helper.absolutePos(new BlockPos(2,2,2));var stone=pos.east();var framePos=pos.above(2);
        ItemFrame frame=null,extra=null;
        try{
            BuildingSceneService.start(server,isolated);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());actor.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-2);
            level.setBlockAndUpdate(pos,Blocks.CHEST.defaultBlockState());level.setBlockAndUpdate(stone,Blocks.DIRT.defaultBlockState());
            var chest=(ChestBlockEntity)level.getBlockEntity(pos);chest.setItem(0,new ItemStack(Items.DIAMOND,7));
            var config=new BuildingScene.Config(id,"play reset",level.dimension().location().toString(),new BuildingScene.Box(point(pos),point(pos.offset(3,3,3))),0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
            var doc=document(config);act(actor,"record",id,doc);
            BuildingSceneService.recordCells(actor,Map.of(pos,new BuildingScene.Cell("minecraft:chest[facing=north,type=single,waterlogged=false]"),stone,new BuildingScene.Cell("minecraft:stone")));
            act(actor,"publish",id,doc);BuildingSceneService.flushPendingSaves();act(actor,"stop",id,null);
            frame=new ItemFrame(level,framePos,Direction.NORTH);frame.setItem(new ItemStack(Items.EMERALD));check(level.addFreshEntity(frame),"baseline frame added");
            actor.setGameMode(GameType.SURVIVAL);BuildingSceneService.refresh(actor);
            actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            var use=new PlayerInteractEvent.RightClickBlock(actor,InteractionHand.MAIN_HAND,pos,new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false));BuildingSceneService.right(use);
            check(BuildingSceneService.playEditable(actor,stone),"published edit card allows gameplay without switching game mode");
            chest.removeItemNoUpdate(0);actor.getInventory().setItem(8,new ItemStack(Items.DIAMOND,7));var kept=actor.getInventory().getItem(8).copy();
            frame.setItem(new ItemStack(Items.APPLE));extra=new ItemFrame(level,framePos.above(),Direction.NORTH);check(level.addFreshEntity(extra),"extra test frame added");
            BuildingSceneService.recordCells(actor,Map.of(stone,new BuildingScene.Cell("minecraft:gold_block")));
            check(BuildingSceneService.visual(actor,stone,level.getBlockState(stone)).is(Blocks.GOLD_BLOCK),"gameplay delta visible");
            check(level.getBlockState(stone).is(Blocks.DIRT),"gameplay leaves original world structure intact");
            long revision=row(actor,id).get("revision").getAsLong();
            try{BuildingSceneService.execute(actor,request("restore",id,revision-1),null);throw new GameTestAssertException("stale reset accepted");}catch(IllegalStateException expected){}
            var openMenu=net.minecraft.world.inventory.ChestMenu.threeRows(7,actor.getInventory(),chest);openMenu.setCarried(new ItemStack(Items.GOLD_INGOT,3));actor.containerMenu=openMenu;
            try{BuildingSceneService.execute(actor,request("restore",id,revision),null);throw new GameTestAssertException("reset accepted with open affected container");}catch(IllegalStateException expected){}
            check(actor.containerMenu==openMenu&&openMenu.getCarried().getCount()==3,"rejected reset preserves open menu and cursor");actor.containerMenu=actor.inventoryMenu;
            BuildingSceneService.execute(actor,request("restore",id,revision),null);
            var blockedUse=new PlayerInteractEvent.RightClickBlock(actor,InteractionHand.MAIN_HAND,pos,new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false));BuildingSceneService.right(blockedUse);check(blockedUse.isCanceled(),"native interaction blocked while reset commits");
            actor.containerMenu=openMenu; // Simulate an external menu-open race; preflight must still be safe.
            var changedDoc=doc.deepCopy();changedDoc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").get(0).getAsJsonObject().addProperty("name","cannot hot publish while reset pending");
            check(!BuildingSceneService.draftSaved(actor,changedDoc).isEmpty(),"reset locks live author config before commit");
            BuildingSceneService.flushPendingSaves();BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));
            check(!row(actor,id).get("restoreError").getAsString().isEmpty(),"open affected container pauses native restoration");
            check(actor.containerMenu==openMenu&&openMenu.getCarried().is(Items.GOLD_INGOT)&&openMenu.getCarried().getCount()==3,"reset never closes menu or transfers cursor items");
            check(chest.getItem(0).isEmpty()&&frame.getItem().is(Items.APPLE),"failed preflight changes neither container nor frame");
            actor.containerMenu=actor.inventoryMenu;act(actor,"restore",id,null);BuildingSceneService.flushPendingSaves();BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));
            check(BuildingSceneService.visual(actor,stone,level.getBlockState(stone)).is(Blocks.STONE),"reset returns to published baseline");
            check(level.getBlockState(stone).is(Blocks.DIRT),"reset preserves original world structure");
            check(chest.getItem(0).is(Items.DIAMOND)&&chest.getItem(0).getCount()==7,"native container baseline restored");
            check(ItemStack.matches(actor.getInventory().getItem(8),kept),"player inventory remains byte-equivalent item/count/components");
            check(frame.getItem().is(Items.EMERALD)&&!frame.isRemoved(),"same frame identity restored in place");check(extra.isRemoved(),"only new owned decoration removed without drops");
            check(actor.gameMode.getGameModeForPlayer()==GameType.SURVIVAL,"game mode unchanged");
            var result=row(actor,id);check(!result.get("hasPlayChanges").getAsBoolean()&&!result.get("restorePending").getAsBoolean()&&result.get("restoreError").getAsString().isEmpty(),"reset completion accurately reported");
            var settings=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").get(0).getAsJsonObject();settings.addProperty("interactionMode","view");
            check(BuildingSceneService.draftSaved(actor,doc).isEmpty(),"view mode configuration applied");BuildingSceneService.refresh(actor);
            actor.setGameMode(GameType.CREATIVE);check(!actor.gameMode.destroyBlock(stone),"view mode blocks creative direct destruction");
            var attack=new net.neoforged.neoforge.event.entity.player.AttackEntityEvent(actor,frame);BuildingSceneService.attackDecoration(attack);check(attack.isCanceled(),"view mode blocks frame attacks");
            check(!frame.hurt(level.damageSources().playerAttack(actor),1)&&!frame.hurt(level.damageSources().generic(),1)&&!frame.isRemoved()&&frame.getItem().is(Items.EMERALD),"view mode also blocks direct and environmental decoration damage");
            settings.addProperty("interactionMode","edit");check(BuildingSceneService.draftSaved(actor,doc).isEmpty(),"edit mode configuration applied");BuildingSceneService.refresh(actor);
            actor.setGameMode(GameType.ADVENTURE);check(!actor.gameMode.destroyBlock(stone),"edit mode still honors vanilla adventure restrictions");
            actor.setGameMode(GameType.SURVIVAL);actor.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.IRON_PICKAXE));check(actor.gameMode.destroyBlock(stone),"edit mode routes survival mining through native checks");
            check(level.getBlockState(stone).is(Blocks.DIRT)&&BuildingSceneService.visual(actor,stone,level.getBlockState(stone)).isAir(),"survival mining changes only gameplay overlay");
            act(actor,"restore",id,null);BuildingSceneService.flushPendingSaves();BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));
            BuildingSceneService.start(server,isolated);BuildingSceneService.refresh(actor);check(BuildingSceneService.visual(actor,stone,level.getBlockState(stone)).is(Blocks.STONE),"durable reset survives store restart");
            RealityMod.LOGGER.info("BUILDING_PLAY_RESET_PASS structure, native chest, frames, inventory, stale revision, author lock, restart");helper.succeed();
        }finally{
            if(frame!=null)frame.discard();if(extra!=null)extra.discard();BuildingPlaySnapshots.of(level).forget(id);BuildingSceneService.stop();unregister.run();BuildingSceneService.start(server,root);
        }
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void inherited_backdrop_uses_its_own_mode_and_observers_keep_their_view(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(level);var observer=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var unregister=ExternalEditorGameTests.onlineForTest(server,actor,observer);String id=UUID.randomUUID().toString(),phase=UUID.randomUUID().toString(),checkId=UUID.randomUUID().toString();
        var pos=helper.absolutePos(new BlockPos(2,2,2));var covered=pos.east(2);
        try{
            BuildingSceneService.start(server,root.resolve("building-play-owners-"+UUID.randomUUID()));
            for(var player:List.of(actor,observer)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());player.setPos(pos.getX(),pos.getY(),pos.getZ()-2);}
            level.setBlockAndUpdate(pos,Blocks.DIRT.defaultBlockState());level.setBlockAndUpdate(covered,Blocks.DIRT.defaultBlockState());
            var branch=new BuildingScene.Phase(phase,"view branch",1,"all",List.of(),new BuildingScene.Box(point(covered),point(covered)),true,"view");
            var flow=new BuildingScene.Flow(List.of(new BuildingScene.Check(checkId,"actor only",1,"all",List.of(),actor.getUUID().toString())),List.of(new BuildingScene.Link(UUID.randomUUID().toString(),"root",checkId),new BuildingScene.Link(UUID.randomUUID().toString(),checkId,phase)));
            var config=new BuildingScene.Config(id,"owners",level.dimension().location().toString(),new BuildingScene.Box(point(pos),point(covered)),0,List.of(branch),flow,true);var doc=document(config);
            act(actor,"record",id,doc);BuildingSceneService.recordCells(actor,Map.of(pos,new BuildingScene.Cell("minecraft:stone"),covered,new BuildingScene.Cell("minecraft:bricks")));
            var r=row(actor,id);var select=request("record",id,r.get("revision").getAsLong());select.addProperty("cardId",phase);BuildingSceneService.execute(actor,select,doc);BuildingSceneService.recordCells(actor,Map.of(covered,new BuildingScene.Cell("minecraft:glass")));
            act(actor,"publish",id,doc);BuildingSceneService.flushPendingSaves();act(actor,"stop",id,null);actor.setGameMode(GameType.SURVIVAL);
            BuildingSceneService.refresh(actor);BuildingSceneService.refresh(observer);
            check(BuildingSceneService.visual(actor,covered,level.getBlockState(covered)).is(Blocks.GLASS),"matching actor sees branch");
            check(BuildingSceneService.visual(observer,covered,level.getBlockState(covered)).is(Blocks.BRICKS),"other observer retains entry card");
            check(BuildingSceneService.playEditable(actor,pos)&&!BuildingSceneService.playEditable(actor,covered),"entry backdrop edit mode does not inherit branch view mode");
            try{act(observer,"restore",id,null);throw new GameTestAssertException("non-author reset accepted");}catch(IllegalStateException expected){}
            BuildingSceneService.recordCells(actor,Map.of(pos,new BuildingScene.Cell("minecraft:gold_block")));
            act(actor,"restore",id,null);BuildingSceneService.flushPendingSaves();BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));
            check(BuildingSceneService.visual(actor,pos,level.getBlockState(pos)).is(Blocks.STONE),"only entry gameplay delta reset");
            check(BuildingSceneService.visual(actor,covered,level.getBlockState(covered)).is(Blocks.GLASS)&&BuildingSceneService.visual(observer,covered,level.getBlockState(covered)).is(Blocks.BRICKS),"reset preserves conditions and player isolation");
            helper.succeed();
        }finally{BuildingPlaySnapshots.of(level).forget(id);BuildingSceneService.stop();unregister.run();BuildingSceneService.start(server,root);}
    }
    @GameTest(template="empty",timeoutTicks=80)
    public static void unloaded_reset_columns_do_not_starve_other_cards_or_force_chunks(GameTestHelper helper){
        var level=helper.getLevel();var near=helper.absolutePos(new BlockPos(2,2,2));var far=new BlockPos(2_000_000,near.getY(),2_000_000);
        String first=UUID.randomUUID().toString(),second=UUID.randomUUID().toString();
        var farBox=new BuildingScene.Box(point(far),point(far.offset(639,0,0)));var nearBox=new BuildingScene.Box(point(near),point(near));
        var root=new CompoundTag();var cards=new ListTag();
        for(int i=0;i<2;i++){
            var entry=new CompoundTag();entry.putString("key",(i==0?first:second)+":base");var columns=new ListTag();var box=i==0?farBox:nearBox;
            for(int col=0;col<(i==0?40:1);col++){
                var value=new CompoundTag();var p=i==0?far.offset(col*16,0,0):near;value.putLong("pos",new net.minecraft.world.level.ChunkPos(p).toLong());
                value.putLong("min",new BlockPos(box.min().x(),box.min().y(),box.min().z()).asLong());value.putLong("max",new BlockPos(box.max().x(),box.max().y(),box.max().z()).asLong());value.putBoolean("pending",true);columns.add(value);
            }
            entry.put("columns",columns);cards.add(entry);
        }
        root.put("cards",cards);var snapshots=BuildingPlaySnapshots.load(root,level.registryAccess());
        var a=BuildingScene.Recording.empty(new BuildingScene.Config(first,"unloaded",level.dimension().location().toString(),farBox,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true));
        var b=BuildingScene.Recording.empty(new BuildingScene.Config(second,"loaded",level.dimension().location().toString(),nearBox,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true));
        check(level.getChunkSource().getChunkNow(far.getX()>>4,far.getZ()>>4)==null,"far fixture starts unloaded");
        snapshots.tick(level,id->id.equals(first)?a:b);
        check(snapshots.pending(first)&&!snapshots.pending(second),"unloaded first card cannot starve loaded second card");
        check(snapshots.pending(first,new net.minecraft.world.level.ChunkPos(far).toLong())&&!snapshots.pending(first,new net.minecraft.world.level.ChunkPos(near).toLong()),"native restore lock is confined to pending columns");
        check(level.getChunkSource().getChunkNow(far.getX()>>4,far.getZ()>>4)==null,"reset does not force-load distant chunks");helper.succeed();
    }
    @GameTest(template="empty",timeoutTicks=80)
    public static void invalid_snapshot_scope_is_rejected_before_restore(GameTestHelper helper){
        var level=helper.getLevel();var pos=helper.absolutePos(new BlockPos(2,2,2));String id=UUID.randomUUID().toString();
        var root=new CompoundTag();var cards=new ListTag();var card=new CompoundTag();card.putString("key",id+":base");var columns=new ListTag();var column=new CompoundTag();
        column.putLong("pos",new net.minecraft.world.level.ChunkPos(pos).toLong());column.putLong("min",pos.asLong());column.putLong("max",pos.offset(2,2,2).asLong());
        var blocks=new ListTag();var block=new CompoundTag();block.putString("id","minecraft:chest");block.putInt("x",pos.getX()+1000);block.putInt("y",pos.getY());block.putInt("z",pos.getZ());blocks.add(block);column.put("blocks",blocks);columns.add(column);card.put("columns",columns);cards.add(card);root.put("cards",cards);
        try{BuildingPlaySnapshots.load(root,level.registryAccess());throw new GameTestAssertException("out-of-range native snapshot accepted");}catch(IllegalArgumentException expected){}
        block.putInt("x",pos.getX());var entities=new ListTag();var entity=new CompoundTag();entity.putString("id","minecraft:player");entity.putUUID("UUID",UUID.randomUUID());entities.add(entity);column.put("entities",entities);
        try{BuildingPlaySnapshots.load(root,level.registryAccess());throw new GameTestAssertException("player snapshot accepted");}catch(IllegalArgumentException expected){}
        helper.succeed();
    }
    @GameTest(template="empty",timeoutTicks=120)
    public static void gameplay_placement_and_explosion_preserve_original_world(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var unregister=ExternalEditorGameTests.onlineForTest(server,actor);String id=UUID.randomUUID().toString();
        var pos=helper.absolutePos(new BlockPos(2,2,2));var placed=pos.above();
        try{
            BuildingSceneService.start(server,root.resolve("building-play-explosion-"+UUID.randomUUID()));
            mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());actor.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-2);
            level.setBlockAndUpdate(pos,Blocks.DIRT.defaultBlockState());level.setBlockAndUpdate(placed,Blocks.AIR.defaultBlockState());
            var config=new BuildingScene.Config(id,"explosion",level.dimension().location().toString(),new BuildingScene.Box(point(pos),point(pos.offset(2,2,2))),0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);var doc=document(config);
            act(actor,"record",id,doc);BuildingSceneService.recordCells(actor,Map.of(pos,new BuildingScene.Cell("minecraft:stone"),placed,new BuildingScene.Cell("minecraft:air")));
            act(actor,"publish",id,doc);BuildingSceneService.flushPendingSaves();act(actor,"stop",id,null);BuildingSceneService.refresh(actor);
            var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
            actor.setGameMode(GameType.ADVENTURE);actor.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.LEVER,3));
            check(!actor.gameMode.useItemOn(actor,level,actor.getMainHandItem(),InteractionHand.MAIN_HAND,hit).consumesAction(),"adventure placement remains forbidden");
            check(actor.getMainHandItem().getCount()==3,"failed adventure placement consumes nothing");
            actor.setGameMode(GameType.SURVIVAL);
            java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent> deny=event->{if(event.getEntity()==actor)event.setCanceled(true);};
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(deny);
            try{
                check(!actor.gameMode.useItemOn(actor,level,actor.getMainHandItem(),InteractionHand.MAIN_HAND,hit).consumesAction(),"native placement protection can veto a gameplay edit");
                check(actor.getMainHandItem().getCount()==3&&level.getBlockState(placed).isAir()&&BuildingSceneService.visual(actor,placed,level.getBlockState(placed)).isAir(),"denied placement changes neither item nor layers");
            }finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(deny);}
            check(actor.gameMode.useItemOn(actor,level,actor.getMainHandItem(),InteractionHand.MAIN_HAND,hit).consumesAction(),"survival lever placement succeeds");
            check(actor.getMainHandItem().getCount()==2,"survival placement consumes exactly one item");
            check(BuildingNativeBackings.of(level).installed(placed)&&BuildingSceneService.visual(actor,placed,level.getBlockState(placed)).is(Blocks.LEVER),"interactive lever uses the coordinate-owned native backing");
            // Feed a deterministic, already-filtered blast list to the real native
            // finalize method: this exercises the production mixin and commit path.
            var blast=new net.minecraft.world.level.Explosion(level,actor,pos.getX(),pos.getY(),pos.getZ(),2,false,net.minecraft.world.level.Explosion.BlockInteraction.DESTROY,List.of(pos,placed));blast.finalizeExplosion(false);
            check(BuildingSceneService.visual(actor,pos,level.getBlockState(pos)).isAir(),"owned blast opens the editable structure");
            check(level.getBlockState(pos).is(Blocks.DIRT)&&level.getBlockState(placed).isAir(),"blast cannot write through into original world");
            act(actor,"restore",id,null);BuildingSceneService.flushPendingSaves();BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));
            check(BuildingSceneService.visual(actor,pos,level.getBlockState(pos)).is(Blocks.STONE),"explosion delta is recoverable");
            doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").get(0).getAsJsonObject().addProperty("interactionMode","view");
            check(BuildingSceneService.draftSaved(actor,doc).isEmpty(),"view settings accepted");BuildingSceneService.refresh(actor);
            new net.minecraft.world.level.Explosion(level,actor,pos.getX(),pos.getY(),pos.getZ(),2,true,net.minecraft.world.level.Explosion.BlockInteraction.DESTROY,List.of(pos)).finalizeExplosion(false);
            new net.minecraft.world.level.Explosion(level,null,pos.getX(),pos.getY(),pos.getZ(),2,true,net.minecraft.world.level.Explosion.BlockInteraction.DESTROY,List.of(pos)).finalizeExplosion(false);
            check(level.getBlockState(pos).is(Blocks.DIRT)&&BuildingSceneService.visual(actor,pos,level.getBlockState(pos)).is(Blocks.STONE),"view and ownerless blasts preserve both layers");helper.succeed();
        }finally{BuildingPlaySnapshots.of(level).forget(id);BuildingSceneService.stop();unregister.run();BuildingSceneService.start(server,root);}
    }
}
