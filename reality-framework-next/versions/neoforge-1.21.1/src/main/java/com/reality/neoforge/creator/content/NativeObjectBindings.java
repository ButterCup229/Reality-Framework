package com.reality.neoforge.creator.content;

import com.google.gson.JsonObject;
import com.reality.neoforge.compat.SophisticatedBuildingInventoryCompat;
import com.reality.neoforge.creator.building.BuildingSceneService;
import com.reality.neoforge.item.tool.CreatorToolItem;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.*;
import java.util.*;

/** Author references to existing native instances, not item templates. An RF
 * reference never changes the registry item, copies a container or grants loot.
 * Native SBP UUIDs bridge its carried and placed forms. No inventory policy,
 * building override or restore protection is attached to this identity record. */
public final class NativeObjectBindings extends SavedData {
    private static final Factory<NativeObjectBindings> FACTORY=new Factory<>(NativeObjectBindings::new,NativeObjectBindings::load);
    private static final String MARK="reality_native_binding";
    private record Ref(UUID id,String source,String item,String block,String name,boolean portable){}
    private record Position(String dimension,long pos){}
    private final Map<UUID,Ref> refs=new LinkedHashMap<>();
    private final Map<String,UUID> sources=new HashMap<>();
    private final Map<Position,UUID> positions=new HashMap<>();
    private static final Map<ServerPlayer,UUID> selected=new WeakHashMap<>();
    private static NativeObjectBindings of(MinecraftServer server){return server.overworld().getDataStorage().computeIfAbsent(FACTORY,"reality_native_object_bindings");}
    public static void clear(){selected.clear();}
    private static Position position(ServerLevel level,BlockPos pos){return new Position(level.dimension().location().toString(),pos.asLong());}
    private static Optional<UUID> marker(ItemStack stack){var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();return tag.hasUUID(MARK)?Optional.of(tag.getUUID(MARK)):Optional.empty();}
    private static String source(ItemStack stack,boolean create){
        if(SophisticatedBuildingInventoryCompat.backpackItem(stack))return SophisticatedBuildingInventoryCompat.nativeIdentity(stack,create).map(id->"sbp:"+id).orElse("");
        var id=marker(stack);if(id.isEmpty()&&create){UUID next=UUID.randomUUID();CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->tag.putUUID(MARK,next));id=Optional.of(next);}return id.map(value->"item:"+value).orElse("");
    }
    private Ref bindStack(ItemStack stack,String block){
        if(stack.isEmpty())throw new IllegalArgumentException("请把要选取的物品拿在主手");
        if(stack.getItem() instanceof CreatorToolItem)throw new IllegalArgumentException("请将要绑定的实物拿在主手，而不是创作工具");
        if(stack.getItem() instanceof com.reality.neoforge.item.blueprint.BlueprintItem)throw new IllegalArgumentException("请用 F8 编辑手上的 Reality 物品");
        String key=source(stack,true);
        if(key.isBlank())throw new IllegalArgumentException("原模组尚未提供这件物品的实例身份");
        UUID known=sources.get(key);
        String item=BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        boolean sbp=SophisticatedBuildingInventoryCompat.backpackItem(stack);
        if(block.isEmpty()&&stack.getItem() instanceof BlockItem placed)block=BuiltInRegistries.BLOCK.getKey(placed.getBlock()).toString();
        var previous=known==null?null:refs.get(known);
        if(block.isEmpty()&&previous!=null)block=previous.block;
        var ref=new Ref(previous==null?UUID.randomUUID():previous.id,key,item,block,stack.getHoverName().getString(),sbp);
        refs.put(ref.id,ref);sources.put(key,ref.id);setDirty();return ref;
    }
    /** The client supplies only a selection mode, never trusted target NBT/UUIDs. */
    public static JsonObject execute(ServerPlayer player,JsonObject body){
        if(!player.hasPermissions(2)||player.getServer()==null||!player.isAlive()||player.isSpectator())throw new IllegalStateException("需要当前世界的创作权限");
        var data=of(player.getServer());String operation=body.get("operation").getAsString();Ref ref;
        if(operation.equals("select")){
            String target=body.get("target").getAsString();
            if(target.equals("held")){ref=data.bindStack(player.getMainHandItem(),"");player.getInventory().setChanged();}
            else if(target.equals("block")){
                if(!(player.getMainHandItem().getItem() instanceof CreatorToolItem)||player.containerMenu!=player.inventoryMenu)throw new IllegalStateException("请手持创作工具，对准要绑定的方块");
                var hit=BuildingSceneService.reading(player,()->player.pick(player.blockInteractionRange(),1,false));
                if(!(hit instanceof BlockHitResult blockHit)||hit.getType()!=HitResult.Type.BLOCK)throw new IllegalArgumentException("准星没有指向交互距离内的方块");
                var pos=blockHit.getBlockPos();var level=player.serverLevel();
                if(!player.canInteractWithBlock(pos,0)||!level.mayInteract(player,pos)||!BuildingSceneService.nativeVisible(player,pos))throw new IllegalArgumentException("目标不可访问或只是建筑预览，未绑定其他隐藏实物");
                var entity=level.getBlockEntity(pos);String block=BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString();
                if(SophisticatedBuildingInventoryCompat.supports(entity)){ref=data.bindStack(SophisticatedBuildingInventoryCompat.nativeStack(entity),block);entity.setChanged();}
                else{
                    UUID old=data.positions.get(position(level,pos));ref=old==null?null:data.refs.get(old);
                    if(ref==null||!ref.block.equals(block)){UUID id=UUID.randomUUID();var item=level.getBlockState(pos).getBlock().asItem();ref=new Ref(id,"block:"+id,BuiltInRegistries.ITEM.getKey(item).toString(),block,level.getBlockState(pos).getBlock().getName().getString(),false);data.refs.put(id,ref);data.sources.put(ref.source,id);}
                }
                data.positions.put(position(level,pos),ref.id);data.setDirty();
            }else throw new IllegalArgumentException("未知实物选取方式");
            selected.put(player,ref.id);
        }else{
            UUID id=body.has("id")?UUID.fromString(body.get("id").getAsString()):selected.get(player);ref=id==null?null:data.refs.get(id);
            if(ref==null){if(operation.equals("read")){var empty=new JsonObject();empty.addProperty("selected",false);return empty;}throw new IllegalArgumentException("绑定已不存在，请重新选取实物");}
            if(!operation.equals("read"))throw new IllegalArgumentException("实物选取只登记身份，不修改库存归属");
        }
        return receipt(ref);
    }
    private static JsonObject receipt(Ref ref){var out=new JsonObject();out.addProperty("selected",true);out.addProperty("id",ref.id.toString());out.addProperty("sourceId",ref.source);out.addProperty("itemId",ref.item);out.addProperty("blockId",ref.block);out.addProperty("name",ref.name);out.addProperty("portable",ref.portable);out.addProperty("message","已绑定原实物；没有生成或复制物品");return out;}
    public static boolean bound(ServerLevel level,ItemStack stack){return of(level.getServer()).sources.containsKey(source(stack,false));}
    /** Called by a successful native placement, after the original Mod installs
     * its own stack. This indexes its location without replacing any inventory. */
    public static void placed(ServerLevel level,BlockPos pos,ItemStack stack){
        var data=of(level.getServer());String source=source(stack,false);UUID id=data.sources.get(source);if(id==null)return;
        data.bindStack(stack,BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString());
        if(!id.equals(data.positions.put(position(level,pos),id)))data.setDirty();
    }
    private static NativeObjectBindings load(CompoundTag tag,HolderLookup.Provider registries){
        // Legacy public/backing flags are intentionally ignored; selecting an
        // instance never reinstates the withdrawn inventory override.
        if(tag.getInt("version")!=1)throw new IllegalArgumentException("Unsupported native binding version");var data=new NativeObjectBindings();
        for(var raw:tag.getList("bindings",Tag.TAG_COMPOUND)){var row=(CompoundTag)raw;var ref=new Ref(row.getUUID("id"),row.getString("source"),row.getString("item"),row.getString("block"),row.getString("name"),row.getBoolean("portable"));if(ref.source.isBlank()||data.refs.put(ref.id,ref)!=null||data.sources.put(ref.source,ref.id)!=null)throw new IllegalArgumentException("Duplicate native binding");}
        for(var raw:tag.getList("positions",Tag.TAG_COMPOUND)){var row=(CompoundTag)raw;UUID id=row.getUUID("id");if(!data.refs.containsKey(id)||data.positions.put(new Position(row.getString("dimension"),row.getLong("pos")),id)!=null)throw new IllegalArgumentException("Invalid native binding position");}return data;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){
        var bindings=new ListTag();for(var ref:refs.values()){var row=new CompoundTag();row.putUUID("id",ref.id);row.putString("source",ref.source);row.putString("item",ref.item);row.putString("block",ref.block);row.putString("name",ref.name);row.putBoolean("portable",ref.portable);bindings.add(row);}var places=new ListTag();positions.forEach((pos,id)->{var row=new CompoundTag();row.putString("dimension",pos.dimension);row.putLong("pos",pos.pos);row.putUUID("id",id);places.add(row);});tag.putInt("version",1);tag.put("bindings",bindings);tag.put("positions",places);return tag;
    }
}
