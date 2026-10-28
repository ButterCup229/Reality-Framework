package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;

import com.google.gson.*;
import com.mojang.authlib.GameProfile;
import com.reality.common.container.CanvasContainerStore;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.*;
import java.util.*;

@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ExternalContainerGameTests {
    private static final class Actor extends FakePlayer {
        int next;
        Actor(ServerLevel level){super(level,new GameProfile(UUID.randomUUID(),"ContainerQA"));setGameMode(GameType.CREATIVE);}
        @Override public boolean hasPermissions(int level){return true;}
        // FakePlayer intentionally suppresses menus. Exercise the actual menu factory and clicks,
        // without pretending this verifies real client rendering or input usability.
        @Override public OptionalInt openMenu(MenuProvider provider){containerMenu=provider.createMenu(++next,getInventory(),this);return OptionalInt.of(next);}
    }
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static JsonObject document(){return JsonParser.parseString("""
    {"privateContent":{"studio":{"variables":[{"id":"chestqa:score","name":"箱子条件","domain":"player","initial":0}],"canvas":{"boards":[{"id":"chestqa","name":"条件箱子","nodes":[
    {"id":"root","type":"object","kind":"block","props":{"appearance":"minecraft:chest"}},
    {"id":"low","type":"function","ability":"container","parentId":"root","enabled":true,"params":{"container":true},"slots":[{"slot":0,"item":"minecraft:diamond","count":4}]},
    {"id":"check","type":"check","mode":"all","priority":10,"conditions":[{"source":"actor","ref":"chestqa:score","op":">=","right":"number","value":1}]},
    {"id":"high","type":"object","kind":"block","props":{"appearance":"minecraft:barrel"}},
    {"id":"highinv","type":"function","ability":"container","parentId":"high","enabled":true,"params":{"container":true},"slots":[{"slot":0,"item":"minecraft:emerald","count":7}]}],
    "edges":[{"from":"root","to":"low","port":"next","mount":true},{"from":"root","to":"check","port":"next"},{"from":"check","to":"high","port":"yes"},{"from":"high","to":"highinv","port":"next","mount":true}]}]}}}}
    """).getAsJsonObject();}
    private static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static BlueprintBlockEntity place(GameTestHelper h,Actor player,JsonObject doc,BlockPos relative)throws Exception{
        ExternalContentDelivery.give(player,doc,"chestqa");var pos=h.absolutePos(relative);var base=pos.below();h.getLevel().setBlockAndUpdate(base,Blocks.STONE.defaultBlockState());
        player.setPos(pos.getX()+2,pos.getY(),pos.getZ()+2);var hit=new BlockHitResult(Vec3.atCenterOf(base),Direction.UP,base,false);
        check(player.getMainHandItem().useOn(new UseOnContext(player,InteractionHand.MAIN_HAND,hit)).consumesAction(),"actual blueprint placement succeeds");
        return (BlueprintBlockEntity)h.getLevel().getBlockEntity(pos);
    }
    private static void open(BlueprintBlockEntity block,Actor player){
        player.setPos(block.getBlockPos().getX()+2,block.getBlockPos().getY(),block.getBlockPos().getZ()+2);
        var hit=new BlockHitResult(block.getBlockPos().getCenter(),Direction.UP,block.getBlockPos(),false);
        check(block.getBlockState().useWithoutItem(player.level(),player,hit).consumesAction(),"vanilla interaction opens authored container");
        check(player.containerMenu!=player.inventoryMenu&&player.containerMenu.getSlot(0).container instanceof BlueprintContainers.Contents,"actual inventory menu is open");
    }
    private static int count(ServerLevel level,BlockPos pos,Item item){return level.getEntitiesOfClass(ItemEntity.class,new AABB(pos).inflate(1)).stream().filter(e->e.getItem().is(item)).mapToInt(e->e.getItem().getCount()).sum();}

    @GameTest(template="empty",batch="external_containers",timeoutTicks=100)
    public static void personal_branches_preserve_contents_and_drop_all_on_break(GameTestHelper h)throws Exception{
        var level=h.getLevel();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(level.getServer()).dataDir();
        CreatorWorkbenchService.start(level.getServer(),data.resolve("container-catalog-"+UUID.randomUUID()));var a=new Actor(level);var b=new Actor(level);
        mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());mod.getPlayerStateManager().getPlayerStateService().getOrCreate(b.getUUID());
        try{
            var doc=document();var block=place(h,a,doc,new BlockPos(1,2,1));var id=VariableId.parse("chestqa:score");var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);ah.set(id,0);bh.set(id,0);
            open(block,a);check(a.containerMenu.getSlot(0).getItem().getCount()==4,"initial contents seeded");
            a.containerMenu.clicked(0,1,ClickType.PICKUP,a);check(a.containerMenu.getCarried().getCount()==2,"actual right click takes half");a.closeContainer();
            open(block,b);check(b.containerMenu.getSlot(0).getItem().getCount()==4,"second player has isolated inventory");var stale=b.containerMenu;bh.set(id,1);
            check(!stale.stillValid(b),"changed conditions invalidate open menu");stale.clicked(0,0,ClickType.PICKUP,b);check(stale.getCarried().isEmpty()&&b.containerMenu==b.inventoryMenu,"stale click cannot take old branch items");
            open(block,b);check(b.containerMenu.getSlot(0).getItem().is(Items.EMERALD),"numeric branch resolves other contents");b.containerMenu.clicked(0,1,ClickType.PICKUP,b);b.closeContainer(); // 3 remain; other 4 belong to player now.
            open(block,a);check(a.containerMenu.getSlot(0).getItem().getCount()==2,"taken contents never reseed");var previous=a.containerMenu;var instance=block.existingContainerInstance();
            long writes=BlueprintContainers.store(level.getServer()).writes();for(int i=0;i<10000;i++)check(previous.stillValid(a),"idle menu remains valid");check(writes==BlueprintContainers.store(level.getServer()).writes(),"10000 idle reads do no inventory writes");
            var tag=block.saveWithFullMetadata(level.registryAccess());check(!block.getUpdateTag(level.registryAccess()).contains("containerInstance"),"inventory identity is not in visual update packets");a.closeContainer();block.loadWithComponents(tag,level.registryAccess());check(block.containerInstance().equals(instance),"chunk reload preserves physical identity");
            open(block,a);check(a.containerMenu.getSlot(0).getItem().getCount()==2,"chunk reload preserves contents");previous=a.containerMenu;
            board(doc).getAsJsonArray("nodes").get(1).getAsJsonObject().getAsJsonArray("slots").get(0).getAsJsonObject().addProperty("count",9);
            ExternalContentDelivery.give(a,doc,"chestqa");check(!previous.stillValid(a),"publication invalidates old menu");a.closeContainer();open(block,a);check(a.containerMenu.getSlot(0).getItem().getCount()==2,"template edit does not reset existing contents");a.closeContainer();
            var clonePos=block.getBlockPos().offset(4,0,0);level.setBlockAndUpdate(clonePos,BlueprintBlocks.BLOCK.get().defaultBlockState());var clone=(BlueprintBlockEntity)level.getBlockEntity(clonePos);clone.loadWithComponents(tag,level.registryAccess());open(clone,a);check(!clone.containerInstance().equals(instance)&&a.containerMenu.getSlot(0).getItem().getCount()==9,"copied NBT at another position receives independent inventory");a.closeContainer();
            // Remove a historical branch from the template, and make its owner offline.
            var nodes=board(doc).getAsJsonArray("nodes");while(nodes.size()>2)nodes.remove(2);var edges=board(doc).getAsJsonArray("edges");while(edges.size()>1)edges.remove(1);
            ExternalContentDelivery.give(a,doc,"chestqa");b.discard();
            var persisted=new CanvasContainerStore(data).find(instance).orElseThrow();check(persisted.inventories().size()==3,"disk has only the three materialized player/branch inventories");
            java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.BreakEvent> protect=e->{if(e.getPos().equals(block.getBlockPos()))e.setCanceled(true);};
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,protect);
            try{check(!a.gameMode.destroyBlock(block.getBlockPos())&&count(level,block.getBlockPos(),Items.DIAMOND)==0,"late protection never spills inventories");}finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(protect);}
            check(a.gameMode.destroyBlock(block.getBlockPos()),"actual creative break succeeds");
            check(count(level,block.getBlockPos(),Items.DIAMOND)==6&&count(level,block.getBlockPos(),Items.EMERALD)==3,"ALL remaining inventories drop, including removed branch and offline player, even in creative");
            check(BlueprintContainers.store(level.getServer()).find(instance).orElseThrow().status()==CanvasContainerStore.Status.SETTLED,"drain persisted");
            BlueprintContainers.removed(block);check(count(level,block.getBlockPos(),Items.DIAMOND)==6,"repeated removal cannot duplicate drops");
            level.destroyBlock(clonePos,false);check(count(level,clonePos,Items.DIAMOND)==9,"non-player replacement also spills inventory");
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_CONTAINERS_PASS real placement/menu/click, players, branches, reload, template edits, copied NBT, offline historical all-drop, cancellation, idempotence and 10000 idle reads");
        }finally{a.closeContainer();b.closeContainer();a.discard();b.discard();CreatorWorkbenchService.start(level.getServer(),data);}
    }

    @GameTest(template="empty",batch="external_container_failure",timeoutTicks=100)
    public static void failed_inventory_write_rolls_back_clicked_drops(GameTestHelper h)throws Exception{
        var level=h.getLevel();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(level.getServer()).dataDir();CreatorWorkbenchService.start(level.getServer(),data.resolve("container-failure-"+UUID.randomUUID()));var a=new Actor(level);
        mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());Path file=null,backup=null;
        try{
            var block=place(h,a,document(),new BlockPos(1,2,1));mod.getHolderBridge().ofPlayer(a).set(VariableId.parse("chestqa:score"),0);open(block,a);var menu=a.containerMenu;
            file=data.resolve("canvas-containers").resolve(block.existingContainerInstance()+".json");backup=file.resolveSibling(file.getFileName()+".test-backup");Files.move(file,backup);Files.createDirectory(file);Files.writeString(file.resolve("fault"),"injected QA fault");
            menu.clicked(0,1,ClickType.THROW,a);
            check(menu.getSlot(0).getItem().getCount()==4&&count(level,block.getBlockPos(),Items.DIAMOND)==0,"failed save restores contents and revokes click-spawned items");
            check(a.containerMenu==a.inventoryMenu,"failed menu is closed");
            Files.delete(file.resolve("fault"));Files.delete(file);Files.move(backup,file);backup=null;
            check(new CanvasContainerStore(data).find(block.existingContainerInstance()).orElseThrow().inventories().getFirst().items().getFirst().count()==4,"previous complete durable inventory retained");
            var throwable=com.google.gson.JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"chestqa:score","name":"箱子条件","domain":"player","initial":0}],"canvas":{"boards":[{"id":"throwable","name":"丢出才加分","nodes":[
            {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},
            {"id":"drop","type":"trigger","event":"drop"},
            {"id":"effect","type":"effect","effect":"add","target":"actor","ref":"chestqa:score","value":1}],
            "edges":[{"from":"root","to":"drop","port":"next"},{"from":"drop","to":"effect","port":"next"}]}]}}}}
            """).getAsJsonObject();ExternalContentDelivery.give(a,throwable,"throwable");var item=a.getMainHandItem();a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            open(block,a);menu=a.containerMenu;menu.getSlot(1).set(item);var holder=mod.getHolderBridge().ofPlayer(a);
            backup=file.resolveSibling(file.getFileName()+".test-backup");Files.move(file,backup);Files.createDirectory(file);Files.writeString(file.resolve("fault"),"injected QA fault");
            menu.clicked(1,1,ClickType.THROW,a);check(holder.get(VariableId.parse("chestqa:score"))==0,"failed menu toss cannot execute authored drop outputs");
            Files.delete(file.resolve("fault"));Files.delete(file);Files.move(backup,file);backup=null;
            open(block,a);a.containerMenu.clicked(1,1,ClickType.THROW,a);check(holder.get(VariableId.parse("chestqa:score"))==1,"successful durable menu toss executes output once");
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_CONTAINER_FAILURE_PASS injected filesystem failure rolls back menu and spawned drops");
        }finally{
            if(backup!=null&&Files.exists(backup)){Files.deleteIfExists(file.resolve("fault"));Files.deleteIfExists(file);Files.move(backup,file);}
            a.closeContainer();a.discard();CreatorWorkbenchService.start(level.getServer(),data);
        }
    }
    @GameTest(template="empty",batch="external_container_drain_failure",timeoutTicks=100)
    public static void rejected_drop_keeps_nonreplaying_recovery_journal(GameTestHelper h)throws Exception{
        var level=h.getLevel();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(level.getServer()).dataDir();CreatorWorkbenchService.start(level.getServer(),data.resolve("container-drain-failure-"+UUID.randomUUID()));var a=new Actor(level);
        mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
        java.util.function.Consumer<net.neoforged.neoforge.event.entity.EntityJoinLevelEvent> reject=e->{if(e.getEntity() instanceof ItemEntity item&&item.getItem().is(Items.DIAMOND))e.setCanceled(true);};
        try{
            var block=place(h,a,document(),new BlockPos(1,2,1));mod.getHolderBridge().ofPlayer(a).set(VariableId.parse("chestqa:score"),0);open(block,a);a.closeContainer();var id=block.existingContainerInstance();
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(reject);
            try{check(a.gameMode.destroyBlock(block.getBlockPos()),"world removal still completes when third-party rejects a drop");}finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(reject);}
            var pending=new CanvasContainerStore(data).find(id).orElseThrow();check(pending.status()==CanvasContainerStore.Status.PENDING&&pending.inventories().getFirst().items().getFirst().count()==4,"full failed settlement is retained on disk");
            BlueprintContainers.removed(block);check(count(level,block.getBlockPos(),Items.DIAMOND)==0,"uncertain settlement is not automatically replayed");
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_CONTAINER_DRAIN_FAILURE_PASS canceled spawn retains complete pending inventory, no blind replay");
        }finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(reject);a.closeContainer();a.discard();CreatorWorkbenchService.start(level.getServer(),data);}
    }
}
