package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockItem.class)
public abstract class PlayerActionPlaceMixin {
    @Inject(method="place",at=@At("HEAD"),cancellable=true)
    private void reality$place(BlockPlaceContext context,CallbackInfoReturnable<InteractionResult> cir){
        if(!PlayerActions.canPlace(context.getPlayer(),((BlockItem)(Object)this).getBlock()))cir.setReturnValue(InteractionResult.FAIL);
    }
}
