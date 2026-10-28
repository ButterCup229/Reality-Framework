package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_building_live_qa") @PrefixGameTestTemplate(false)
public final class BuildingLiveGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static JsonObject request(String operation,String id,long revision){var body=new JsonObject();body.addProperty("operation",operation);body.addProperty("sceneId",id);body.addProperty("expectedRevision",revision);return body;}
    private static JsonObject act(ExternalEditorGameTests.Actor actor,String op,String id,JsonObject doc)throws Exception{
        var read=BuildingSceneService.execute(actor,request("read",id,0),null);long revision=0;
        for(var value:read.getAsJsonArray("entries")){var row=value.getAsJsonObject();if(row.get("id").getAsString().equals(id))revision=row.get("revision").getAsLong();}
        var body=request(op,id,revision);if(op.equals("record"))body.addProperty("cardId","base");return BuildingSceneService.execute(actor,body,doc);
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void shared_editing_live_updates_personal_original_mode_and_withdraw(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("building-live-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);var b=new ExternalEditorGameTests.Actor(level);var viewer=new ExternalEditorGameTests.Actor(level);
        a.admin=b.admin=true;a.setGameMode(GameType.CREATIVE);b.setGameMode(GameType.CREATIVE);var unregister=ExternalEditorGameTests.onlineForTest(server,a,b,viewer);
        var pos=h.absolutePos(new BlockPos(2,2,2));var other=pos.east();String id=UUID.randomUUID().toString();
        var config=new BuildingScene.Config(id,"共同建造",level.dimension().location().toString(),new BuildingScene.Box(new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ()),new BuildingScene.Pos(other.getX(),other.getY(),other.getZ())),BuildingScene.LOWEST_PRIORITY,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();var scenes=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes");scenes.add(new Gson().toJsonTree(config));
        try{
            BuildingSceneService.start(server,isolated);for(var p:List.of(a,b,viewer)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());p.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-2);}
            level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());level.setBlockAndUpdate(other,Blocks.DIRT.defaultBlockState());
            act(a,"record",id,doc);act(b,"record",id,doc);BuildingSceneService.record(a,pos,Blocks.GLASS.defaultBlockState());BuildingSceneService.record(b,other,Blocks.GOLD_BLOCK.defaultBlockState());
            check(BuildingSceneService.visual(a,other,level.getBlockState(other)).is(Blocks.GOLD_BLOCK)&&BuildingSceneService.visual(b,pos,level.getBlockState(pos)).is(Blocks.GLASS),"two creators see each other's incremental edits");
            BuildingSceneService.refresh(viewer);check(BuildingSceneService.visual(viewer,pos,level.getBlockState(pos)).is(Blocks.STONE),"unapplied draft stays private");
            act(a,"publish",id,doc);BuildingSceneService.refresh(viewer);BuildingSceneService.record(b,pos,Blocks.IRON_BLOCK.defaultBlockState());
            check(BuildingSceneService.visual(viewer,pos,level.getBlockState(pos)).is(Blocks.IRON_BLOCK),"already applied buildings update viewers without reload or publish");
            act(a,"record",id,doc);BuildingSceneService.record(a,pos,Blocks.GOLD_BLOCK.defaultBlockState());BuildingSceneService.record(b,pos,Blocks.GLASS.defaultBlockState());
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GLASS),"same coordinate resolves in server order without replacing unrelated cells");
            var original=act(a,"original",id,doc);check(original.get("editingOriginal").getAsBoolean(),"original mode is acknowledged");
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.STONE)&&BuildingSceneService.visual(viewer,pos,level.getBlockState(pos)).is(Blocks.GLASS),"original mode only removes the requesting creator's coverage");
            var click=new PlayerInteractEvent.LeftClickBlock(a,pos,Direction.UP,PlayerInteractEvent.LeftClickBlock.Action.START);BuildingSceneService.left(click);check(!click.isCanceled(),"original-mode vanilla breaking is not intercepted as card editing");
            level.setBlockAndUpdate(pos,Blocks.COPPER_BLOCK.defaultBlockState());check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.COPPER_BLOCK),"original edits are visible immediately");
            act(a,"resume",id,doc);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GLASS),"return uses applied rule, not a republished draft");
            act(a,"original",id,doc);a.admin=false;BuildingSceneService.refresh(a);a.admin=true;check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GLASS),"permission revocation removes the original override");
            act(a,"withdraw",id,doc);BuildingSceneService.refresh(b);check(BuildingSceneService.visual(b,pos,level.getBlockState(pos)).is(Blocks.COPPER_BLOCK),"withdraw clears collaborators and restores the current real original, not an old captured baseline");
            BuildingSceneService.flushPendingSaves();try(var disk=new BuildingSceneStore(isolated)){check(disk.get(id).published()==null&&disk.get(id).draft().selectedCells("base").get(new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ()).key()).block().equals("minecraft:glass"),"withdraw persists draft without application");}
            RealityMod.LOGGER.info("BUILDING_LIVE_PASS shared editors, server-order merge, private draft, live application, original mode permission and native editing, withdraw retains draft");h.succeed();
        }finally{unregister.run();a.discard();b.discard();viewer.discard();BuildingSceneService.start(server,root);}
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void custom_block_is_preserved_unless_building_priority_is_strictly_higher(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("building-priority-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var unregister=ExternalEditorGameTests.onlineForTest(server,a);var pos=h.absolutePos(new BlockPos(2,2,2));String id=UUID.randomUUID().toString();
        var p=new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ());var cfg=new BuildingScene.Config(id,"优先级",level.dimension().location().toString(),new BuildingScene.Box(p,p),-1,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();var scenes=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes");scenes.add(new Gson().toJsonTree(cfg));
        try{
            CreatorWorkbenchService.start(server,isolated);BuildingSceneService.start(server,isolated);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
            level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());act(a,"record",id,doc);BuildingSceneService.record(a,pos,Blocks.AIR.defaultBlockState());act(a,"publish",id,doc);act(a,"record",id,doc);a.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-3);
            UUID object=UUID.randomUUID();var flow=new BlockBlueprint(UUID.randomUUID(),new CanvasItemProgram(List.of(new CanvasItemProgram.Node(object,"自定义方块","minecraft:gold_block",null,true,List.of(),0,List.of()))),Map.of(),Map.of());
            UUID held=UUID.randomUUID();var heldCanvas=new CanvasItemProgram(List.of(new CanvasItemProgram.Node(held,"手持","minecraft:stone",null,true,List.of(),0,List.of())));var item=new ItemBlueprint(UUID.randomUUID(),"优先级方块","minecraft:stone","",ItemBlueprint.Capabilities.empty(),List.of(),Map.of(),Map.of(),heldCanvas,List.of(),Map.of(held,flow));CreatorWorkbenchService.publishExternalItem(a,item);
            var stack=BlueprintItem.create(item);a.setItemInHand(InteractionHand.MAIN_HAND,stack);var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos.below()).add(0,.5,0),Direction.UP,pos.below(),false);var placement=new net.minecraft.world.item.context.UseOnContext(a,InteractionHand.MAIN_HAND,hit);
            check(stack.useOn(placement).consumesAction(),"real item-use placement succeeds on projected air over native stone");var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"placement creates real custom block data");
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).getBlock() instanceof BlueprintBlock,"equal priority retains independent custom block");
            scenes.get(0).getAsJsonObject().addProperty("priority",0);check(BuildingSceneService.draftSaved(a,doc).isEmpty(),"valid applied settings hot-update");BuildingSceneService.refresh(a);
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).isAir(),"strictly higher building layer can cover custom block");check(level.getBlockEntity(pos)==block,"covering must never replace custom block data");
            scenes.get(0).getAsJsonObject().addProperty("priority",BuildingScene.LOWEST_PRIORITY);BuildingSceneService.draftSaved(a,doc);BuildingSceneService.refresh(a);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).getBlock() instanceof BlueprintBlock,"lower building layer reveals the same custom block");
            var click=new PlayerInteractEvent.LeftClickBlock(a,pos,Direction.UP,PlayerInteractEvent.LeftClickBlock.Action.START);BuildingSceneService.left(click);check(!click.isCanceled(),"retained custom block remains directly breakable while recording");
            RealityMod.LOGGER.info("BUILDING_PRIORITY_PASS equal retains object, higher building covers, lower reveals unchanged original entity");h.succeed();
        }finally{unregister.run();a.discard();CreatorWorkbenchService.start(server,root);BuildingSceneService.start(server,root);}
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void live_native_inventory_is_shared_but_never_part_of_original_world(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("building-native-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);var viewer=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var unregister=ExternalEditorGameTests.onlineForTest(server,a,viewer);
        var pos=h.absolutePos(new BlockPos(2,2,2));var p=new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ());String id=UUID.randomUUID().toString();
        var config=new BuildingScene.Config(id,"共享库存",level.dimension().location().toString(),new BuildingScene.Box(p,p),-100,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
        try{
            BuildingSceneService.start(server,isolated);level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());act(a,"record",id,doc);act(a,"publish",id,doc);act(a,"record",id,doc);
            BuildingSceneService.record(a,pos,Blocks.CHEST.defaultBlockState());
            var chest=(net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(pos);check(chest!=null,"live placement creates native functionality without reload");chest.setItem(0,new ItemStack(net.minecraft.world.item.Items.DIAMOND,7));
            BuildingSceneService.refresh(viewer);check(BuildingSceneService.nativeVisible(viewer,pos),"applied viewer can interact with same coordinate inventory");
            act(a,"original",id,doc);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.STONE)&&!BuildingSceneService.nativeVisible(a,pos),"original editor cannot see or access card-only inventory");
            var click=new PlayerInteractEvent.LeftClickBlock(a,pos,Direction.UP,PlayerInteractEvent.LeftClickBlock.Action.START);BuildingSceneService.left(click);
            check(click.isCanceled()&&BuildingSceneService.visual(a,pos,level.getBlockState(pos)).isAir(),"original-mode breaking edits original structure only");check(level.getBlockEntity(pos)==chest&&chest.getItem(0).getCount()==7,"editing original leaves live inventory intact");
            act(a,"withdraw",id,doc);check(level.getBlockState(pos).isAir()&&level.getBlockEntity(pos)==null,"withdraw physically restores edited original without residual chest");
            var persistence=isolated.resolve("native-backings-roundtrip.nbt");java.nio.file.Files.createDirectories(isolated);
            net.minecraft.nbt.NbtIo.writeCompressed(BuildingNativeBackings.of(level).save(new net.minecraft.nbt.CompoundTag(),level.registryAccess()),persistence);
            var decoded=BuildingNativeBackings.load(net.minecraft.nbt.NbtIo.readCompressed(persistence,net.minecraft.nbt.NbtAccounter.unlimitedHeap()),level.registryAccess());
            decoded.update(level,id,Map.of(pos,Blocks.CHEST.defaultBlockState()),null,key->key.equals(id));
            check(((net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(pos)).getItem(0).getCount()==7,"disk-decoded coordinate data restores inventory");
            decoded.forget(level,id,key->false);check(level.getBlockState(pos).isAir(),"disk-decoded original structure is retained");
            act(a,"publish",id,doc);var restored=(net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(pos);check(restored!=null&&restored.getItem(0).getCount()==7,"reapplication restores archived inventory exactly once");
            act(a,"withdraw",id,doc);BuildingSceneService.start(server,isolated);act(a,"publish",id,doc);check(((net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(pos)).getItem(0).getCount()==7,"service restart keeps coordinate inventory");
            act(a,"withdraw",id,doc);check(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(pos).inflate(1)).isEmpty(),"withdraw never spills archived contents into duplicate drops");
            RealityMod.LOGGER.info("BUILDING_NATIVE_PASS live placement, shared inventory, original editing, withdrawal/reapply, no duplicate drops");h.succeed();
        }finally{unregister.run();a.discard();viewer.discard();BuildingSceneService.start(server,root);}
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void shared_pending_slices_and_light_payload_roundtrip(GameTestHelper h){
        var expected=new HashSet<BlockPos>();var pending=new BuildingPendingSet();var random=new Random(87);
        for(int i=0;i<8192;i++){var pos=new BlockPos(random.nextInt(128)-64,random.nextInt(128)-64,random.nextInt(128)-64);pending.add(pos);expected.add(pos);}
        check(pending.equals(expected),"bit coordinates preserve negative positions");var copy=new BuildingPendingSet();copy.addAll(pending);
        var packed=new BuildingBlockMap();var plain=new HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();var list=new BuildingPositionList();
        for(var pos:expected){var state=(pos.getX()&1)==0?Blocks.STONE.defaultBlockState():Blocks.GLASS.defaultBlockState();packed.put(pos,state);plain.put(pos,state);list.add(pos);}
        check(packed.equals(plain)&&new HashSet<>(list).equals(expected),"packed render map and chunk membership preserve negative coordinates and states");
        var removed=new HashSet<BlockPos>();var iterator=copy.iterator();int n=0;while(iterator.hasNext()){var pos=iterator.next();iterator.hasNext();if(n++%2==0){iterator.remove();removed.add(pos);}}
        var remaining=new HashSet<>(expected);remaining.removeAll(removed);check(copy.equals(remaining)&&pending.equals(expected),"iterator removal across slices is isolated from shared masks");
        pending.clear();pending.addAll(copy);copy.add(new BlockPos(-200,130,-100));check(pending.equals(remaining),"new entries do not mutate a shared source");
        pending.prioritize(BlockPos.ZERO);check(pending.equals(remaining),"near-first ordering retains every coordinate");
        var values=new LinkedHashMap<BlockPos,Boolean>();for(var pos:expected)values.put(pos,(pos.getX()&1)==0);
        var payload=new com.reality.neoforge.network.creator.BuildingSceneLightPayload(net.minecraft.resources.ResourceLocation.parse("minecraft:overworld"),values);
        var buffer=new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());try{
            var codec=com.reality.neoforge.network.creator.BuildingSceneLightPayload.STREAM_CODEC;codec.encode(buffer,payload);check(codec.decode(buffer).equals(payload)&&!buffer.isReadable(),"light packet round-trips all positions and ownership flags");
        }finally{buffer.release();}
        RealityMod.LOGGER.info("BUILDING_SLICE_CODEC_PASS shared masks, negative positions, iterator boundary removal, packet roundtrip");h.succeed();
    }
}
