package com.reality.neoforge.item.blueprint;

import com.reality.common.container.CanvasContainerStore;
import com.reality.core.container.*;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.container.PersonalContainerInventory;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import java.io.*;
import java.util.*;

/** Canvas-owned containers. Never attach inventories to appearance IDs or legacy registry entries. */
@EventBusSubscriber(modid=RealityMod.MOD_ID)
public final class BlueprintContainers {
    private BlueprintContainers(){}
    private static final Map<MinecraftServer,CanvasContainerStore> STORES=new IdentityHashMap<>();
    private record ClickDrops(Player player,List<ItemEntity> spawned,List<Runnable> effects){}
    private static final ThreadLocal<ClickDrops> CLICK_DROPS=new ThreadLocal<>();
    static boolean afterClickCommit(Runnable effect){var click=CLICK_DROPS.get();if(click==null)return false;click.effects().add(effect);return true;}
    @SubscribeEvent public static void joined(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event){
        var click=CLICK_DROPS.get();if(click!=null&&event.getLevel()==click.player().level()&&event.getEntity() instanceof ItemEntity item)click.spawned().add(item);
    }
    public static CanvasContainerStore store(MinecraftServer server){return STORES.computeIfAbsent(server,s->new CanvasContainerStore(RealityMod.getInstance().getPathProvider().resolveWorldPaths(s).dataDir()));}
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event){STORES.remove(event.getServer());}
    private static ContainerLocation location(BlueprintBlockEntity block){var p=block.getBlockPos();return new ContainerLocation(block.getLevel().dimension().location().toString(),p.getX(),p.getY(),p.getZ());}
    public static BlockBlueprint.Container selected(BlueprintBlockEntity block,Player player){
        var definition=block.definition().orElse(null);var resolved=block.resolve(player);if(definition==null||resolved==null)return null;
        var properties=definition.properties(resolved);return properties.interactable()?properties.container():null;
    }
    public static boolean open(BlueprintBlockEntity block,ServerPlayer player){
        var spec=selected(block,player);if(spec==null)return false;
        try{
            if(block.isRemoved()||player.level()!=block.getLevel()||player.distanceToSqr(block.getBlockPos().getCenter())>64||player.isSpectator())return true;
            var id=block.containerInstance();var store=store(player.server);var location=location(block);
            // Close first; an old menu must not overwrite the newly opened inventory on stopOpen.
            player.closeContainer();
            var inventory=store.open(id,location,spec.branch(),player.getUUID(),()->seed(spec,player.level().registryAccess()));
            var contents=new Contents(block,player,store,inventory);
            player.openMenu(new SimpleMenuProvider((sync,own,actor)->new Menu(sync,own,contents),Component.literal("个人容器")));
        }catch(RuntimeException|IOException error){RealityMod.LOGGER.error("Canvas container open refused at {}",block.getBlockPos(),error);player.sendSystemMessage(Component.literal("[Reality] 无法安全打开容器，原库存已保留，请检查日志。"));}
        return true;
    }
    private static List<ContainerItem> seed(BlockBlueprint.Container spec,net.minecraft.core.HolderLookup.Provider registries){
        var result=new ArrayList<ContainerItem>();for(var item:spec.contents()){
            var stack=PersonalContainerInventory.toItemStack(item,registries);
            if(stack.isEmpty()||stack.getCount()>new SimpleContainer(0).getMaxStackSize(stack))throw new IllegalArgumentException("初始库存超过该物品单格堆叠上限");
            result.add(PersonalContainerInventory.toContainerItem(item.slot(),stack,registries));
        }return result;
    }
    /** Check all historical branches, including offline owners, before allowing player removal. */
    @SubscribeEvent public static void preflight(BlockEvent.BreakEvent event){
        if(event.isCanceled()||!(event.getLevel().getBlockEntity(event.getPos()) instanceof BlueprintBlockEntity block))return;
        try{drops(block);}catch(RuntimeException|IOException error){event.setCanceled(true);RealityMod.LOGGER.error("Canvas container destruction blocked to protect inventories",error);event.getPlayer().sendSystemMessage(Component.literal("[Reality] 库存读取失败，已阻止破坏，数据保留。"));}
    }
    private static List<ItemStack> drops(BlueprintBlockEntity block)throws IOException{
        var id=block.existingContainerInstance();if(id==null)return List.of();var state=store(block.getLevel().getServer()).find(id).orElse(null);if(state==null)return List.of();
        if(!state.location().equals(location(block)))return List.of(); // A copied NBT never owns the source inventory.
        if(state.status()!=CanvasContainerStore.Status.OPEN)throw new IllegalStateException("该容器结算记录需要人工恢复");
        var result=new ArrayList<ItemStack>();for(var inventory:state.inventories())for(var item:inventory.items()){
            var stack=PersonalContainerInventory.toItemStack(item,block.getLevel().registryAccess());
            if(stack.isEmpty())throw new IllegalStateException("库存物品不可恢复，拒绝丢弃");
            while(!stack.isEmpty())result.add(stack.split(Math.min(stack.getCount(),stack.getMaxStackSize())));
        }return result;
    }
    /** Native removal, including creative, explosions and replacement, spills every remaining
     * materialized inventory. Template seeds are never consulted here. */
    public static void removed(BlueprintBlockEntity block){
        var level=block.getLevel();if(level==null||level.isClientSide())return;
        var id=block.existingContainerInstance();if(id==null)return;
        try{
            var store=store(level.getServer());var state=store.find(id).orElse(null);
            if(state==null||!state.location().equals(location(block)))return;
            if(state.status()==CanvasContainerStore.Status.SETTLED)return;
            var stacks=drops(block);
            var pending=store.prepareDrain(id,location(block)); // Atomic journal BEFORE any entity is emitted.
            for(var online:level.getServer().getPlayerList().getPlayers())if(online.containerMenu instanceof Menu menu&&menu.contents.block==block)online.closeContainer();
            var pos=block.getBlockPos();int index=0;
            for(var stack:stacks){
                var entity=new ItemEntity(level,pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,stack);entity.setDefaultPickUpDelay();
                entity.setUUID(UUID.nameUUIDFromBytes(("canvas-drop:"+id+":"+index++).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                if(!level.addFreshEntity(entity))throw new IllegalStateException("掉落生成被拦截；完整结算日志保留，不自动重放以免复制");
            }
            store.finishDrain(pending);
        }catch(RuntimeException|IOException error){
            RealityMod.LOGGER.error("Canvas container settlement interrupted at {}. Inventory/journal retained under world/reality/data/canvas-containers/{}.json; do NOT replay blindly.",block.getBlockPos(),id,error);
            for(var player:level.getServer().getPlayerList().getPlayers())if(player.hasPermissions(2))player.sendSystemMessage(Component.literal("[Reality] 容器掉落结算异常，数据已保留；请停止操作并检查日志，避免重复补发。"));
        }
    }
    public static final class Contents extends SimpleContainer {
        final BlueprintBlockEntity block;final ServerPlayer owner;final CanvasContainerStore store;
        final UUID instance;final ContainerLocation location;final BlockBlueprint definition;
        CanvasContainerStore.Inventory state;boolean loading=true,failed,batching;
        Contents(BlueprintBlockEntity block,ServerPlayer owner,CanvasContainerStore store,CanvasContainerStore.Inventory state){
            super(27);this.block=block;this.owner=owner;this.store=store;this.state=state;instance=block.containerInstance();location=location(block);definition=block.definition().orElseThrow();
            for(var item:state.items()){
                var stack=PersonalContainerInventory.toItemStack(item,owner.registryAccess());
                if(stack.isEmpty()||stack.getCount()>getMaxStackSize(stack))throw new IllegalStateException("现有库存超出当前物品/容器容量，拒绝打开以免截断物品");
                setItem(item.slot(),stack);
            }loading=false;
        }
        @Override public boolean stillValid(Player player){
            if(failed||player!=owner||block.isRemoved()||owner.level()!=block.getLevel()||owner.distanceToSqr(block.getBlockPos().getCenter())>64||owner.level().getBlockEntity(block.getBlockPos())!=block||!instance.equals(block.existingContainerInstance())||block.definition().orElse(null)!=definition)return false;
            var selected=selected(block,player);return selected!=null&&selected.branch().equals(state.branch());
        }
        @Override public void setChanged(){
            super.setChanged();if(loading||failed||batching)return;
            try{commit();}catch(RuntimeException|IOException error){failure(error);}
        }
        private void commit()throws IOException{
            var items=new ArrayList<ContainerItem>();for(int i=0;i<getContainerSize();i++)if(!getItem(i).isEmpty())items.add(PersonalContainerInventory.toContainerItem(i,getItem(i),owner.registryAccess()));
            state=store.update(instance,location,state,items);
        }
        private void failure(Exception error){failed=true;RealityMod.LOGGER.error("Canvas inventory update failed; previous durable state retained, menu disabled",error);owner.sendSystemMessage(Component.literal("[Reality] 库存保存失败，已停用此菜单，请停止操作并检查日志。"));}
        // No stopOpen commit: all actual slot changes commit while active. Closing stale menus is read-only.
    }
    private static final class Menu extends ChestMenu {
        final Contents contents;
        Menu(int id,Inventory inventory,Contents contents){super(MenuType.GENERIC_9x3,id,inventory,contents,3);this.contents=contents;}
        @Override public void clicked(int slot,int button,ClickType type,Player player){
            if(!stillValid(player)){player.closeContainer();return;}
            var own=player.getInventory();var beforeOwn=new ArrayList<ItemStack>();for(int i=0;i<own.getContainerSize();i++)beforeOwn.add(own.getItem(i).copy());
            var before=new ArrayList<ItemStack>();for(int i=0;i<27;i++)before.add(contents.getItem(i).copy());var carried=getCarried().copy();
            var previous=CLICK_DROPS.get();var drops=new ClickDrops(player,new ArrayList<>(),new ArrayList<>());CLICK_DROPS.set(drops);contents.batching=true;boolean committed=false;
            try{
                super.clicked(slot,button,type,player);contents.commit();committed=true;
            }catch(RuntimeException|IOException error){
                // One durable write per whole click, not per intermediate setChanged. Failed writes
                // restore cursor/inventory and revoke synchronous drops before any player can pick them up.
                for(int i=0;i<27;i++)contents.setItem(i,before.get(i));for(int i=0;i<beforeOwn.size();i++)own.setItem(i,beforeOwn.get(i));setCarried(carried);drops.spawned().forEach(ItemEntity::discard);
                contents.failure(error);player.closeContainer();
            }finally{contents.batching=false;if(previous==null)CLICK_DROPS.remove();else CLICK_DROPS.set(previous);}
            if(committed)for(var effect:drops.effects())try{effect.run();}catch(RuntimeException error){RealityMod.LOGGER.error("Committed container drop effect failed; inventory transaction retained",error);}
        }
        @Override public ItemStack quickMoveStack(Player player,int slot){return stillValid(player)?super.quickMoveStack(player,slot):ItemStack.EMPTY;}
    }
}
