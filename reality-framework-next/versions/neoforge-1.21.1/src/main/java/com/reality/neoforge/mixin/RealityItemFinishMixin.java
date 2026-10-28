package com.reality.neoforge.mixin;

import com.reality.neoforge.item.reality.RealityItemData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The Finish event runs AFTER vanilla carrier effects; intercept before they can happen. */
@Mixin(ItemStack.class)
public abstract class RealityItemFinishMixin {
    @Inject(method = "finishUsingItem", at = @At("HEAD"), cancellable = true)
    private void reality$skipCarrierFinish(Level level, LivingEntity entity, CallbackInfoReturnable<ItemStack> result) {
        ItemStack stack = (ItemStack)(Object)this;
        if (RealityItemData.hasRealityItemId(stack)) result.setReturnValue(stack);
    }
}
