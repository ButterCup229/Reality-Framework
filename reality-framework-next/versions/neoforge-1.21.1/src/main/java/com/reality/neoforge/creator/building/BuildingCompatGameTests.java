package com.reality.neoforge.creator.building;
import com.reality.neoforge.compat.ae2.BuildingMultipartCompat;

import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_building_compat_qa") @PrefixGameTestTemplate(false)
public final class BuildingCompatGameTests {
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    @GameTest(template="empty",timeoutTicks=100)
    public static void native_floodfill_keeps_limit_without_upfront_six_million_capacity(GameTestHelper h)throws Exception{
        var flood=Class.forName("earth.terrarium.adastra.common.utils.floodfill.FloodFill3D");
        var predicate=Class.forName("earth.terrarium.adastra.common.utils.floodfill.FloodFill3D$SolidBlockPredicate");
        var run=flood.getMethod("run",net.minecraft.world.level.Level.class,BlockPos.class,int.class,predicate,boolean.class);
        var pos=h.absolutePos(new BlockPos(2,2,2));
        Object sealed=java.lang.reflect.Proxy.newProxyInstance(predicate.getClassLoader(),new Class<?>[]{predicate},(proxy,method,args)->false);
        var allocation=(com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        for(boolean ordered:new boolean[]{false,true}){
            run.invoke(null,h.getLevel(),pos,1,sealed,ordered); // class initialization outside measurement
            long before=allocation.getThreadAllocatedBytes(Thread.currentThread().threadId());
            var cells=(Set<?>)run.invoke(null,h.getLevel(),pos,6_000_000,sealed,ordered);
            long bytes=allocation.getThreadAllocatedBytes(Thread.currentThread().threadId())-before;
            check(cells.equals(Set.of(pos)),"sealed-room result remains unchanged");
            check(bytes<2_000_000,"six million limit does not allocate full-limit arrays; measured="+bytes);
            RealityMod.LOGGER.info("AD_ASTRA_ALLOCATION_PASS ordered={} allocatedBytes={} maxDistributionBlocks=6000000",ordered,bytes);
        }
        Object open=java.lang.reflect.Proxy.newProxyInstance(predicate.getClassLoader(),new Class<?>[]{predicate},(proxy,method,args)->true);
        check(((Set<?>)run.invoke(null,h.getLevel(),pos,5000,open,false)).size()==5000,"collections grow past 4096 without reducing traversal limit");
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void value_queries_are_read_only_and_media_batch_round_trips(GameTestHelper h)throws Exception{
        var a=new ExternalEditorGameTests.Actor(h.getLevel());a.admin=true;var server=h.getLevel().getServer();var unregister=ExternalEditorGameTests.onlineForTest(server,a);
        try{
            var mod=RealityMod.getInstance();var id=VariableId.parse("qa:query_value");mod.getPlayerStateManager().getVariableRegistry().register(new VariableDefinition(id,"查询测试",VariableType.FLOAT,0,100,0,"",VariableDomain.PLAYER,true,true));
            var state=mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());mod.getHolderBridge().ofPlayer(a).set(id,27);
            var legacy=new VariableDefinition(VariableId.parse("qa:legacy_unbound"),"旧示例",VariableType.FLOAT,0,100,100,"");mod.getPlayerStateManager().getVariableRegistry().register(legacy);
            check(!mod.getHolderBridge().ofPlayer(a).has(legacy.id())&&!mod.getPlayerStateManager().hasVariableValue(a,legacy),"legacy default cannot manufacture a grant");
            mod.getHolderBridge().ofPlayer(a).set(legacy.id(),42);mod.getHolderBridge().ofPlayer(a).removeExplicit(legacy.id());
            check(!mod.getHolderBridge().ofPlayer(a).has(legacy.id()),"removed legacy value stays absent");
            var before=Map.copyOf(state.getAllVariables());var stack=new ItemStack(Items.STICK);a.setItemInHand(InteractionHand.MAIN_HAND,stack);var components=stack.getComponentsPatch();
            var dispatcher=server.getCommands().getDispatcher();var source=a.createCommandSourceStack().withPermission(2);
            check(dispatcher.execute("reality value player @s 查询测试",source)==1,"query accepts Chinese display name");
            check(dispatcher.execute("reality value player @s qa:query_value",source)==1,"query accepts canonical ID");
            check(dispatcher.execute("reality value item",source)==1,"ordinary held item can be inspected");
            check(dispatcher.execute("reality value world",source)==1,"world query can be inspected");
            check(before.equals(state.getAllVariables())&&components.equals(stack.getComponentsPatch()),"queries cannot mutate values or create item identity");
            try{dispatcher.execute("reality value",source.withPermission(0));throw new GameTestAssertException("non-admin query accepted");}catch(com.mojang.brigadier.exceptions.CommandSyntaxException expected){}
            String hash="a".repeat(64);var actions=new ArrayList<com.reality.core.creator.media.CanvasMediaAction>();
            for(String kind:List.of("audio","image"))actions.add(new com.reality.core.creator.media.CanvasMediaAction(kind,"reality:media/"+hash+".rfm",hash,"overlay",kind,1,false,0,0,100,100,1,"contain",5));
            var packet=new com.reality.neoforge.network.creator.MediaPlaybackBatchPayload(UUID.randomUUID(),"qa",actions);var buffer=new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            try{var codec=com.reality.neoforge.network.creator.MediaPlaybackBatchPayload.CODEC;codec.encode(buffer,packet);check(packet.equals(codec.decode(buffer))&&!buffer.isReadable(),"media batch preserves audio/image order and grouping");}finally{buffer.release();}
            RealityMod.LOGGER.info("P89_QUERY_MEDIA_PASS query names/IDs, authorization, no writes, batch wire roundtrip");h.succeed();
        }finally{unregister.run();a.discard();}
    }
    private static JsonObject act(ExternalEditorGameTests.Actor a,String op,String id,String card,JsonObject doc)throws Exception{
        var request=new JsonObject();request.addProperty("operation","read");var read=BuildingSceneService.execute(a,request,null);long revision=0;
        for(var raw:read.getAsJsonArray("entries")){var row=raw.getAsJsonObject();if(row.get("id").getAsString().equals(id))revision=row.get("revision").getAsLong();}
        request.addProperty("operation",op);request.addProperty("sceneId",id);request.addProperty("expectedRevision",revision);if(card!=null)request.addProperty("cardId",card);
        return BuildingSceneService.execute(a,request,doc);
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void native_ae_parts_and_automatic_building_modes(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var viewer=new ExternalEditorGameTests.Actor(level);
        var unregister=ExternalEditorGameTests.onlineForTest(server,a,viewer);String id=UUID.randomUUID().toString(),phase=UUID.randomUUID().toString(),checkId=UUID.randomUUID().toString();
        var pos=h.absolutePos(new BlockPos(2,2,2));var coordinate=new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ());var box=new BuildingScene.Box(coordinate,new BuildingScene.Pos(pos.getX()+1,pos.getY(),pos.getZ()));
        var variable=VariableId.parse("qa:building_compat");var registry=mod.getPlayerStateManager().getVariableRegistry();registry.register(new VariableDefinition(variable,"建筑测试值",VariableType.FLOAT,0,10,0,"",VariableDomain.PLAYER,true,true));
        mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());var state=mod.getHolderBridge().ofPlayer(a);state.set(variable,0);
        var cfg=new BuildingScene.Config(id,"AE 建筑",level.dimension().location().toString(),box,0,List.of(new BuildingScene.Phase(phase,"变化",0,"all",List.of(),box,true)),
                new BuildingScene.Flow(List.of(new BuildingScene.Check(checkId,"检查",10,"all",List.of(new BuildingScene.Condition("player",variable.toString(),">=",1)))),List.of(
                        new BuildingScene.Link(UUID.randomUUID().toString(),"root",checkId),new BuildingScene.Link(UUID.randomUUID().toString(),checkId,phase))),true);
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(cfg));
        try{
            BuildingSceneService.start(server,root.resolve("building-compat-"+UUID.randomUUID()));
            level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-3);
            act(a,"record",id,"base",doc);
            var cable=new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("ae2:fluix_glass_cable")));
            check(!cable.isEmpty()&&BuildingMultipartCompat.accepts(cable),"real AE2 cable must be installed for this compatibility test");a.setItemInHand(InteractionHand.MAIN_HAND,cable);
            var hit=new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0,.5,0),Direction.UP,pos.below(),false);
            var event=new PlayerInteractEvent.RightClickBlock(a,InteractionHand.MAIN_HAND,pos.below(),hit);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
            check(event.getCancellationResult().consumesAction(),"AE placement goes through native multipart handler");
            var entity=level.getBlockEntity(pos);check(entity!=null&&entity.getType()==BuiltInRegistries.BLOCK_ENTITY_TYPE.get(ResourceLocation.parse("ae2:cable_bus")),"real cable bus entity exists");
            var host=Class.forName("appeng.api.parts.IPartHost");check(!(boolean)host.getMethod("isEmpty").invoke(entity),"host contains actual cable part, not just block appearance");
            BuildingPlacement.destroy(a,pos);
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).isAir(),"breaking a cable hides the card cell");
            var replacement=new PlayerInteractEvent.RightClickBlock(a,InteractionHand.MAIN_HAND,pos.below(),hit);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(replacement);
            check(replacement.getCancellationResult().consumesAction(),"AE cable can be placed again after breaking");
            check(level.getBlockEntity(pos)!=null&&!(boolean)host.getMethod("isEmpty").invoke(level.getBlockEntity(pos)),"replacing a hidden cable restores its coordinate data");
            BuildingSceneService.refresh(viewer);check(BuildingSceneService.visual(viewer,pos,level.getBlockState(pos)).is(Blocks.STONE),"unpublished draft cannot leak cable into another viewer's original world");
            act(a,"resume",id,null,null);BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));
            check(level.getBlockState(pos).is(Blocks.STONE),"ending draft editing restores native original");
            act(a,"record",id,"base",doc);BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));
            check(level.getBlockEntity(pos)!=null&&!(boolean)host.getMethod("isEmpty").invoke(level.getBlockEntity(pos)),"draft re-entry restores the same saved part data");
            act(a,"record",id,phase,doc);BuildingSceneService.record(a,pos,Blocks.GOLD_BLOCK.defaultBlockState());act(a,"publish",id,phase,doc);
            state.set(variable,1);BuildingSceneService.refresh(a);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GOLD_BLOCK),"conditions select changed card");
            act(a,"record",id,"base",doc);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).getBlock()==BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:cable_bus")),"editing lock takes priority over matching conditions");
            act(a,"original",id,null,null);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.STONE),"original mode intentionally bypasses conditions");
            act(a,"resume",id,null,null);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GOLD_BLOCK),"resume immediately reevaluates already-satisfied values");
            state.set(variable,0);BuildingSceneService.refresh(a);check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).getBlock()==BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:cable_bus")),"value change returns to base without republish");
            act(a,"withdraw",id,null,null);check(level.getBlockState(pos).is(Blocks.STONE),"withdraw restores original without spilling cable");
            RealityMod.LOGGER.info("BUILDING_AE_MODES_PASS native AE2 part, draft isolation, archive/reentry, automatic selection, lock precedence, original/resume, withdrawal");h.succeed();
        }finally{state.removeExplicit(variable);unregister.run();a.discard();viewer.discard();BuildingSceneService.start(server,root);}
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void atomic_bed_door_vines_and_mod_multiblock_recording(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);
        var unregister=ExternalEditorGameTests.onlineForTest(server,a);String id=UUID.randomUUID().toString();
        var pos=h.absolutePos(new BlockPos(4,3,4));a.setPos(pos.getX()+3,pos.getY(),pos.getZ()+3);a.setYRot(0);
        var box=new BuildingScene.Box(new BuildingScene.Pos(pos.getX()-3,pos.getY(),pos.getZ()-3),new BuildingScene.Pos(pos.getX()+3,pos.getY()+5,pos.getZ()+3));
        var cfg=new BuildingScene.Config(id,"多格录制",level.dimension().location().toString(),box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),false);
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(cfg));
        try{
            BuildingSceneService.start(server,root.resolve("multi-placement-"+UUID.randomUUID()));
            // The stock empty GameTest template has a barrier roof. Explicitly prepare the
            // larger fixture volume; preserved template barriers are not building-card air.
            for(var p:BlockPos.betweenClosed(pos.offset(-3,0,-3),pos.offset(3,5,4)))level.setBlock(p,Blocks.AIR.defaultBlockState(),18);
            for(int x=-3;x<=3;x++)for(int z=-3;z<=3;z++)level.setBlock(pos.offset(x,-1,z),Blocks.STONE.defaultBlockState(),18);
            var chestPos=pos.east(3).north(3);
            level.setBlock(chestPos,Blocks.CHEST.defaultBlockState(),18);
            var chest=(net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(chestPos);
            chest.setItem(0,new ItemStack(Items.DIAMOND,7));
            act(a,"record",id,"base",doc);
            BuildingSceneService.record(a,chestPos,Blocks.CHEST.defaultBlockState());
            BuildingPlacement.destroy(a,chestPos);
            check(BuildingSceneService.visual(a,chestPos,level.getBlockState(chestPos)).isAir(),"recorded break hides the chest");
            BuildingSceneService.record(a,chestPos,Blocks.CHEST.defaultBlockState());
            check(level.getBlockEntity(chestPos)==chest&&chest.getItem(0).is(Items.DIAMOND)&&chest.getItem(0).getCount()==7,"recorded hide/reveal keeps the coordinate-owned live chest and inventory");
            a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.RED_BED));
            var hit=new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0,.5,0),Direction.UP,pos.below(),false);
            BuildingPlacement.place(a,InteractionHand.MAIN_HAND,hit);
            var head=pos.south();
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.RED_BED)&&BuildingSceneService.visual(a,head,level.getBlockState(head)).is(Blocks.RED_BED),"bed records both native halves");
            check(level.getBlockEntity(pos)!=null&&level.getBlockEntity(head)!=null,"draft bed installs functional backings for both halves");
            RealityMod.LOGGER.info("MULTI_PLACEMENT_STAGE bed placed");
            BuildingPlacement.destroy(a,head);
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).isAir()&&BuildingSceneService.visual(a,head,level.getBlockState(head)).isAir(),"breaking the head removes both halves");
            BuildingPlacement.place(a,InteractionHand.MAIN_HAND,hit);
            check(BuildingSceneService.visual(a,head,level.getBlockState(head)).is(Blocks.RED_BED),"bed can be placed again without uploading");
            RealityMod.LOGGER.info("MULTI_PLACEMENT_STAGE bed replaced");
            BuildingPlacement.destroy(a,pos);
            // Use another coordinate: shared functional data at the bed must not be replaced.
            var doorPos=pos.west(2);
            a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.OAK_DOOR));
            BuildingPlacement.place(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(doorPos.below()).add(0,.5,0),Direction.UP,doorPos.below(),false));
            check(BuildingSceneService.visual(a,doorPos.above(),level.getBlockState(doorPos.above())).is(Blocks.OAK_DOOR),"door records upper half");
            BuildingPlacement.destroy(a,doorPos.above());
            check(BuildingSceneService.visual(a,doorPos,level.getBlockState(doorPos)).isAir(),"upper-half break removes lower half");
            RealityMod.LOGGER.info("MULTI_PLACEMENT_STAGE vanilla door");
            var vine=pos.east(2).above(3);
            BuildingSceneService.record(a,vine.above(),Blocks.STONE.defaultBlockState());
            a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WEEPING_VINES));
            for(int dy=0;dy<3;dy++){
                var anchor=vine.above().below(dy);
                RealityMod.LOGGER.info("VINE_PLACEMENT dy={} anchor={} below={}",dy,BuildingSceneService.visual(a,anchor,level.getBlockState(anchor)),BuildingSceneService.visual(a,anchor.below(),level.getBlockState(anchor.below())));
                BuildingPlacement.place(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(anchor).add(0,-.5,0),Direction.DOWN,anchor,false));
            }
            check(BuildingSceneService.visual(a,vine,level.getBlockState(vine)).is(Blocks.WEEPING_VINES_PLANT),"extending vines updates the old head to body");
            BuildingPlacement.destroy(a,vine);
            check(BuildingSceneService.visual(a,vine.below(),level.getBlockState(vine.below())).isAir()&&BuildingSceneService.visual(a,vine.below(2),level.getBlockState(vine.below(2))).isAir(),"unsupported vine tail is removed without real world ticks");
            RealityMod.LOGGER.info("MULTI_PLACEMENT_STAGE vines");
            var modDoor=BuiltInRegistries.ITEM.get(ResourceLocation.parse("ad_astra:iron_sliding_door"));
            check(modDoor instanceof BlockItem,"real Ad Astra 3x3 door is installed");
            var big=pos.north(2);
            a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(modDoor));
            var bigHit=new BlockHitResult(Vec3.atCenterOf(big.below()).add(0,.5,0),Direction.UP,big.below(),false);
            BuildingPlacement.place(a,InteractionHand.MAIN_HAND,bigHit);
            int count=0;var cells=new ArrayList<BlockPos>();
            for(var p:BlockPos.betweenClosed(pos.offset(-3,0,-3),pos.offset(3,5,3)))if(BuildingSceneService.visual(a,p,level.getBlockState(p)).getBlock()==((BlockItem)modDoor).getBlock()){count++;cells.add(p.immutable());}
            check(count==9,"native 3x3 door must record exactly nine cells, got "+count);
            BuildingPlacement.destroy(a,cells.get(cells.size()-1));
            for(var p:cells)check(BuildingSceneService.visual(a,p,level.getBlockState(p)).isAir(),"breaking a companion removes all nine cells");
            // Failed companion validation must leave no partial card or original-world writes.
            var edge=pos.south(3);a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.BLUE_BED));
            try{BuildingPlacement.place(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(edge.below()).add(0,.5,0),Direction.UP,edge.below(),false));throw new GameTestAssertException("out-of-range companion was accepted");}catch(IllegalArgumentException expected){}
            check(BuildingSceneService.visual(a,edge,level.getBlockState(edge)).isAir()&&level.getBlockState(edge.south()).isAir(),"failed bed leaves neither half in card or world");
            check(!BuildingPlacement.active(),"transaction scope clears after failure");
            act(a,"resume",id,null,null);BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));
            for(var p:BlockPos.betweenClosed(pos.offset(-3,0,-3),pos.offset(3,5,3)))if(!p.equals(chestPos))check(level.getBlockState(p).isAir(),"exiting draft restores original world");
            check(level.getBlockEntity(chestPos)==chest&&chest.getItem(0).getCount()==7,"exiting preserves original chest contents");
            RealityMod.LOGGER.info("BUILDING_MULTI_PLACEMENT_PASS bed, door, vines, native Ad Astra 3x3, repeat placement, atomic bounds rejection, shared chest inventory, original world");h.succeed();
        }finally{unregister.run();a.discard();BuildingSceneService.start(server,root);}
    }
}
