package com.reality.neoforge.creator.building;

import com.reality.neoforge.compat.SophisticatedBuildingInventoryCompat;
import com.reality.neoforge.network.creator.BuildingInventoryPayload;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Server-owned per-card inventories. Never swaps the physical block entity or
 * inserts the isolated backing stack into a player's inventory. Shared cards use
 * their existing native container and bypass this repository completely. */
public final class BuildingCardInventories extends SavedData {
    private static final Factory<BuildingCardInventories> FACTORY=new Factory<>(BuildingCardInventories::new,BuildingCardInventories::load);
    public record Key(String scene,String card,BlockPos pos){
        public Key{UUID.fromString(scene);if(!card.equals("base"))UUID.fromString(card);pos=pos.immutable();}
    }
    private static final class Entry {
        String block,kind;int slots;
        CompoundTag saved=new CompoundTag(),baseline=new CompoundTag();
        SimpleContainer inventory;ItemStack backpack;
        boolean restoring;
    }
    private record Session(ServerLevel level,Key key,Key other,String token,Entry entry){}
    private static final Map<UUID,Session> sessions=new HashMap<>();
    private static BuildingInventoryPayload client;
    private final Map<Key,Entry> entries=new LinkedHashMap<>();
    static BuildingCardInventories of(ServerLevel level){return level.getDataStorage().computeIfAbsent(FACTORY,"reality_building_card_inventories");}
    public static void clearSessions(){sessions.clear();}
    static void logout(UUID player){sessions.remove(player);}
    public static void clearClient(){client=null;}
    public static void receive(BuildingInventoryPayload payload){SophisticatedBuildingInventoryCompat.initialize();client=payload;}

