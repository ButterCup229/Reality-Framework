package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.variables.ExternalVariableService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_building_qa") @PrefixGameTestTemplate(false)
public final class BuildingSceneGameTests {
    private static BuildingSceneStore.Entry readSaved(java.nio.file.Path directory, String id) throws java.io.IOException {
        try (var store = BuildingSceneStore.open(directory, path -> new com.reality.common.creator.building.BuildingHybridStorage(path, BuildingMcaDeltas::new))) {
            return store.get(id);
        }
    }
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static JsonObject request(String op,String id,long revision){var r=new JsonObject();r.addProperty("operation",op);r.addProperty("sceneId",id);r.addProperty("expectedRevision",revision);return r;}
    private static long revision(ExternalEditorGameTests.Actor a,String id)throws Exception{var read=BuildingSceneService.execute(a,request("read",id,0),null);for(var row:read.getAsJsonArray("entries"))if(row.getAsJsonObject().get("id").getAsString().equals(id))return row.getAsJsonObject().get("revision").getAsLong();return 0;}
    private static JsonObject cardRequest(String op,String id,long revision,String card){var request=request(op,id,revision);request.addProperty("cardId",card);return request;}
    private static BuildingScene.Pos scenePos(BlockPos pos){return new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ());}
    @GameTest(template="empty",timeoutTicks=100)
    public static void card_graph_hides_native_functionality_without_deleting_coordinate_data(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("building-cards-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var b=new ExternalEditorGameTests.Actor(level);var unregister=ExternalEditorGameTests.onlineForTest(server,a,b);
        var pos=h.absolutePos(new BlockPos(2,2,2));var other=pos.east(2);var fresh=pos.east(4);String id=UUID.randomUUID().toString(),hidden=UUID.randomUUID().toString(),stone=UUID.randomUUID().toString(),copy=UUID.randomUUID().toString(),newCard=UUID.randomUUID().toString(),checkA=UUID.randomUUID().toString(),checkB=UUID.randomUUID().toString(),checkC=UUID.randomUUID().toString();
        var view=VariableId.parse("buildingcards:view");var box=new BuildingScene.Box(scenePos(pos),scenePos(fresh));var one=new BuildingScene.Box(scenePos(pos),scenePos(pos));var far=new BuildingScene.Box(scenePos(fresh),scenePos(fresh));
        var checks=List.of(new BuildingScene.Check(checkA,"空气",10,"all",List.of(new BuildingScene.Condition("player",view.toString(),"==",1))),new BuildingScene.Check(checkB,"石头",20,"all",List.of(new BuildingScene.Condition("player",view.toString(),"==",2))),new BuildingScene.Check(checkC,"新箱子",30,"all",List.of(new BuildingScene.Condition("player",view.toString(),"==",3))));
        var links=new ArrayList<BuildingScene.Link>();for(var pair:List.of(new String[]{checkA,hidden},new String[]{checkB,stone},new String[]{checkC,newCard})){links.add(new BuildingScene.Link(UUID.randomUUID().toString(),"root",pair[0]));links.add(new BuildingScene.Link(UUID.randomUUID().toString(),pair[0],pair[1]));}
        var config=new BuildingScene.Config(id,"坐标共享",level.dimension().location().toString(),box,BuildingScene.LOWEST_PRIORITY,List.of(new BuildingScene.Phase(hidden,"空气建筑",10,"all",List.of(),one,true),new BuildingScene.Phase(stone,"石头建筑",10,"all",List.of(),one,true),new BuildingScene.Phase(copy,"独立副本",10,"all",List.of(),one,true),new BuildingScene.Phase(newCard,"远处箱子",10,"all",List.of(),far,true)),new BuildingScene.Flow(checks,links),true);
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[{\"id\":\"buildingcards:view\",\"domain\":\"player\",\"name\":\"视角\",\"initial\":0}],\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
        try{
            BuildingSceneService.start(server,isolated);for(var p:List.of(a,b)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());p.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-2);}
            ExternalVariableService.execute(a,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);ah.set(view,0);bh.set(view,2);
            level.setBlockAndUpdate(pos,Blocks.CHEST.defaultBlockState());level.setBlockAndUpdate(other,Blocks.CHEST.defaultBlockState());level.setBlockAndUpdate(fresh,Blocks.AIR.defaultBlockState());
            var chest=(net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(pos);var second=(net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(other);chest.setItem(0,new ItemStack(Items.DIAMOND,8));second.setItem(0,new ItemStack(Items.EMERALD,3));
            BuildingSceneService.execute(a,cardRequest("record",id,0,"base"),doc);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).isAir(),"new blank card is air, including over real chest");check(level.getBlockEntity(pos)==chest&&chest.getItem(0).getCount()==8,"blank preview does not destroy inventory");
            BuildingSceneService.execute(a,request("stop",id,0),doc);BuildingSceneService.execute(a,cardRequest("capture",id,revision(a,id),"base"),doc);BuildingSceneService.flushPendingSaves();check(readSaved(isolated,id).draft().base().get(scenePos(pos).key()).block().startsWith("minecraft:chest"),"explicit import includes the functional appearance");
            BuildingSceneService.execute(a,cardRequest("record",id,revision(a,id),hidden),doc);ah.set(view,2);BuildingSceneService.record(a,pos,Blocks.AIR.defaultBlockState());check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).isAir(),"editing target stays selected card, not numeric active card");
            BuildingSceneService.execute(a,cardRequest("record",id,revision(a,id),stone),doc);BuildingSceneService.record(a,pos,Blocks.STONE.defaultBlockState());
            BuildingSceneService.execute(a,cardRequest("record",id,revision(a,id),newCard),doc);BuildingSceneService.record(a,fresh,Blocks.CHEST.defaultBlockState());check(level.getBlockEntity(fresh) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity,"active authoring acquires a native backing for the new functional block");
            BuildingSceneService.flushPendingSaves();check(readSaved(isolated,id).published()==null,"acquiring the editing backing must not publish the draft");
            BuildingSceneService.execute(a,request("stop",id,0),doc);
            long sourceRevision=revision(a,id);var duplicate=request("clone",id,sourceRevision);String copyId=UUID.randomUUID().toString();duplicate.addProperty("copyId",copyId);var copies=new JsonArray();var copyRequest=new JsonObject();copyRequest.addProperty("sceneId",id);copyRequest.addProperty("revision",sourceRevision);copyRequest.addProperty("from",stone);copyRequest.addProperty("to",copy);copies.add(copyRequest);duplicate.add("copies",copies);BuildingSceneService.execute(a,duplicate,doc);
            BuildingSceneService.execute(a,cardRequest("record",id,revision(a,id),copy),doc);BuildingSceneService.record(a,pos,Blocks.GLASS.defaultBlockState());BuildingSceneService.execute(a,request("stop",id,0),doc);long copiedRevision=revision(a,id);BuildingSceneService.execute(a,duplicate,doc);check(revision(a,id)==copiedRevision,"lost clone receipt retries never overwrite later edits");
            BuildingSceneService.flushPendingSaves();var draft=readSaved(isolated,id).draft();check(draft.cardCells(stone).get(scenePos(pos).key()).block().equals("minecraft:stone")&&draft.cardCells(copy).get(scenePos(pos).key()).block().equals("minecraft:glass"),"copied recorded content is independent");
            ah.set(view,0);BuildingSceneService.execute(a,request("publish",id,revision(a,id)),doc);BuildingSceneService.refresh(b);check(level.getBlockEntity(fresh) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity,"published card keeps its coordinate-owned native backing");check(BuildingSceneService.visual(a,fresh,level.getBlockState(fresh)).isAir(),"other card does not show the new backing");
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.CHEST)&&BuildingSceneService.visual(b,pos,level.getBlockState(pos)).is(Blocks.STONE),"same native chest displays differently to two viewers");
            var publishedBefore=readSaved(isolated,id).published();
            var preview=BuildingSceneService.execute(a,cardRequest("preview",id,revision(a,id),copy),doc);BuildingSceneService.refresh(b);
            check(preview.get("previewCard").getAsString().equals(copy)&&preview.get("recording").getAsString().isEmpty(),"preview selects explicit card without enabling recording");
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GLASS)&&BuildingSceneService.visual(b,pos,level.getBlockState(pos)).is(Blocks.STONE),"only requesting administrator sees preview override");
            check(level.getBlockEntity(pos)==chest&&chest.getItem(0).getCount()==8&&readSaved(isolated,id).published().equals(publishedBefore),"preview does not mutate native backing, inventory or publication");
            BuildingSceneService.execute(a,request("preview_stop",id,0),null);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.CHEST),"preview stop restores own condition-selected branch");
            boolean previewDenied=false;try{BuildingSceneService.execute(b,cardRequest("preview",id,revision(a,id),copy),doc);}catch(IllegalStateException expected){previewDenied=true;}check(previewDenied,"ordinary player cannot preview administrator draft");
            BuildingSceneService.execute(a,cardRequest("preview",id,revision(a,id),copy),doc);a.admin=false;BuildingSceneService.refresh(a);a.admin=true;
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.CHEST),"revoked administrator override is removed");
            RealityMod.LOGGER.info("BUILDING_PERSONAL_PREVIEW_PASS administrator-only explicit switch, other viewer unchanged, native data and publication untouched, stop and permission revocation restore conditions");
            var deny=new PlayerInteractEvent.RightClickBlock(b,InteractionHand.MAIN_HAND,pos,new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false));BuildingSceneService.right(deny);check(deny.isCanceled(),"chest projected as stone cannot be opened");
            var update=ClientboundBlockEntityDataPacket.create(chest);var lid=new ClientboundBlockEventPacket(pos,Blocks.CHEST,1,1);check(BuildingSceneService.suppressNativePacket(b,update)&&BuildingSceneService.suppressNativePacket(b,lid)&&!BuildingSceneService.suppressNativePacket(a,update),"hidden or replaced functional data/events are suppressed only for that viewer");
            check(com.reality.neoforge.compat.jade.JadeServerProtection.denyBlock(b,pos),"Jade cannot inspect the real chest through its stone appearance");
            BuildingSceneService.execute(a,cardRequest("record",id,revision(a,id),stone),doc);BuildingSceneService.record(a,pos,Blocks.BARREL.defaultBlockState());BuildingSceneService.execute(a,request("publish",id,revision(a,id)),doc);BuildingSceneService.refresh(b);
            var barrelUse=new PlayerInteractEvent.RightClickBlock(b,InteractionHand.MAIN_HAND,pos,new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false));BuildingSceneService.right(barrelUse);check(BuildingSceneService.visual(b,pos,level.getBlockState(pos)).is(Blocks.BARREL)&&barrelUse.isCanceled()&&level.getBlockEntity(pos)==chest,"even another functional appearance cannot operate or replace the original chest");
            var menu=net.minecraft.world.inventory.ChestMenu.threeRows(7,a.getInventory(),chest);a.containerMenu=menu;BuildingSceneService.menuOpened(new net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Open(a,menu));ah.set(view,1);check(!BuildingSceneService.enforceMenu(a,true)&&a.containerMenu==a.inventoryMenu,"switch to air closes already-open native menu before next action");
            check(chest.getItem(0).getCount()==8&&second.getItem(0).is(Items.EMERALD)&&second.getItem(0).getCount()==3,"different positions retain different inventory data");
            ah.set(view,0);bh.set(view,0);BuildingSceneService.refresh(a);BuildingSceneService.refresh(b);var am=net.minecraft.world.inventory.ChestMenu.threeRows(8,a.getInventory(),chest);var bm=net.minecraft.world.inventory.ChestMenu.threeRows(9,b.getInventory(),chest);am.clicked(0,1,net.minecraft.world.inventory.ClickType.PICKUP,a);check(bm.getSlot(0).getItem().getCount()==4,"same coordinate shares one native inventory");
            ah.set(view,3);BuildingSceneService.refresh(a);check(BuildingSceneService.visual(a,fresh,level.getBlockState(fresh)).is(Blocks.CHEST),"new native backing visible in its own branch");
            ah.set(view,1);BuildingSceneService.refresh(a);var hiddenUse=new PlayerInteractEvent.RightClickBlock(a,InteractionHand.MAIN_HAND,pos,new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false));BuildingSceneService.right(hiddenUse);check(hiddenUse.isCanceled(),"air also blocks native interaction");
            BuildingSceneService.start(server,isolated);ah.set(view,0);BuildingSceneService.refresh(a);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.CHEST)&&chest.getItem(0).getCount()==4&&level.getBlockEntity(pos)==chest,"reload and reveal never refill or replace inventory");
            RealityMod.LOGGER.info("BUILDING_CARDS_SHARED_PASS blank/import, explicit card editing, independent ranges and copied snapshots, idempotent copy, upload isolation, same-coordinate shared data, stone/air denial, menu closure, native packet filtering, draft backing ownership without publication, independent positions, reload");h.succeed();
        }finally{a.containerMenu=a.inventoryMenu;b.containerMenu=b.inventoryMenu;unregister.run();a.discard();b.discard();BuildingSceneService.start(server,root);}
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void functional_blocks_remain_real_shared_and_untouched(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("building-functions-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var b=new ExternalEditorGameTests.Actor(level);var unregister=ExternalEditorGameTests.onlineForTest(server,a,b);
        var pos=h.absolutePos(new BlockPos(2,2,2));var wall=pos.east(4);String id=UUID.randomUUID().toString(),phase=UUID.randomUUID().toString();var view=VariableId.parse("buildingfunctions:view");
        var config=new BuildingScene.Config(id,"只改建筑",level.dimension().location().toString(),new BuildingScene.Box(new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ()),new BuildingScene.Pos(wall.getX(),wall.getY(),wall.getZ())),BuildingScene.LOWEST_PRIORITY,List.of(new BuildingScene.Phase(phase,"另一状态",10,"all",List.of(new BuildingScene.Condition("player",view.toString(),">=",1)))));
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[{\"id\":\"buildingfunctions:view\",\"domain\":\"player\",\"name\":\"视角\",\"initial\":0}],\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
        try{
            BuildingSceneService.start(server,isolated);for(var p:List.of(a,b)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());p.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-2);}
            ExternalVariableService.execute(a,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());var ah=mod.getHolderBridge().ofPlayer(a);ah.set(view,0);mod.getHolderBridge().ofPlayer(b).set(view,1);
            level.setBlockAndUpdate(pos,Blocks.CHEST.defaultBlockState());level.setBlockAndUpdate(pos.east(),Blocks.BARREL.defaultBlockState());level.setBlockAndUpdate(pos.east(2),Blocks.OAK_SIGN.defaultBlockState());level.setBlockAndUpdate(pos.east(3),Blocks.FURNACE.defaultBlockState());level.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState());
            var chest=(net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(pos);var diamonds=new ItemStack(Items.DIAMOND,8);diamonds.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("共用原物品"));chest.setItem(0,diamonds);
            var furnace=(net.minecraft.world.level.block.entity.FurnaceBlockEntity)level.getBlockEntity(pos.east(3));furnace.setItem(0,new ItemStack(Items.RAW_IRON,3));furnace.setItem(1,new ItemStack(Items.COAL,2));
            var before=new LinkedHashMap<BlockPos,net.minecraft.nbt.CompoundTag>();for(int i=0;i<4;i++){var at=pos.east(i);before.put(at,level.getBlockEntity(at).saveWithFullMetadata(level.registryAccess()));}
            var capture=BuildingSceneService.execute(a,request("capture",id,0),doc);
            // Random GameTest coordinates can straddle two sections. Wait for the normal
            // scanner to finish before asserting on the saved inventory-excluding draft.
            for(int i=0;capture.has("scan")&&i<10;i++){
                BuildingSceneService.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,server));
                capture=BuildingSceneService.execute(a,request("read",id,0),null);
            }
            check(!capture.has("scan"),"capture completed");
            BuildingSceneService.flushPendingSaves();var stored=readSaved(isolated,id);check(stored.draft().original().size()==1,"capture only contains the structural wall, no functional block data");
            for(var entry:before.entrySet())check(entry.getValue().equals(level.getBlockEntity(entry.getKey()).saveWithFullMetadata(level.registryAccess())),"capture never reads into or modifies original functionality");
            check(!new Gson().toJson(stored).contains("共用原物品"),"no inventory or private data in recording");check(stored.published()==null&&!stored.enabled(),"capture never publishes");
            for(var functional:List.of(Blocks.CHEST,Blocks.FURNACE,Blocks.HOPPER,Blocks.OAK_SIGN,Blocks.OAK_DOOR,Blocks.LEVER,Blocks.STONE_BUTTON,Blocks.CRAFTING_TABLE,Blocks.RAIL,Blocks.PISTON,Blocks.OAK_PRESSURE_PLATE))check(BuildingSceneBlocks.shared(functional.defaultBlockState()),"functional classification: "+functional);
            for(var structural:List.of(Blocks.STONE,Blocks.GLASS,Blocks.GLASS_PANE,Blocks.OAK_STAIRS,Blocks.OAK_SLAB,Blocks.OAK_FENCE))check(!BuildingSceneBlocks.shared(structural.defaultBlockState()),"structural classification: "+structural);
            BuildingSceneService.execute(a,request("record",id,revision(a,id)),doc);BuildingSceneService.record(a,wall,Blocks.DIRT.defaultBlockState());ah.set(view,1);BuildingSceneService.record(a,wall,Blocks.GLASS.defaultBlockState());
            boolean denied=false;try{BuildingSceneService.record(a,pos,Blocks.AIR.defaultBlockState());}catch(IllegalArgumentException expected){denied=true;}check(denied&&level.getBlockEntity(pos)==chest,"recording cannot remove a real shared chest");
            denied=false;try{BuildingSceneService.record(a,wall,Blocks.CHEST.defaultBlockState());}catch(IllegalArgumentException expected){denied=true;}check(denied,"recording cannot create state-specific containers");
            a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.DIRT));var use=new PlayerInteractEvent.RightClickBlock(a,InteractionHand.MAIN_HAND,pos,new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false));BuildingSceneService.right(use);check(!use.isCanceled()&&use.getUseBlock()!=net.neoforged.neoforge.common.util.TriState.FALSE,"native chest interaction passes through even while recording");
            ah.set(view,0);BuildingSceneService.execute(a,request("publish",id,revision(a,id)),doc);BuildingSceneService.refresh(b);
            check(BuildingSceneService.visual(a,wall,level.getBlockState(wall)).is(Blocks.DIRT)&&BuildingSceneService.visual(b,wall,level.getBlockState(wall)).is(Blocks.GLASS),"players see different structure");
            for(var p:List.of(a,b))for(var entry:before.entrySet())check(!BuildingSceneService.managed(p,entry.getKey())&&BuildingSceneService.visual(p,entry.getKey(),level.getBlockState(entry.getKey()))==level.getBlockState(entry.getKey()),"same real functional blocks for every observer");
            var packet=ClientboundBlockEntityDataPacket.create(chest);check(BuildingSceneService.project(a,packet)==packet,"functional native packets are not replaced");
            var event=new ClientboundBlockEventPacket(pos,Blocks.CHEST,1,1);check(BuildingSceneService.project(b,event)==event,"native chest lid events pass through");
            check(net.minecraft.world.level.block.entity.HopperBlockEntity.getContainerAt(level,pos)==chest&&level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,pos,Direction.UP)!=null,"original automation is not intercepted");
            var am=net.minecraft.world.inventory.ChestMenu.threeRows(1,a.getInventory(),chest);var bm=net.minecraft.world.inventory.ChestMenu.threeRows(2,b.getInventory(),chest);am.clicked(0,1,net.minecraft.world.inventory.ClickType.PICKUP,a);check(chest.getItem(0).getCount()==4&&bm.getSlot(0).getItem().getCount()==4,"different building states share the same native chest inventory");
            ah.set(view,1);BuildingSceneService.refresh(a);check(chest.getItem(0).getCount()==4&&am.stillValid(a),"state switch leaves native inventory and menu alone");
            var off=request("enable",id,revision(a,id));off.addProperty("enabled",false);BuildingSceneService.execute(a,off,doc);BuildingSceneService.start(server,isolated);check(level.getBlockEntity(pos)==chest&&chest.getItem(0).getCount()==4,"disable/reload never refills or replaces functional blocks");
            check(before.get(pos.east(3)).equals(furnace.saveWithFullMetadata(level.registryAccess())),"furnace configuration is not rewritten");
            check(!java.nio.file.Files.exists(isolated.resolve("building-inventories")),"building module creates no inventory store");
            RealityMod.LOGGER.info("BUILDING_FUNCTIONAL_SERVER_PASS functional capture exclusion, original NBT intact, structural types, recording guards, native menus/packets/automation, cross-state shared inventory, toggle/reload no replacement");h.succeed();
        }finally{unregister.run();a.discard();b.discard();BuildingSceneService.start(server,root);}
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void sparse_recording_observers_native_collision_packets_and_reload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("buildings-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var b=new ExternalEditorGameTests.Actor(level);var unregister=ExternalEditorGameTests.onlineForTest(server,a,b);
        String id=UUID.randomUUID().toString(),worldPhase=UUID.randomUUID().toString(),playerPhase=UUID.randomUUID().toString();var pos=h.absolutePos(new BlockPos(2,3,2));var air=pos.above();
        var config=new BuildingScene.Config(id,"试验建筑",level.dimension().location().toString(),new BuildingScene.Box(new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ()),new BuildingScene.Pos(pos.getX()+3,pos.getY()+3,pos.getZ()+3)),BuildingScene.LOWEST_PRIORITY,List.of(
            new BuildingScene.Phase(worldPhase,"世界变化",10,"all",List.of(new BuildingScene.Condition("world","buildingqa:time",">=",1))),new BuildingScene.Phase(playerPhase,"个人变化",20,"all",List.of(new BuildingScene.Condition("player","buildingqa:view","==",2)))));
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[{\"id\":\"buildingqa:time\",\"name\":\"年代\",\"domain\":\"world\",\"initial\":0},{\"id\":\"buildingqa:view\",\"name\":\"视角\",\"domain\":\"player\",\"initial\":0}],\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
        try{
            BuildingSceneService.start(server,isolated);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());ExternalVariableService.execute(a,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());
            var time=VariableId.parse("buildingqa:time");var view=VariableId.parse("buildingqa:view");var bridge=mod.getHolderBridge();bridge.ofLevel(level).set(time,0);bridge.ofPlayer(a).set(view,0);bridge.ofPlayer(b).set(view,2);
            level.setBlockAndUpdate(pos,Blocks.WHITE_CONCRETE.defaultBlockState());level.setBlockAndUpdate(air,Blocks.AIR.defaultBlockState());a.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-2);b.setPos(a.position());
            boolean denied=false;try{BuildingSceneService.execute(b,request("record",id,0),doc);}catch(IllegalStateException expected){denied=true;}check(denied,"non-creator cannot record");
            BuildingSceneService.execute(a,request("record",id,0),doc);bridge.ofLevel(level).set(time,1);BuildingSceneService.refresh(a);
            BuildingSceneService.record(a,pos,Blocks.DIRT.defaultBlockState());BuildingSceneService.refresh(b);
            check(level.getBlockState(pos).is(Blocks.WHITE_CONCRETE),"recording never writes real block");check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.DIRT),"creator sees current draft");check(BuildingSceneService.visual(b,pos,level.getBlockState(pos)).is(Blocks.WHITE_CONCRETE),"draft is not leaked to another observer");
            // A clicked face can be outside the range; only the actual placement destination matters.
            BuildingSceneService.record(a,pos,Blocks.AIR.defaultBlockState());a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.OAK_STAIRS));var clicked=pos.west();level.setBlockAndUpdate(clicked,Blocks.STONE.defaultBlockState());
            var place=new PlayerInteractEvent.RightClickBlock(a,InteractionHand.MAIN_HAND,clicked,new BlockHitResult(Vec3.atCenterOf(clicked),Direction.EAST,clicked,false));BuildingSceneService.right(place);check(place.isCanceled(),"boundary placement is intercepted");check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.OAK_STAIRS),"full placement state recorded");check(level.getBlockState(pos).is(Blocks.WHITE_CONCRETE),"placement leaves original intact");
            BuildingSceneService.record(a,pos,Blocks.DIRT.defaultBlockState());BuildingSceneService.record(a,air,Blocks.STONE.defaultBlockState());
            bridge.ofPlayer(a).set(view,2);BuildingSceneService.record(a,pos,Blocks.GLASS.defaultBlockState());BuildingSceneService.record(a,air,Blocks.AIR.defaultBlockState());bridge.ofPlayer(a).set(view,0);
            var pub=BuildingSceneService.execute(a,request("publish",id,revision(a,id)),doc);check(pub.getAsJsonArray("entries").get(0).getAsJsonObject().get("enabled").getAsBoolean(),"explicit upload enables");BuildingSceneService.refresh(a);BuildingSceneService.refresh(b);
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.DIRT)&&BuildingSceneService.visual(b,pos,level.getBlockState(pos)).is(Blocks.GLASS),"world and player state coexist");
            var packet=new ClientboundBlockUpdatePacket(pos,Blocks.WHITE_CONCRETE.defaultBlockState());check(((ClientboundBlockUpdatePacket)BuildingSceneService.project(a,packet)).getBlockState().is(Blocks.DIRT),"A projection");check(((ClientboundBlockUpdatePacket)BuildingSceneService.project(b,packet)).getBlockState().is(Blocks.GLASS),"B projection");check(packet.getBlockState().is(Blocks.WHITE_CONCRETE),"shared broadcast packet immutable");
            var box=new AABB(air).deflate(.1);check(level.getBlockCollisions(a,box).iterator().hasNext(),"server collision uses A solid projection in actual air");check(!level.getBlockCollisions(b,box).iterator().hasNext(),"server collision uses B air projection");
            Vec3 from=Vec3.atCenterOf(air).add(0,0,-2),to=Vec3.atCenterOf(air);check(level.clip(new ClipContext(from,to,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,a)).getType()==HitResult.Type.BLOCK,"server ray can hit virtual block");check(level.clip(new ClipContext(from,to,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,b)).getType()==HitResult.Type.MISS,"server ray respects other observer");
            b.setPos(air.getX()+.5,air.getY()-.12,air.getZ()+.5);check(!b.isInWall(),"air view is not suffocating");
            BuildingSceneService.execute(a,request("record",id,revision(a,id)),doc);BuildingSceneService.record(a,pos,Blocks.GOLD_BLOCK.defaultBlockState());check(BuildingSceneService.visual(b,pos,level.getBlockState(pos)).is(Blocks.GLASS),"live edits preserve the other viewer's different selected card");
            boolean specialDenied=false;try{BuildingSceneService.record(a,pos,Blocks.FURNACE.defaultBlockState());}catch(IllegalArgumentException expected){specialDenied=true;}check(specialDenied,"machine ticking is not silently pretended");
            BuildingSceneService.execute(a,request("stop",id,0),doc);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GOLD_BLOCK),"stop returns to the live applied version");
            var disable=request("enable",id,revision(a,id));disable.addProperty("enabled",false);BuildingSceneService.execute(a,disable,doc);BuildingSceneService.refresh(b);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.WHITE_CONCRETE),"disable restores original");
            BuildingSceneService.start(server,isolated);var disk=readSaved(isolated,id);check(disk.draft().selected(worldPhase).get(new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ()).key()).equals("minecraft:gold_block"),"autosave survives reload");check(!disk.enabled(),"disabled state survives reload");var enable=request("enable",id,revision(a,id));enable.addProperty("enabled",true);BuildingSceneService.execute(a,enable,doc);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GOLD_BLOCK),"reenable uses the latest saved live building");
            level.setBlockAndUpdate(pos,Blocks.CHEST.defaultBlockState());check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.CHEST),"existing block entity wins");
            RealityMod.LOGGER.info("BUILDING_SCENE_SERVER_PASS sparse recording, permissions, unchanged real world, boundary placement, per-viewer states, native ray/collision, immutable packets, published isolation, capacity types, toggle and reload");h.succeed();
        }finally{unregister.run();a.discard();b.discard();BuildingSceneService.start(server,root);}
    }
}
