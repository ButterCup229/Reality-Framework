package com.reality.neoforge.item.blueprint;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.util.UUID;

/** Shared definitions stack normally; per-piece state is created only by an explicit editing action. */
public final class BlueprintStacks {
    private static final String STACK_LIMIT="reality:stack_limit";
    private static final java.util.Map<Player,Long> WARNINGS=new java.util.WeakHashMap<>();
    private BlueprintStacks() {}
    /** A published per-piece capability must never silently turn 64 old items into one holder.
     * Leave aggregate stacks byte-for-byte intact until the owner separates one item. */
    public static boolean prepareRuntime(ItemStack stack,com.reality.core.creator.content.ItemBlueprint definition,
                                         net.minecraft.world.level.Level level,Player player){
        if(!definition.requiresIndividual()&&!(level.isClientSide()&&com.reality.neoforge.client.state.ClientItemBlueprintCache.requiresIndividual(definition.id())))return true;
        if(stack.getCount()!=1){
            if(!level.isClientSide()&&player!=null){long now=level.getGameTime();if(now-WARNINGS.getOrDefault(player,Long.MIN_VALUE/2)>=100){
                WARNINGS.put(player,now);player.displayClientMessage(net.minecraft.network.chat.Component.literal("此物品已增加独立功能，请先分出单件使用；整叠物品已保留"),true);
            }}
            return false;
        }
        if(!level.isClientSide()){
            var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
            if(!data.getBoolean("reality:individual")||!data.hasUUID("reality:holder_id")||stack.getMaxStackSize()!=1)makeIndividual(stack);
            if(!definition.budgets().isEmpty())try{BlueprintItemTimeBudgets.observe(stack,level,definition);}
            catch(RuntimeException error){
                long now=level.getGameTime();if(now-WARNINGS.getOrDefault(player,Long.MIN_VALUE/2)>=100){WARNINGS.put(player,now);com.reality.neoforge.RealityMod.LOGGER.warn("Item time budget unavailable; action rejected and data preserved: {}",error.getMessage());}
                return false;
            }
        }
        return true;
    }
    public static String eventIdentity(ItemStack stack){
        var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
        return data.hasUUID("reality:holder_id")?data.getUUID("reality:holder_id").toString():BlueprintItem.id(stack).map(UUID::toString).orElse(stack.getItem().toString());
    }
    /** Equipment snapshots differ after damage/timer/variable updates without changing the item. */
    public static boolean sameInstance(ItemStack a,ItemStack b){
        if(a.isEmpty()||b.isEmpty()||!ItemStack.isSameItem(a,b))return false;
        if(BlueprintItem.id(a).isEmpty()||!BlueprintItem.id(a).equals(BlueprintItem.id(b)))return ItemStack.isSameItemSameComponents(a,b);
        var x=a.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();var y=b.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
        if(x.hasUUID("reality:holder_id")||y.hasUUID("reality:holder_id"))return x.hasUUID("reality:holder_id")&&y.hasUUID("reality:holder_id")&&x.getUUID("reality:holder_id").equals(y.getUUID("reality:holder_id"));
        return ItemStack.isSameItemSameComponents(a,b);
    }
    /** Find the surviving instance, never write to LivingEquipmentChangeEvent's old snapshot. */
    public static ItemStack findOwnedInstance(Player player,ItemStack snapshot){
        ItemStack found=ItemStack.EMPTY;
        for(int i=0;i<player.getInventory().getContainerSize();i++){var candidate=player.getInventory().getItem(i);if(sameInstance(candidate,snapshot)){if(!found.isEmpty()&&found!=candidate)return ItemStack.EMPTY;found=candidate;}}
        var carried=player.containerMenu.getCarried();if(sameInstance(carried,snapshot)){if(!found.isEmpty()&&found!=carried)return ItemStack.EMPTY;found=carried;}
        return found;
    }
    public static boolean individual(ItemStack stack) {
        var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
        if(data.getBoolean("reality:individual")||stack.has(DataComponents.MAX_DAMAGE))return true;
        // Unknown custom data is preserved conservatively, never discarded to force a merge.
        for(String key:data.getAllKeys()) {
            if(key.equals(BlueprintItem.BLUEPRINT_KEY)||key.equals("reality:holder_id")||key.equals(STACK_LIMIT))continue;
            if(key.equals("reality:variables")&&data.contains(key,Tag.TAG_COMPOUND)&&data.getCompound(key).isEmpty())continue;
            return true;
        }
        return false;
    }
    public static void normalize(ItemStack stack) {
        if(BlueprintItem.id(stack).isEmpty()||individual(stack))return;
        var current=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
        if(current.contains("reality:holder_id")||current.contains("reality:variables"))CustomData.update(DataComponents.CUSTOM_DATA,stack,data->{data.remove("reality:holder_id");data.remove("reality:variables");});
        // Earlier builds only ever set 1 as a generic-carrier restriction. No inventory counts are changed.
        int limit=current.contains(STACK_LIMIT,Tag.TAG_INT)?current.getInt(STACK_LIMIT):64;
        if(limit<1)return;
        if(stack.getOrDefault(DataComponents.MAX_STACK_SIZE,64)!=Math.min(99,limit))stack.set(DataComponents.MAX_STACK_SIZE,Math.min(99,limit));
    }
    /** Does not truncate counts when an author lowers the limit; existing overfull stacks can be split. */
    public static void configureLimit(ItemStack stack,com.reality.core.creator.content.ItemBlueprint definition) {
        if(individual(stack)||definition.requiresIndividual())return;
        int limit=definition.capabilities().stackLimit();
        var current=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
        if(limit==64){if(current.contains(STACK_LIMIT))CustomData.update(DataComponents.CUSTOM_DATA,stack,data->data.remove(STACK_LIMIT));}
        else if(!current.contains(STACK_LIMIT,Tag.TAG_INT)||current.getInt(STACK_LIMIT)!=limit)CustomData.update(DataComponents.CUSTOM_DATA,stack,data->data.putInt(STACK_LIMIT,limit));
        if(stack.getOrDefault(DataComponents.MAX_STACK_SIZE,64)!=Math.min(99,limit))stack.set(DataComponents.MAX_STACK_SIZE,Math.min(99,limit));
    }
    public static int configuredLimit(ItemStack stack) {
        if(!(stack.getItem() instanceof BlueprintItem))return stack.getOrDefault(DataComponents.MAX_STACK_SIZE,64);
        if(individual(stack))return 1;
        var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
        int value=data.contains(STACK_LIMIT,Tag.TAG_INT)?data.getInt(STACK_LIMIT):stack.getOrDefault(DataComponents.MAX_STACK_SIZE,64);
        return value>0?value:64;
    }
    public static boolean extended(ItemStack stack){return stack.getItem() instanceof BlueprintItem && (configuredLimit(stack)>99 || stack.getCount()>99);}
    public static void makeIndividual(ItemStack stack) {
        if(BlueprintItem.id(stack).isEmpty()||stack.getCount()!=1)throw new IllegalArgumentException("请先分出单件再设置独立数值");
        CustomData.update(DataComponents.CUSTOM_DATA,stack,data->{
            data.putBoolean("reality:individual",true);
            if(!data.hasUUID("reality:holder_id"))data.putUUID("reality:holder_id",UUID.randomUUID());
        });
        stack.set(DataComponents.MAX_STACK_SIZE,1);
    }
    public static ItemStack prepareHeldIndividual(Player player) {
        ItemStack held=player.getMainHandItem();
        if(BlueprintItem.id(held).isEmpty())return held;
        if(held.getCount()>1) {
            int slot=player.getInventory().getFreeSlot();
            if(slot<0)throw new IllegalArgumentException("请留一个背包空位，用来分开这件物品；整叠未改动");
            var one=held.copyWithCount(1);makeIndividual(one);
            var rest=held.copyWithCount(held.getCount()-1);
            player.getInventory().setItem(slot,rest);player.setItemInHand(InteractionHand.MAIN_HAND,one);
            return one;
        }
        makeIndividual(held);return held;
    }
    public static boolean giveOne(Player player,ItemStack item) {
        // Inventory.add can partially write. Preflight and then make one bounded, non-dropping change instead.
        for(int slot=0;slot<player.getInventory().items.size();slot++) {
            var target=player.getInventory().getItem(slot);
            normalize(target);
            if(!target.isEmpty()&&ItemStack.isSameItemSameComponents(target,item)&&target.getCount()<target.getMaxStackSize()) {
                target.grow(1);return true;
            }
        }
        int slot=player.getInventory().getFreeSlot();if(slot<0)return false;
        player.getInventory().setItem(slot,item);return true;
    }
}
