package com.reality.neoforge.mixin;
import com.reality.neoforge.item.blueprint.BlueprintStacks;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(ItemEntity.class)
public abstract class BlueprintStackItemEntityMixin {
    @ModifyConstant(method="merge(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)V",constant=@Constant(intValue=64))
    private static int reality$capacity(int original,ItemEntity entity,ItemStack destination,ItemStack source){return BlueprintStacks.extended(destination)?destination.getMaxStackSize():original;}
    @Inject(method="areMergable",at=@At("HEAD"),cancellable=true)
    private static void reality$sum(ItemStack a,ItemStack b,CallbackInfoReturnable<Boolean> cir){
        if(BlueprintStacks.extended(a)||BlueprintStacks.extended(b))cir.setReturnValue((long)a.getCount()+b.getCount()<=b.getMaxStackSize()&&ItemStack.isSameItemSameComponents(a,b));
    }
}
