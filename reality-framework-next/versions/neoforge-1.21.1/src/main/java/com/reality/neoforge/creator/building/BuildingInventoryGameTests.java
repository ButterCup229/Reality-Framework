package com.reality.neoforge.creator.building;

import com.google.gson.*;
import com.mojang.authlib.GameProfile;
import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.compat.SophisticatedBuildingInventoryCompat;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import java.util.*;
import java.util.function.Consumer;

/** Native dependency fixtures. Fake players run real menu factories and native
 * handlers; these are not proof of the rendered client screen or a real LAN. */
@GameTestHolder("reality_building_inventory_qa") @PrefixGameTestTemplate(false)
public final class BuildingInventoryGameTests {
    private static final class Actor extends FakePlayer {
        int next;
        Actor(ServerLevel level){super(level,new GameProfile(UUID.randomUUID(),"InventoryQA"));setGameMode(GameType.CREATIVE);}
        @Override public boolean hasPermissions(int level){return true;}
        @Override public OptionalInt openMenu(MenuProvider provider){containerMenu=provider.createMenu(++next,getInventory(),this);return OptionalInt.of(next);}
        @Override public OptionalInt openMenu(MenuProvider provider,Consumer<net.minecraft.network.RegistryFriendlyByteBuf> writer){
            var result=openMenu(provider);var buffer=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),registryAccess());
            try{writer.accept(buffer);if(buffer.readableBytes()==0)throw new AssertionError("native menu context missing");}finally{buffer.release();}return result;
        }
        @Override public void closeContainer(){containerMenu=inventoryMenu;}
    }
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static Object call(Object object,String name,Class<?>[] types,Object... args)throws Exception{return object.getClass().getMethod(name,types).invoke(object,args);}
    private static Object call(Object object,String name)throws Exception{return call(object,name,new Class<?>[0]);}
    private static Object wrapper(ItemStack stack)throws Exception{return Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper").getMethod("fromStack",ItemStack.class).invoke(null,stack);}
    private static void nativeOpen(Actor actor,int slot)throws Exception{
        var type=Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.network.BackpackOpenPayload");var payload=type.getConstructor(int.class).newInstance(slot);
        var contextType=net.neoforged.neoforge.network.handling.IPayloadContext.class;
        var context=java.lang.reflect.Proxy.newProxyInstance(contextType.getClassLoader(),new Class<?>[]{contextType},(proxy,method,args)->{if(method.getName().equals("player"))return actor;throw new UnsupportedOperationException(method.getName());});
        type.getMethod("handlePayload",type,contextType).invoke(null,payload,context);
    }
    private static IItemHandlerModifiable inventory(Object wrapper)throws Exception{return (IItemHandlerModifiable)call(wrapper,"getInventoryHandler");}
    private static BuildingScene.Pos point(BlockPos pos){return new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ());}
    private static JsonObject row(Actor actor,String id)throws Exception{
        for(var item:BuildingSceneService.execute(actor,request("read",id,0,"base"),null).getAsJsonArray("entries"))if(item.getAsJsonObject().get("id").getAsString().equals(id))return item.getAsJsonObject();return null;
    }
    private static JsonObject request(String op,String id,long revision,String card){var json=new JsonObject();json.addProperty("operation",op);json.addProperty("sceneId",id);json.addProperty("expectedRevision",revision);json.addProperty("cardId",card);return json;}
    private static void act(Actor actor,String op,String id,String card,JsonObject document)throws Exception{var current=row(actor,id);BuildingSceneService.execute(actor,request(op,id,current==null?0:current.get("revision").getAsLong(),card),document);}
    private static void open(Actor actor,BlockPos pos){
        var event=new PlayerInteractEvent.RightClickBlock(actor,InteractionHand.MAIN_HAND,pos,new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false));
        BuildingSceneService.right(event);BuildingSceneService.isolatedContainer(event);
        check(event.isCanceled()&&event.getCancellationResult().consumesAction(),"isolated right-click must open instead of reaching physical inventory");
    }
    @GameTest(template="empty",timeoutTicks=240)
    public static void native_selection_preserves_inventory_policy_and_mobile_identity(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new Actor(level);var unregister=ExternalEditorGameTests.onlineForTest(server,actor);String scene=UUID.randomUUID().toString();
        try{
            BuildingSceneService.start(server,root.resolve("native-selection-"+UUID.randomUUID()));mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(actor.connection.getConnection());
            var pos=helper.absolutePos(new BlockPos(2,2,2));var next=pos.east(2);var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("sophisticatedbackpacks:diamond_backpack"));
            level.setBlockAndUpdate(pos,block.defaultBlockState());var be=level.getBlockEntity(pos);var stack=new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("sophisticatedbackpacks:diamond_backpack")));call(be,"setBackpack",new Class<?>[]{ItemStack.class},stack);var wrap=call(be,"getBackpackWrapper");call(wrap,"onInit",new Class<?>[]{net.minecraft.world.level.Level.class},level);call(wrap,"setContentsUuid",new Class<?>[]{UUID.class},UUID.randomUUID());call(wrap,"setPersistent",new Class<?>[]{boolean.class},true);inventory(wrap).setStackInSlot(107,new ItemStack(Items.DIAMOND,7));
            var original=SophisticatedBuildingInventoryCompat.identity(SophisticatedBuildingInventoryCompat.nativeStack(be));actor.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-2);
            var box=new BuildingScene.Box(point(pos),point(next));var config=new BuildingScene.Config(scene,"selection",level.dimension().location().toString(),box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true,false,"edit","card");
            var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
            act(actor,"record",scene,"base",doc);BuildingSceneService.recordCells(actor,Map.of(pos,new BuildingScene.Cell(net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(block.defaultBlockState())),next,new BuildingScene.Cell("minecraft:air")));act(actor,"publish",scene,"base",doc);BuildingSceneService.flushPendingSaves();act(actor,"stop",scene,"base",null);
            var owner=BuildingSceneService.inventoryOwner(actor,pos);check(owner!=null,"independent card owns inventory before selection");actor.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(RealityMod.CREATOR_TOOL.get()));actor.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,Vec3.atCenterOf(pos));
            var event=new PlayerInteractEvent.RightClickBlock(actor,InteractionHand.MAIN_HAND,pos,new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false));BuildingSceneService.right(event);BuildingSceneService.isolatedContainer(event);check(!event.isCanceled(),"creator tool reaches selection instead of container menu");
            var select=JsonParser.parseString("{\"operation\":\"select\",\"target\":\"block\"}").getAsJsonObject();var bound=com.reality.neoforge.creator.content.NativeObjectBindings.execute(actor,select);String id=bound.get("id").getAsString();check(!bound.has("shared")&&!bound.has("canShare"),"receipt has no withdrawn inventory policy");
            var apply=JsonParser.parseString("{\"operation\":\"apply\",\"expectedShared\":false,\"shared\":true}").getAsJsonObject();apply.addProperty("id",id);boolean rejected=false;try{com.reality.neoforge.creator.content.NativeObjectBindings.execute(actor,apply);}catch(IllegalArgumentException expected){rejected=true;}check(rejected,"old public-inventory request rejected");check(owner.equals(BuildingSceneService.inventoryOwner(actor,pos)),"binding cannot bypass independent inventory owner");check(inventory(call(be,"getBackpackWrapper")).getStackInSlot(107).getCount()==7,"selection leaves physical inventory intact");
            // A public snapshot from the withdrawn build cannot revive its policy.
            var type=com.reality.neoforge.creator.content.NativeObjectBindings.class;var get=type.getDeclaredMethod("of",net.minecraft.server.MinecraftServer.class);get.setAccessible(true);var saved=((com.reality.neoforge.creator.content.NativeObjectBindings)get.invoke(null,server)).save(new CompoundTag(),level.registryAccess());for(var raw:saved.getList("bindings",Tag.TAG_COMPOUND))((CompoundTag)raw).putBoolean("shared",true);var load=type.getDeclaredMethod("load",CompoundTag.class,HolderLookup.Provider.class);load.setAccessible(true);server.overworld().getDataStorage().set("reality_native_object_bindings",(com.reality.neoforge.creator.content.NativeObjectBindings)load.invoke(null,saved,level.registryAccess()));check(owner.equals(BuildingSceneService.inventoryOwner(actor,pos)),"legacy flag ignored after repository reload");
            BuildingSceneService.stop();actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);actor.setShiftKeyDown(true);var picked=level.getBlockState(pos).useWithoutItem(level,actor,new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false));check(picked.consumesAction(),"ordinary native pickup works outside independent building");var carried=actor.getMainHandItem();check(SophisticatedBuildingInventoryCompat.identity(carried).equals(original),"pickup keeps native UUID");select.addProperty("target","held");check(com.reality.neoforge.creator.content.NativeObjectBindings.execute(actor,select).get("id").getAsString().equals(id),"held shortcut selects same ID");
            level.setBlockAndUpdate(next.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());var hit=new BlockHitResult(Vec3.atCenterOf(next.below()).add(0,.5,0),Direction.UP,next.below(),false);var context=new net.minecraft.world.item.context.BlockPlaceContext(actor,InteractionHand.MAIN_HAND,carried,hit);var placed=(InteractionResult)call(carried.getItem(),"tryPlace",new Class<?>[]{net.minecraft.world.entity.player.Player.class,Direction.class,net.minecraft.world.item.context.BlockPlaceContext.class},actor,Direction.NORTH,context);check(placed.consumesAction()&&actor.getMainHandItem().isEmpty(),"bound placement moves actual item");var again=level.getBlockEntity(next);check(SophisticatedBuildingInventoryCompat.identity(SophisticatedBuildingInventoryCompat.nativeStack(again)).equals(original)&&inventory(call(again,"getBackpackWrapper")).getStackInSlot(107).getCount()==7,"native placement retains UUID, 108 slots and contents");
            RealityMod.LOGGER.info("ITEM_SELECTION_PASS stable native identity, no copy, no public setting, independent owner unchanged, legacy public flag ignored");helper.succeed();
        }finally{actor.closeContainer();BuildingPlaySnapshots.of(level).forget(scene);BuildingSceneService.stop();unregister.run();BuildingSceneService.start(server,root);}
    }
    @GameTest(template="empty",timeoutTicks=240)
    public static void sophisticated_capacity_identity_menus_save_restore(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new Actor(level);var other=new Actor(level);var unregister=ExternalEditorGameTests.onlineForTest(server,actor,other);
        String scene=UUID.randomUUID().toString(),phase=UUID.randomUUID().toString(),condition=UUID.randomUUID().toString();
        var positions=new ArrayList<BlockPos>();var originals=new ArrayList<UUID>();var privateIds=new ArrayList<UUID>();var capacities=new ArrayList<Integer>();
        try{
            BuildingSceneService.start(server,root.resolve("building-inventory-"+UUID.randomUUID()));
            for(var player:List.of(actor,other)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
                net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(player.connection.getConnection());}
            int x=1;for(String tier:List.of("backpack","iron_backpack","diamond_backpack")){
                var pos=helper.absolutePos(new BlockPos(x++,2,2));positions.add(pos);
                var block=BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("sophisticatedbackpacks",tier));check(block!=net.minecraft.world.level.block.Blocks.AIR,"official SBP fixture loaded: "+tier);
                level.setBlockAndUpdate(pos,block.defaultBlockState());var be=level.getBlockEntity(pos);
                var item=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("sophisticatedbackpacks",tier));check(item!=Items.AIR,"native backpack item registry");
                call(be,"setBackpack",new Class<?>[]{ItemStack.class},new ItemStack(item));var source=call(be,"getBackpackWrapper");
                call(source,"onInit",new Class<?>[]{net.minecraft.world.level.Level.class},level);
                call(source,"setContentsUuid",new Class<?>[]{UUID.class},UUID.randomUUID());call(source,"setPersistent",new Class<?>[]{boolean.class},true);
                var inv=inventory(source);inv.setStackInSlot(inv.getSlots()-1,new ItemStack(Items.GOLD_INGOT,7));
                RealityMod.LOGGER.info("SBP_SOURCE_PROBE class={} id={} stack={}",source.getClass().getName(),call(source,"getContentsUuid"),((ItemStack)call(source,"getBackpack")).save(level.registryAccess()));
                originals.add(SophisticatedBuildingInventoryCompat.identity((ItemStack)call(source,"getBackpack")));capacities.add(inv.getSlots());
            }
            check(new HashSet<>(capacities).size()==3&&Collections.max(capacities)>54,"different native capacities including >54 are exercised");
            var first=positions.getFirst();for(var player:List.of(actor,other))player.setPos(first.getX()+1,first.getY(),first.getZ()-2);
            var box=new BuildingScene.Box(point(first),point(positions.getLast()));
            var branch=new BuildingScene.Phase(phase,"subspace",10,"all",List.of(),box,true,"edit","card");
            var flow=new BuildingScene.Flow(List.of(new BuildingScene.Check(condition,"viewer",1,"all",List.of(),actor.getUUID().toString())),List.of(new BuildingScene.Link(UUID.randomUUID().toString(),"root",condition),new BuildingScene.Link(UUID.randomUUID().toString(),condition,phase)));
            var config=new BuildingScene.Config(scene,"ship",level.dimension().location().toString(),box,0,List.of(branch),flow,true,false,"edit","card");
            var document=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
            var settings=new Gson().toJsonTree(config).getAsJsonObject();document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(settings);
            var cells=new LinkedHashMap<BlockPos,BuildingScene.Cell>();for(var pos:positions)cells.put(pos,new BuildingScene.Cell(net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(level.getBlockState(pos))));
            act(actor,"record",scene,"base",document);BuildingSceneService.recordCells(actor,cells);
            for(int i=0;i<positions.size();i++){open(actor,positions.get(i));var storage=call(actor.containerMenu,"getStorageWrapper");var inv=inventory(storage);
                check(inv.getSlots()==capacities.get(i),"native capacity preserved");check(inv.getStackInSlot(inv.getSlots()-1).isEmpty(),"fresh private inventory does not clone shared items");
                if(i==2){var upgrade=BuiltInRegistries.ITEM.get(ResourceLocation.parse("sophisticatedbackpacks:stack_upgrade_tier_1"));check(upgrade!=Items.AIR,"native stack upgrade registered");
                    var upgrades=(IItemHandlerModifiable)call(storage,"getUpgradeHandler");upgrades.setStackInSlot(0,new ItemStack(upgrade));inv=inventory(storage);check(inv.getSlotLimit(inv.getSlots()-1)>64,"native upgrade increases stack limit");}
                inv.setStackInSlot(inv.getSlots()-1,new ItemStack(Items.DIAMOND,i==2?90:11));privateIds.add(SophisticatedBuildingInventoryCompat.identity((ItemStack)call(storage,"getBackpack")));actor.closeContainer();}
            act(actor,"record",scene,phase,document);BuildingSceneService.recordCells(actor,cells);open(actor,first);
            var subspaceWrapper=call(actor.containerMenu,"getStorageWrapper");var subspace=inventory(subspaceWrapper);subspace.setStackInSlot(subspace.getSlots()-1,new ItemStack(Items.EMERALD,13));
            var inception=BuiltInRegistries.ITEM.get(ResourceLocation.parse("sophisticatedbackpacks:inception_upgrade"));check(inception!=Items.AIR,"native nesting upgrade");((IItemHandlerModifiable)call(subspaceWrapper,"getUpgradeHandler")).setStackInSlot(0,new ItemStack(inception));
            var nested=new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("sophisticatedbackpacks:backpack")));var nestedWrapper=wrapper(nested);call(nestedWrapper,"setContentsUuid",new Class<?>[]{UUID.class},UUID.randomUUID());call(nestedWrapper,"setPersistent",new Class<?>[]{boolean.class},true);var nestedInv=inventory(nestedWrapper);nestedInv.setStackInSlot(nestedInv.getSlots()-1,new ItemStack(Items.APPLE,5));inventory(subspaceWrapper).setStackInSlot(2,nested);var nestedId=SophisticatedBuildingInventoryCompat.identity(nested);actor.closeContainer();
            act(actor,"publish",scene,"base",document);BuildingSceneService.flushPendingSaves();act(actor,"stop",scene,"base",null);
            BuildingSceneService.refresh(actor);BuildingSceneService.refresh(other);open(actor,first);open(other,first);
            var a=inventory(call(actor.containerMenu,"getStorageWrapper"));var b=inventory(call(other.containerMenu,"getStorageWrapper"));
            check(a.getStackInSlot(a.getSlots()-1).is(Items.EMERALD)&&b.getStackInSlot(b.getSlots()-1).is(Items.DIAMOND),"simultaneous different views keep separate contents");
            var savedMenu=actor.containerMenu;String token=SophisticatedBuildingInventoryCompat.menuToken(savedMenu);check(token!=null,"native parent token retained");
            call(savedMenu,"openSettings");check(token.equals(SophisticatedBuildingInventoryCompat.menuToken(actor.containerMenu))&&BuildingSceneService.enforceMenu(actor,true),"native settings retain authorization");
            nativeOpen(actor,-1);nativeOpen(actor,2);check(token.equals(SophisticatedBuildingInventoryCompat.menuToken(actor.containerMenu))&&BuildingSceneService.enforceMenu(actor,true),"native nested payload retains parent token");
            var inside=inventory(call(actor.containerMenu,"getStorageWrapper"));check(inside.getStackInSlot(inside.getSlots()-1).getCount()==5,"actual nested contents");inside.setStackInSlot(inside.getSlots()-1,ItemStack.EMPTY);nativeOpen(actor,-1);
            actor.closeContainer();other.closeContainer();open(actor,first);a=inventory(call(actor.containerMenu,"getStorageWrapper"));a.setStackInSlot(a.getSlots()-1,ItemStack.EMPTY);actor.getInventory().setItem(7,a.getStackInSlot(2));a.setStackInSlot(2,ItemStack.EMPTY);
            actor.getInventory().setItem(8,new ItemStack(Items.EMERALD,13));
            try{act(actor,"restore",scene,phase,null);throw new GameTestAssertException("open RF menu reset accepted");}catch(IllegalStateException expected){}
            actor.closeContainer();act(actor,"restore",scene,phase,null);BuildingSceneService.flushPendingSaves();BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));open(actor,first);
            a=inventory(call(actor.containerMenu,"getStorageWrapper"));check(a.getStackInSlot(a.getSlots()-1).getCount()==13&&actor.getInventory().getItem(8).getCount()==13,"reset restores baseline but leaves player inventory");
            check(!SophisticatedBuildingInventoryCompat.identity(a.getStackInSlot(2)).equals(nestedId)&&SophisticatedBuildingInventoryCompat.identity(actor.getInventory().getItem(7)).equals(nestedId),"restored nested item has new identity; carried original remains unchanged");
            var restoredNested=inventory(wrapper(a.getStackInSlot(2)));check(restoredNested.getStackInSlot(restoredNested.getSlots()-1).getCount()==5&&inventory(wrapper(actor.getInventory().getItem(7))).getStackInSlot(nestedInv.getSlots()-1).isEmpty(),"nested reset restores baseline without overwriting carried backpack contents");actor.closeContainer();
            var saved=BuildingCardInventories.of(level).save(new CompoundTag(),level.registryAccess());
            level.getDataStorage().set("reality_building_card_inventories",BuildingCardInventories.load(saved,level.registryAccess()));BuildingCardInventories.clearSessions();
            open(other,positions.getLast());var large=call(other.containerMenu,"getStorageWrapper");b=inventory(large);check(b.getSlots()==capacities.getLast()&&b.getStackInSlot(b.getSlots()-1).getCount()==90,"serialized reload preserves large final slot and upgraded count");
            check(!((IItemHandlerModifiable)call(large,"getUpgradeHandler")).getStackInSlot(0).isEmpty(),"upgrade preserved after reload");other.closeContainer();
            open(actor,first);settings.getAsJsonArray("phases").get(0).getAsJsonObject().addProperty("inventoryMode","shared");check(BuildingSceneService.draftSaved(actor,document).isEmpty(),"shared override saved");BuildingSceneService.refresh(actor);
            check(actor.containerMenu==actor.inventoryMenu&&BuildingSceneService.inventoryOwner(actor,first)==null,"changing visible owner closes stale menu; shared upper card does not fall through");
            for(int i=0;i<positions.size();i++){var source=call(level.getBlockEntity(positions.get(i)),"getBackpackWrapper");var inv=inventory(source);
                check(inv.getStackInSlot(inv.getSlots()-1).is(Items.GOLD_INGOT)&&inv.getStackInSlot(inv.getSlots()-1).getCount()==7,"physical shared contents preserved");
                check(originals.get(i).equals(SophisticatedBuildingInventoryCompat.identity((ItemStack)call(source,"getBackpack")))&&!originals.contains(privateIds.get(i)),"shared UUID stable and private UUID distinct");}
            RealityMod.LOGGER.info("BUILDING_SBP_PASS capacities={} final-slot, distinct UUID, simultaneous views, settings, reset, player inventory, save/reload, shared override",capacities);helper.succeed();
        }catch(Exception|AssertionError failure){RealityMod.LOGGER.error("BUILDING_SBP_FAILURE",failure);throw failure;}
        finally{actor.closeContainer();other.closeContainer();BuildingPlaySnapshots.of(level).forget(scene);BuildingSceneService.stop();unregister.run();BuildingSceneService.start(server,root);}
    }
    @GameTest(template="empty",timeoutTicks=160)
    public static void native_double_chest_slot_layout_and_restoration(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new Actor(level);var unregister=ExternalEditorGameTests.onlineForTest(server,actor);String scene=UUID.randomUUID().toString();
        var first=helper.absolutePos(new BlockPos(2,2,2));var second=first.east();
        try{
            BuildingSceneService.start(server,root.resolve("building-double-chest-"+UUID.randomUUID()));mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());actor.setPos(first.getX(),first.getY(),first.getZ()-2);
            var left=net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState().setValue(net.minecraft.world.level.block.ChestBlock.TYPE,net.minecraft.world.level.block.state.properties.ChestType.LEFT);
            var right=left.setValue(net.minecraft.world.level.block.ChestBlock.TYPE,net.minecraft.world.level.block.state.properties.ChestType.RIGHT);
            level.setBlock(first,left,2);level.setBlock(second,right,2);
            var box=new BuildingScene.Box(point(first),point(second));var config=new BuildingScene.Config(scene,"double chest",level.dimension().location().toString(),box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true,false,"edit","card");
            var document=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
            act(actor,"record",scene,"base",document);BuildingSceneService.recordCells(actor,Map.of(first,new BuildingScene.Cell(net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(left)),second,new BuildingScene.Cell(net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(right))));
            open(actor,first);check(actor.containerMenu instanceof ChestMenu menu&&menu.getRowCount()==6,"two owned halves use 54-slot native menu");actor.containerMenu.getSlot(53).set(new ItemStack(Items.DIAMOND,9));
            var carriedBackpack=new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("sophisticatedbackpacks:backpack")));var carriedWrapper=wrapper(carriedBackpack);call(carriedWrapper,"setContentsUuid",new Class<?>[]{UUID.class},UUID.randomUUID());call(carriedWrapper,"setPersistent",new Class<?>[]{boolean.class},true);inventory(carriedWrapper).setStackInSlot(26,new ItemStack(Items.APPLE,4));var carriedId=SophisticatedBuildingInventoryCompat.identity(carriedBackpack);actor.containerMenu.getSlot(52).set(carriedBackpack);actor.closeContainer();
            act(actor,"publish",scene,"base",document);BuildingSceneService.flushPendingSaves();act(actor,"stop",scene,"base",null);open(actor,second);
            check(actor.containerMenu.getSlot(53).getItem().getCount()==9&&actor.containerMenu.getSlot(0).getItem().isEmpty(),"either half has stable slot ordering");actor.closeContainer();
            var saved=BuildingCardInventories.of(level).save(new CompoundTag(),level.registryAccess());level.getDataStorage().set("reality_building_card_inventories",BuildingCardInventories.load(saved,level.registryAccess()));BuildingCardInventories.clearSessions();open(actor,first);
            check(actor.containerMenu.getSlot(53).getItem().getCount()==9&&actor.containerMenu.getSlot(0).getItem().isEmpty(),"saved exact slot indices are not packed to front");actor.containerMenu.getSlot(53).set(ItemStack.EMPTY);actor.getInventory().setItem(7,actor.containerMenu.getSlot(52).getItem());actor.containerMenu.getSlot(52).set(ItemStack.EMPTY);inventory(wrapper(actor.getInventory().getItem(7))).setStackInSlot(26,ItemStack.EMPTY);actor.closeContainer();
            act(actor,"restore",scene,"base",null);BuildingSceneService.flushPendingSaves();for(int i=0;i<3;i++)BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));open(actor,first);check(actor.containerMenu.getSlot(53).getItem().getCount()==9,"double chest restoration survives column boundaries");
            check(!SophisticatedBuildingInventoryCompat.identity(actor.containerMenu.getSlot(52).getItem()).equals(carriedId)&&inventory(wrapper(actor.containerMenu.getSlot(52).getItem())).getStackInSlot(26).getCount()==4,"ordinary chest reset also rebuilds contained backpack external data");check(SophisticatedBuildingInventoryCompat.identity(actor.getInventory().getItem(7)).equals(carriedId)&&inventory(wrapper(actor.getInventory().getItem(7))).getStackInSlot(26).isEmpty(),"contained backpack reset leaves carried original intact");
            check(((Container)level.getBlockEntity(first)).isEmpty()&&((Container)level.getBlockEntity(second)).isEmpty(),"physical double chest never receives private items");helper.succeed();
        }finally{actor.closeContainer();BuildingPlaySnapshots.of(level).forget(scene);BuildingSceneService.stop();unregister.run();BuildingSceneService.start(server,root);}
    }
}
