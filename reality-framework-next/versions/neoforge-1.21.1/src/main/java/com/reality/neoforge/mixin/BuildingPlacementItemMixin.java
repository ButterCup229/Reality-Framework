package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.building.BuildingPlacement;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Runs after the existing player-use restrictions, at the actual item fallback. */
@Mixin(value=ItemStack.class,priority=900)
public abstract class BuildingPlacementItemMixin {
    @Inject(method="useOn",at=@At("HEAD"),cancellable=true)
    private void reality$recordFallback(UseOnContext context,CallbackInfoReturnable<InteractionResult> callback){
        var result=BuildingPlacement.useOn(context);
        if(result!=null)callback.setReturnValue(result);
    }
}
