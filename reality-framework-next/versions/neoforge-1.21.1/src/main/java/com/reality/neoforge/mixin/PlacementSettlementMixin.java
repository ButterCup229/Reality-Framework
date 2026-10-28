package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.reality.neoforge.event.PlacementTransactions;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemStack.class)
public abstract class PlacementSettlementMixin {
    @WrapOperation(method="useOn",at=@At(value="INVOKE",target="Lnet/neoforged/neoforge/common/CommonHooks;onPlaceItemIntoWorld(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",remap=false))
    private InteractionResult reality$afterProtection(UseOnContext context,Operation<InteractionResult> original){
        return PlacementTransactions.use(context,()->original.call(context));
    }
}