    /** The optional Mod invokes this only for a named RF context. Enumeration is
     * deliberately empty so normal backpack hotkeys/ticks cannot access it. */
    public static ItemStack sophisticatedStack(Player player,String token){
        if(player.level().isClientSide){var current=client;return current!=null&&current.token().equals(token)
                &&current.dimension().equals(player.level().dimension().location())?current.stack():ItemStack.EMPTY;}
        if(!(player instanceof ServerPlayer serverPlayer))return ItemStack.EMPTY;
        var session=sessions.get(player.getUUID());
        return session!=null&&session.token.equals(token)&&valid(serverPlayer,session)&&session.entry.backpack!=null?session.entry.backpack:ItemStack.EMPTY;
    }
    private static boolean valid(ServerPlayer player,Session session){
        return player.serverLevel()==session.level&&player.canInteractWithBlock(session.key.pos,4)
                &&BuildingSceneService.inventoryOwnerMatches(player,session.key)
                &&(session.other==null||BuildingSceneService.inventoryOwnerMatches(player,session.other));
    }
    static boolean enforce(ServerPlayer player){
        var session=sessions.get(player.getUUID());
        String token=SophisticatedBuildingInventoryCompat.menuToken(player.containerMenu);
        if(session==null){if(token==null)return true;player.closeContainer();return false;}
        if(player.containerMenu==player.inventoryMenu){sessions.remove(player.getUUID());return true;}
        if(!(player.containerMenu instanceof CardMenu cardMenu&&cardMenu.session==session)&&!session.token.equals(token)){
            sessions.remove(player.getUUID());return true;
        }
        if(!valid(player,session)){sessions.remove(player.getUUID());player.closeContainer();return false;}return true;
    }
    static boolean affected(ServerPlayer player,java.util.function.Predicate<BlockPos> position){
        var session=sessions.get(player.getUUID());return session!=null&&player.containerMenu!=player.inventoryMenu
                &&(position.test(session.key.pos)||session.other!=null&&position.test(session.other.pos));
    }
    static void tick(Collection<ServerPlayer> players){
        var online=new HashSet<UUID>();for(var player:players){online.add(player.getUUID());enforce(player);}
        sessions.keySet().removeIf(id->!online.contains(id));
    }
    static boolean supports(BlockEntity entity){
        return entity instanceof ChestBlockEntity||entity instanceof BarrelBlockEntity||entity instanceof ShulkerBoxBlockEntity
                ||SophisticatedBuildingInventoryCompat.supports(entity);
    }
    static boolean open(ServerPlayer player,Key key,BlockEntity entity){
        if(!supports(entity))throw new IllegalStateException("该容器尚无独立库存适配，请使用共享数据；原库存未改动");
        if(entity instanceof ChestBlockEntity&&net.minecraft.world.level.block.ChestBlock.getContainer((net.minecraft.world.level.block.ChestBlock)entity.getBlockState().getBlock(),entity.getBlockState(),player.level(),key.pos,false)==null)return false;
        var repository=of(player.serverLevel());var entry=repository.entry(player.serverLevel(),key,entity);
        if(entry.kind.equals("backpack")&&!player.connection.hasChannel(BuildingInventoryPayload.TYPE))
            throw new IllegalStateException("客户端不支持独立背包，请更新 Reality Framework");
        Container container=entry.inventory;Key other=null;
        if(entity instanceof ChestBlockEntity&&entity.getBlockState().getValue(net.minecraft.world.level.block.ChestBlock.TYPE)!=net.minecraft.world.level.block.state.properties.ChestType.SINGLE){
            var adjacent=key.pos.relative(net.minecraft.world.level.block.ChestBlock.getConnectedDirection(entity.getBlockState()));
            var neighborKey=BuildingSceneService.inventoryOwner(player,adjacent);
            var neighbor=player.serverLevel().getBlockEntity(adjacent);
            if(neighborKey==null||!neighborKey.scene.equals(key.scene)||!neighborKey.card.equals(key.card)||!(neighbor instanceof ChestBlockEntity)||!BuildingSceneService.inventoryOwnerMatches(player,neighborKey))
                throw new IllegalStateException("双箱两半必须属于同一张独立建筑卡");
            if(!((ChestBlockEntity)neighbor).canOpen(player))return false;
            other=neighborKey;var second=repository.entry(player.serverLevel(),other,neighbor).inventory;
            container=entity.getBlockState().getValue(net.minecraft.world.level.block.ChestBlock.TYPE)==net.minecraft.world.level.block.state.properties.ChestType.RIGHT
                    ?new CompoundContainer(entry.inventory,second):new CompoundContainer(second,entry.inventory);
        }
        if(entity instanceof net.minecraft.world.level.block.entity.BaseContainerBlockEntity nativeContainer&&!nativeContainer.canOpen(player))return false;
        var session=new Session(player.serverLevel(),key,other,UUID.randomUUID().toString(),entry);sessions.put(player.getUUID(),session);
        try{
            boolean opened;
            if(entry.kind.equals("backpack")){
                PacketDistributor.sendToPlayer(player,new BuildingInventoryPayload(session.token,player.level().dimension().location(),entry.backpack.copy()));
                opened=SophisticatedBuildingInventoryCompat.open(player,session.token,entry.backpack);
            }else{
                Component title=entity instanceof Nameable named?named.getDisplayName():Component.translatable(entity.getBlockState().getBlock().getDescriptionId());
                var openedContainer=container;
                opened=player.openMenu(new SimpleMenuProvider((id,inventory,owner)->new CardMenu(id,inventory,openedContainer,openedContainer.getContainerSize()/9,session),title)).isPresent();
            }
            if(!opened)sessions.remove(player.getUUID(),session);return opened;
        }catch(RuntimeException failure){sessions.remove(player.getUUID(),session);throw failure;}
    }
    private Entry entry(ServerLevel level,Key key,BlockEntity source){
        String block=BuiltInRegistries.BLOCK.getKey(source.getBlockState().getBlock()).toString();
        var entry=entries.get(key);
        if(entry==null){
            entry=new Entry();entry.block=block;
            if(SophisticatedBuildingInventoryCompat.supports(source)){
                entry.kind="backpack";entry.backpack=SophisticatedBuildingInventoryCompat.createEmpty(source);
                entry.saved.put("stack",entry.backpack.save(level.registryAccess()));
                entry.baseline.put("stack",entry.backpack.save(level.registryAccess()));
                entry.baseline.put("contents",SophisticatedBuildingInventoryCompat.contents(entry.backpack));
                entry.baseline.put("backpackSnapshot",SophisticatedBuildingInventoryCompat.snapshot(entry.backpack,level.registryAccess()));
            }else{
                entry.kind="container";entry.slots=((Container)source).getContainerSize();
                if(entry.slots<9||entry.slots>54||entry.slots%9!=0)throw new IllegalStateException("原生容器容量不适合箱子菜单，需要专门适配");
                entry.saved.put("items",new ListTag());entry.baseline=entry.saved.copy();
            }
            entries.put(key,entry);setDirty();
        }
        if(!entry.block.equals(block))throw new IllegalStateException("此卡该位置已有另一种独立容器，库存保留；不能隐式替换容器类型");
        initialize(level,key,entry);return entry;
    }
    private void initialize(ServerLevel level,Key key,Entry entry){
        if(entry.kind.equals("backpack")){
            if(entry.backpack==null){entry.backpack=ItemStack.parseOptional(level.registryAccess(),entry.saved.getCompound("stack"));if(entry.backpack.isEmpty())throw new IllegalStateException("独立背包物品缺失；保存数据保留");}
            SophisticatedBuildingInventoryCompat.changed(entry.backpack,()->changed(level,key,entry));
        }else if(entry.inventory==null){
            entry.inventory=new SimpleContainer(entry.slots);loadItems(entry.inventory,entry.saved.getList("items",Tag.TAG_COMPOUND),level.registryAccess());
            entry.inventory.addListener(ignored->changed(level,key,entry));
        }
    }
    private void changed(ServerLevel level,Key key,Entry entry){
        if(entry.restoring)return;
        if(entry.backpack!=null)entry.saved.put("stack",entry.backpack.save(level.registryAccess()));
        else if(entry.inventory!=null)entry.saved.put("items",saveItems(entry.inventory,level.registryAccess()));
        if(BuildingSceneService.inventoryAuthoring(key)){
            entry.baseline=entry.saved.copy();
            if(entry.backpack!=null){entry.baseline.put("contents",SophisticatedBuildingInventoryCompat.contents(entry.backpack));
                entry.baseline.put("backpackSnapshot",SophisticatedBuildingInventoryCompat.snapshot(entry.backpack,level.registryAccess()));}
            else if(entry.inventory!=null)entry.baseline.put("containedBackpacks",SophisticatedBuildingInventoryCompat.snapshotContainer(entry.inventory,level.registryAccess()));
        }
        setDirty();
    }
    /** Native settings/upgrades may only dirty SBP's external store. Capture the
     * final author state before releasing the author lease, without scanning it
     * every tick or changing the baseline during normal play. */
    void finishAuthoring(ServerLevel level,String scene,String card){
        for(var row:entries.entrySet())if(row.getKey().scene.equals(scene)&&row.getKey().card.equals(card)
                &&(row.getValue().backpack!=null||row.getValue().inventory!=null))changed(level,row.getKey(),row.getValue());
    }
    /** Called only after menu protection and durable structural reset have succeeded. */
    void restoreColumn(ServerLevel level,String scene,String card,long column){
        var selected=entries.entrySet().stream().filter(row->row.getKey().scene.equals(scene)&&row.getKey().card.equals(card)
                &&net.minecraft.world.level.ChunkPos.asLong(row.getKey().pos)==column).toList();
        var before=new LinkedHashMap<Entry,CompoundTag>();
        BuildingSceneService.requireRestoreMenusClosed(level,selected.stream().map(row->row.getKey().pos).collect(java.util.stream.Collectors.toSet()));
        for(var row:selected){var entry=row.getValue();initialize(level,row.getKey(),entry);var snapshot=entry.saved.copy();if(entry.backpack!=null)snapshot.put("contents",SophisticatedBuildingInventoryCompat.contents(entry.backpack));before.put(entry,snapshot);}
        try{for(var row:selected)apply(level,row.getValue(),row.getValue().baseline);setDirty();}
        catch(RuntimeException failure){for(var row:before.entrySet())try{apply(level,row.getKey(),row.getValue());}catch(RuntimeException rollback){failure.addSuppressed(rollback);}throw failure;}
    }
    private void apply(ServerLevel level,Entry entry,CompoundTag snapshot){
        entry.restoring=true;
        try{
            if(entry.backpack!=null){
                var baselineStack=ItemStack.parseOptional(level.registryAccess(),snapshot.getCompound("stack"));
                if(baselineStack.isEmpty()||!SophisticatedBuildingInventoryCompat.identity(baselineStack).equals(SophisticatedBuildingInventoryCompat.identity(entry.backpack)))
                    throw new IllegalStateException("背包恢复身份不匹配，拒绝覆盖其他库存");
                if(snapshot.contains("backpackSnapshot",Tag.TAG_COMPOUND))SophisticatedBuildingInventoryCompat.restoreSnapshot(baselineStack,snapshot.getCompound("backpackSnapshot"),level.registryAccess());
                else SophisticatedBuildingInventoryCompat.restore(baselineStack,snapshot.getCompound("contents"));
                // No menu may hold the old stack during reset. Restore capacity,
                // colours and settings metadata as well as external UUID contents.
                entry.backpack=baselineStack;
                entry.saved.put("stack",entry.backpack.save(level.registryAccess()));
            }else{
                entry.inventory.clearContent();loadItems(entry.inventory,snapshot.getList("items",Tag.TAG_COMPOUND),level.registryAccess());
                if(snapshot.contains("containedBackpacks",Tag.TAG_COMPOUND))SophisticatedBuildingInventoryCompat.restoreContainer(entry.inventory,snapshot.getCompound("containedBackpacks"),level.registryAccess());
                entry.saved.put("items",saveItems(entry.inventory,level.registryAccess()));
            }
        }finally{entry.restoring=false;}
    }
    // SimpleContainer's own tag codec packs items together (villager inventory).
    // Building containers need exact slot identity, including empty middle slots.
    private static ListTag saveItems(SimpleContainer container,HolderLookup.Provider registries){
        var items=new ListTag();for(int slot=0;slot<container.getContainerSize();slot++){
            var stack=container.getItem(slot);if(stack.isEmpty())continue;
            var row=new CompoundTag();row.putInt("slot",slot);row.put("item",stack.save(registries));items.add(row);
        }return items;
    }
    private static void loadItems(SimpleContainer container,ListTag items,HolderLookup.Provider registries){
        var decoded=new LinkedHashMap<Integer,ItemStack>();
        for(var raw:items){var row=(CompoundTag)raw;int slot=row.getInt("slot");var stack=ItemStack.parseOptional(registries,row.getCompound("item"));
            if(slot<0||slot>=container.getContainerSize()||stack.isEmpty()||decoded.put(slot,stack)!=null)throw new IllegalArgumentException("Invalid isolated container slot");
        }
        container.clearContent();decoded.forEach(container::setItem);
    }
    static BuildingCardInventories load(CompoundTag tag,HolderLookup.Provider registries){
        if(tag.getInt("version")!=1)throw new IllegalArgumentException("Unsupported independent inventory version");
        var result=new BuildingCardInventories();
        for(var raw:tag.getList("entries",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;var key=new Key(row.getString("scene"),row.getString("card"),BlockPos.of(row.getLong("pos")));
            var entry=new Entry();entry.block=row.getString("block");entry.kind=row.getString("kind");entry.slots=row.getInt("slots");
            if(!Set.of("backpack","container").contains(entry.kind)||entry.block.isBlank()
                    ||entry.kind.equals("container")&&(entry.slots<9||entry.slots>54||entry.slots%9!=0))throw new IllegalArgumentException("Invalid independent inventory");
            entry.saved=row.getCompound("current").copy();entry.baseline=row.getCompound("baseline").copy();
            if(result.entries.put(key,entry)!=null)throw new IllegalArgumentException("Duplicate independent inventory");
        }
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){
        var rows=new ListTag();for(var item:entries.entrySet()){
            var key=item.getKey();var entry=item.getValue();var row=new CompoundTag();row.putString("scene",key.scene);row.putString("card",key.card);row.putLong("pos",key.pos.asLong());
            row.putString("block",entry.block);row.putString("kind",entry.kind);row.putInt("slots",entry.slots);
            if(entry.backpack!=null)entry.saved.put("stack",entry.backpack.save(registries));
            if(entry.inventory!=null)entry.saved.put("items",saveItems(entry.inventory,registries));
            row.put("current",entry.saved.copy());row.put("baseline",entry.baseline.copy());rows.add(row);
        }
        tag.putInt("version",1);tag.put("entries",rows);return tag;
    }
    private static final class CardMenu extends ChestMenu {
        private final Session session;
        CardMenu(int id,net.minecraft.world.entity.player.Inventory inventory,Container container,int rows,Session session){
            super(type(rows),id,inventory,container,rows);this.session=session;
        }
        private static MenuType<ChestMenu> type(int rows){return switch(rows){case 1->MenuType.GENERIC_9x1;case 2->MenuType.GENERIC_9x2;case 3->MenuType.GENERIC_9x3;case 4->MenuType.GENERIC_9x4;case 5->MenuType.GENERIC_9x5;case 6->MenuType.GENERIC_9x6;default->throw new IllegalArgumentException("rows");};}
        @Override public boolean stillValid(Player player){return player instanceof ServerPlayer serverPlayer&&valid(serverPlayer,session);}
    }
}
