package com.reality.neoforge.mixin;
import com.reality.neoforge.item.blueprint.BlueprintStacks;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(Slot.class)
public abstract class BlueprintStackSlotMixin {
    @Inject(method="getMaxStackSize(Lnet/minecraft/world/item/ItemStack;)I",at=@At("RETURN"),cancellable=true)
    private void reality$capacity(ItemStack stack,CallbackInfoReturnable<Integer> cir){
        if(((Slot)(Object)this).getMaxStackSize()==99&&BlueprintStacks.extended(stack))cir.setReturnValue(stack.getMaxStackSize());
    }

    @Inject(method="safeInsert(Lnet/minecraft/world/item/ItemStack;I)Lnet/minecraft/world/item/ItemStack;",at=@At("HEAD"),cancellable=true)
    private void reality$safeInsert(ItemStack source,int increment,CallbackInfoReturnable<ItemStack> result) {
        var slot=(Slot)(Object)this;
        if(!BlueprintStacks.extended(source)&&!BlueprintStacks.extended(slot.getItem()))return;
        if(!source.isEmpty()&&slot.mayPlace(source)) {
            var target=slot.getItem();
            int moved=(int)Math.min(Math.min(Math.max(0,increment),source.getCount()),Math.max(0L,(long)slot.getMaxStackSize(source)-target.getCount()));
            if(moved>0&&target.isEmpty())slot.setByPlayer(source.split(moved));
            else if(moved>0&&ItemStack.isSameItemSameComponents(target,source)){
                source.shrink(moved);target.grow(moved);slot.setByPlayer(target);
            }
        }
        result.setReturnValue(source);
    }
}
