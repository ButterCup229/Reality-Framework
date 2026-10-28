package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;

/** Vanilla fallback, including loose-item intake. Only successful transfers record hints. */
@Mixin(HopperBlockEntity.class)
public abstract class DeferredHopperTransferMixin {
    @WrapMethod(method="addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/Container;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Direction;)Lnet/minecraft/world/item/ItemStack;")
    private static ItemStack reality$rememberTransfer(Container source,Container destination,ItemStack stack,Direction face,Operation<ItemStack> original){
        int count=stack.getCount();boolean watched=BlueprintDeferredRuntime.watchesTransfer(stack);
        var remainder=original.call(source,destination,stack,face);
        if(watched&&remainder.getCount()<count)BlueprintDeferredRuntime.transferred(source,destination);
        return remainder;
    }
}
