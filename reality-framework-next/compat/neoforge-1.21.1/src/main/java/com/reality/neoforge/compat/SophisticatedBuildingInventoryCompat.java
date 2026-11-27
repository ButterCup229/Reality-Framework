package com.reality.neoforge.compat;

import com.reality.neoforge.creator.building.BuildingCardInventories;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.Function;

/** Optional public-API bridge. No SBP code or classes are bundled. RF owns the
 * isolated stack identity; SBP continues to own its slots, upgrades and menu protocol. */
public final class SophisticatedBuildingInventoryCompat {
    private static final String PREFIX="net.p3pp3rf1y.sophisticatedbackpacks.";
    private static final String HANDLER="reality_building_card";
    private static boolean initialized;
    private static RuntimeException unavailable;
    private static Method fromStack;
    private static Constructor<?> contextConstructor,menuConstructor;
    private SophisticatedBuildingInventoryCompat(){}

    public static boolean supports(BlockEntity entity){
        return entity!=null&&entity.getClass().getName().equals(PREFIX+"backpack.BackpackBlockEntity");
    }
    /** Actual native stack; callers must stay on the server thread and must not
     * replace its item or contents when creating an RF authoring reference. */
    public static ItemStack nativeStack(BlockEntity entity){return supports(entity)?(ItemStack)invoke(invoke(entity,"getBackpackWrapper"),"getBackpack"):ItemStack.EMPTY;}
    public static boolean backpackItem(ItemStack stack){return isBackpack(stack);}
    public static Optional<UUID> nativeIdentity(ItemStack stack,boolean create){
        if(!isBackpack(stack))return Optional.empty();
        if(!create&&!OptionalCompatMixinPlugin.sophisticatedInventorySupported())return Optional.empty();
        var own=wrapper(stack);
        @SuppressWarnings("unchecked") var id=(Optional<UUID>)invoke(own,"getContentsUuid");
        if(id.isEmpty()&&create){UUID next=UUID.randomUUID();invoke(own,"setContentsUuid",new Class<?>[]{UUID.class},next);return Optional.of(next);}return id;
    }
    public static synchronized void initialize(){
        if(initialized||unavailable!=null||!ModList.get().isLoaded("sophisticatedbackpacks"))return;
        if(!OptionalCompatMixinPlugin.sophisticatedInventorySupported()){
            unavailable=new IllegalStateException("独立库存当前适配精妙背包 3.26.21 / Core 1.5.35；此版本可继续使用共享背包");return;
        }
        try{
            var providerType=Class.forName(PREFIX+"util.PlayerInventoryProvider");
            var counts=Class.forName(PREFIX+"util.PlayerInventoryHandler$SlotCountGetter");
            var stacks=Class.forName(PREFIX+"util.PlayerInventoryHandler$SlotStackGetter");
            var context=Class.forName(PREFIX+"common.gui.BackpackContext");
            contextConstructor=Class.forName(PREFIX+"common.gui.BackpackContext$Item").getConstructor(String.class,String.class,int.class);
            menuConstructor=Class.forName(PREFIX+"common.gui.BackpackContainer").getConstructor(int.class,Player.class,context);
            fromStack=Class.forName(PREFIX+"backpack.wrapper.BackpackWrapper").getMethod("fromStack",ItemStack.class);
            Object countProvider=Proxy.newProxyInstance(counts.getClassLoader(),new Class<?>[]{counts},(proxy,method,args)->{
                if(method.getDeclaringClass()==Object.class)return objectMethod(proxy,method,args);
                return BuildingCardInventories.sophisticatedStack((Player)args[0],(String)args[1]).isEmpty()?0:1;
            });
            Object stackProvider=Proxy.newProxyInstance(stacks.getClassLoader(),new Class<?>[]{stacks},(proxy,method,args)->{
                if(method.getDeclaringClass()==Object.class)return objectMethod(proxy,method,args);
                return (int)args[2]==0?BuildingCardInventories.sophisticatedStack((Player)args[0],(String)args[1]):ItemStack.EMPTY;
            });
            // Do not enumerate these virtual stacks as carried backpacks. That would
            // enable hotkeys, magnets, other-player access or automatic upgrades remotely.
            Function<Player,Set<String>> identifiers=player->Set.of();
            var register=providerType.getMethod("addPlayerInventoryHandler",String.class,Function.class,counts,stacks,
                    boolean.class,boolean.class,boolean.class,boolean.class);
            register.invoke(providerType.getMethod("get").invoke(null),HANDLER,identifiers,countProvider,stackProvider,false,false,false,false);
            initialized=true;
        }catch(ReflectiveOperationException|LinkageError failure){
            unavailable=new IllegalStateException("精妙背包版本缺少独立库存接口；原共享背包仍可使用",failure);
            com.reality.neoforge.RealityMod.LOGGER.warn("Sophisticated Backpacks building inventory bridge unavailable",failure);
        }
    }
    private static Object objectMethod(Object proxy,Method method,Object[] args){
        return switch(method.getName()){case "toString"->HANDLER;case "hashCode"->System.identityHashCode(proxy);case "equals"->proxy==args[0];default->null;};
    }
    private static void ready(){initialize();if(unavailable!=null)throw unavailable;if(!initialized)throw new IllegalStateException("需要精妙背包及其兼容接口");}
    private static Object invoke(Object owner,String name,Class<?>[] types,Object... args){
        try{return owner.getClass().getMethod(name,types).invoke(owner,args);}
        catch(ReflectiveOperationException failure){throw new IllegalStateException("精妙背包接口执行失败："+name,failure);}
    }
    private static Object invoke(Object owner,String name){return invoke(owner,name,new Class<?>[0]);}
    private static Object wrapper(ItemStack stack){
        ready();try{return fromStack.invoke(null,stack);}
        catch(ReflectiveOperationException failure){throw new IllegalStateException("无法访问独立背包",failure);}
    }
    public static ItemStack createEmpty(BlockEntity source){
        ready();Object template=invoke(source,"getBackpackWrapper");
        var original=(ItemStack)invoke(template,"getBackpack");
        if(original.isEmpty())throw new IllegalStateException("背包方块没有有效物品身份");
        var fresh=new ItemStack(original.getItem());Object own=wrapper(fresh);
        invoke(own,"setContentsUuid",new Class<?>[]{UUID.class},UUID.randomUUID());
        int slots=((Number)invoke(invoke(template,"getInventoryHandler"),"getSlots")).intValue();
        slots=Math.addExact(slots,Math.multiplyExact(((Number)invoke(template,"getColumnsTaken")).intValue(),((Number)invoke(template,"getNumberOfSlotRows")).intValue()));
        int upgrades=((Number)invoke(invoke(template,"getUpgradeHandler"),"getSlots")).intValue();
        if(slots<1||upgrades<0)throw new IllegalStateException("背包容量无效");
        invoke(own,"setSlotNumbers",new Class<?>[]{int.class,int.class},slots,upgrades);
        invoke(own,"setColors",new Class<?>[]{int.class,int.class},invoke(template,"getMainColor"),invoke(template,"getAccentColor"));
        invoke(own,"setPersistent",new Class<?>[]{boolean.class},true);
        invoke(own,"getInventoryHandler");
        UUID identity=identity(fresh);
        @SuppressWarnings("unchecked") var old=(Optional<UUID>)invoke(template,"getContentsUuid");
        if(old.filter(identity::equals).isPresent())throw new IllegalStateException("拒绝复用共享背包身份");
        return fresh;
    }
    public static UUID identity(ItemStack stack){
        @SuppressWarnings("unchecked") var id=(Optional<UUID>)invoke(wrapper(stack),"getContentsUuid");
        return id.orElseThrow(()->new IllegalStateException("独立背包缺少库存身份"));
    }
    public static void changed(ItemStack stack,Runnable listener){
        var wrapper=wrapper(stack);invoke(wrapper,"setContentsChangeHandler",new Class<?>[]{Runnable.class},listener);
        invoke(wrapper,"setInventorySlotChangeHandler",new Class<?>[]{Runnable.class},listener);
    }
    /** Inspect the public serialized parent context, without depending on SBP's
     * protected fields. Settings and nested menus retain the same parent token. */
    public static String menuToken(AbstractContainerMenu menu){
        if(!initialized||!menu.getClass().getName().startsWith(PREFIX+"common.gui."))return null;
        try{
            Object context=invoke(menu,"getBackpackContext");
            context=invoke(context,"getParentBackpackContext");
            if(!invoke(context,"getType").toString().equals("ITEM_BACKPACK"))return null;
            var buffer=new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            try{invoke(context,"addToBuffer",new Class<?>[]{FriendlyByteBuf.class},buffer);
                return HANDLER.equals(buffer.readUtf())?buffer.readUtf():null;
            }finally{buffer.release();}
        }catch(RuntimeException error){throw new IllegalStateException("无法验证背包菜单归属",error);}
    }
    public static boolean allowedOpenRequest(ServerPlayer player,Object payload){
        if(!HANDLER.equals(invoke(payload,"handlerName")))return true;
        return ((Number)invoke(payload,"slotIndex")).intValue()==0
                &&!BuildingCardInventories.sophisticatedStack(player,(String)invoke(payload,"identifier")).isEmpty();
    }
    public static CompoundTag contents(ItemStack stack){
        @SuppressWarnings("unchecked") var tag=(Optional<CompoundTag>)invoke(wrapper(stack),"getBackpackContents");
        return tag.map(CompoundTag::copy).orElseGet(CompoundTag::new);
    }
    /** SBP nested items also reference external UUID storage. A reset must not
     * reuse their old UUID: that item may now be in a player's retained inventory. */
    public static CompoundTag snapshot(ItemStack stack,HolderLookup.Provider registries){
        try{return snapshot(stack,registries,new HashSet<>(),0,new int[]{0});}
        catch(RuntimeException failure){var invalid=new CompoundTag();invalid.putString("error",failure.getMessage());return invalid;}
    }
    private static CompoundTag snapshot(ItemStack stack,HolderLookup.Provider registries,Set<UUID> visited,int depth,int[] count){
        if(depth>8||++count[0]>4096)throw new IllegalStateException("嵌套背包恢复快照超过安全预算");
        var linked=BuiltInRegistries.DATA_COMPONENT_TYPE.get(ResourceLocation.parse("sophisticatedcore:linked_storage_endpoint"));
        if(linked!=null&&stack.has(linked))throw new IllegalStateException("联动存储背包应放在共享卡；不能复制外部共享组作为恢复基准");
        if(!visited.add(identity(stack)))throw new IllegalStateException("嵌套背包存在重复库存身份");
        var result=new CompoundTag();result.put("contents",contents(stack));var nested=new ListTag();
        var inv=(IItemHandlerModifiable)invoke(wrapper(stack),"getInventoryHandler");
        for(int slot=0;slot<inv.getSlots();slot++){
            var child=inv.getStackInSlot(slot);if(!isBackpack(child))continue;
            @SuppressWarnings("unchecked") var id=(Optional<UUID>)invoke(wrapper(child),"getContentsUuid");if(id.isEmpty())continue;
            var row=snapshot(child,registries,visited,depth+1,count);row.putInt("slot",slot);row.put("stack",child.save(registries));nested.add(row);
        }
        result.put("nested",nested);return result;
    }
    private static boolean isBackpack(ItemStack stack){
        if(stack.isEmpty()||!ModList.get().isLoaded("sophisticatedbackpacks"))return false;
        try{return Class.forName(PREFIX+"backpack.BackpackItem").isInstance(stack.getItem());}
        catch(ClassNotFoundException failure){throw new IllegalStateException("背包物品接口缺失",failure);}
    }
    public static void restoreSnapshot(ItemStack stack,CompoundTag snapshot,HolderLookup.Provider registries){
        validateSnapshot(snapshot,0,new int[]{0});restoreTree(stack,snapshot,registries);
    }
    private static void validateSnapshot(CompoundTag snapshot,int depth,int[] count){
        if(depth>8||++count[0]>4096)throw new IllegalStateException("嵌套背包恢复快照超过安全预算");
        if(!snapshot.getString("error").isEmpty())throw new IllegalStateException(snapshot.getString("error"));
        var slots=new HashSet<Integer>();for(var raw:snapshot.getList("nested",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;int slot=row.getInt("slot");if(slot<0||!slots.add(slot))throw new IllegalStateException("嵌套恢复槽位重复或无效");validateSnapshot(row,depth+1,count);
        }
    }
    private static Map<Integer,ItemStack> restoredChildren(CompoundTag snapshot,HolderLookup.Provider registries){
        // Prepare all detached descendants before replacing the live root.
        var children=new LinkedHashMap<Integer,ItemStack>();
        for(var raw:snapshot.getList("nested",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;var child=ItemStack.parseOptional(registries,row.getCompound("stack"));
            if(!isBackpack(child))throw new IllegalStateException("恢复基准中的嵌套背包物品缺失");
            var uuidType=Objects.requireNonNull(BuiltInRegistries.DATA_COMPONENT_TYPE.get(ResourceLocation.parse("sophisticatedcore:storage_uuid")));
            child.remove(uuidType);var own=wrapper(child);invoke(own,"setContentsUuid",new Class<?>[]{UUID.class},UUID.randomUUID());
            restoreTree(child,row,registries);children.put(row.getInt("slot"),child);
        }
        return children;
    }
    private static void restoreTree(ItemStack stack,CompoundTag snapshot,HolderLookup.Provider registries){
        var children=restoredChildren(snapshot,registries);
        restore(stack,snapshot.getCompound("contents"));var inv=(IItemHandlerModifiable)invoke(wrapper(stack),"getInventoryHandler");
        for(var child:children.entrySet()){
            if(child.getKey()<0||child.getKey()>=inv.getSlots())throw new IllegalStateException("嵌套背包恢复槽位超出原生容量");
            inv.setStackInSlot(child.getKey(),child.getValue());
        }
    }
    public static CompoundTag snapshotContainer(net.minecraft.world.Container container,HolderLookup.Provider registries){
        var snapshot=new CompoundTag();var children=new ListTag();var seen=new HashSet<UUID>();var count=new int[]{0};
        try{for(int slot=0;slot<container.getContainerSize();slot++){
            var stack=container.getItem(slot);if(!isBackpack(stack))continue;
            @SuppressWarnings("unchecked") var id=(Optional<UUID>)invoke(wrapper(stack),"getContentsUuid");if(id.isEmpty())continue;
            var child=snapshot(stack,registries,seen,0,count);child.putInt("slot",slot);child.put("stack",stack.save(registries));children.add(child);
        }snapshot.put("nested",children);}catch(RuntimeException failure){snapshot.putString("error",failure.getMessage());}return snapshot;
    }
    public static void restoreContainer(net.minecraft.world.Container container,CompoundTag snapshot,HolderLookup.Provider registries){
        validateSnapshot(snapshot,0,new int[]{0});var children=restoredChildren(snapshot,registries);
        if(children.keySet().stream().anyMatch(slot->slot>=container.getContainerSize()))throw new IllegalStateException("恢复背包槽位超出容器容量");
        children.forEach(container::setItem);
    }
    public static void restore(ItemStack stack,CompoundTag contents){
        ready();UUID id=identity(stack);
        try{
            var type=Class.forName(PREFIX+"backpack.BackpackStorage");Object storage=type.getMethod("get").invoke(null);
            // setBackpackContents merges keys; remove absent keys too when restoring
            // an empty baseline (otherwise removed upgrades/slots would survive).
            var live=(CompoundTag)invoke(storage,"getOrCreateBackpackContents",new Class<?>[]{UUID.class},id);
            for(String key:new HashSet<>(live.getAllKeys()))live.remove(key);
            invoke(storage,"setBackpackContents",new Class<?>[]{UUID.class,CompoundTag.class},id,contents.copy());
            invoke(storage,"setDirty");
            invoke(wrapper(stack),"setBackpackStack",new Class<?>[]{ItemStack.class},stack);
            invoke(wrapper(stack),"onContentsNbtUpdated");
        }catch(ReflectiveOperationException failure){throw new IllegalStateException("独立背包恢复失败",failure);}
    }
    public static boolean open(ServerPlayer player,String token,ItemStack stack){
        ready();
        try{
            Object context=contextConstructor.newInstance(HANDLER,token,0);
            var provider=new SimpleMenuProvider((id,inventory,owner)->{
                try{return (AbstractContainerMenu)menuConstructor.newInstance(id,owner,context);}
                catch(ReflectiveOperationException failure){throw new IllegalStateException("无法打开原生背包菜单",failure);}
            },stack.getHoverName());
            return player.openMenu(provider,buffer->invoke(context,"toBuffer",new Class<?>[]{FriendlyByteBuf.class,Player.class},buffer,player)).isPresent();
        }catch(ReflectiveOperationException failure){throw new IllegalStateException("无法创建背包访问上下文",failure);}
    }
}
