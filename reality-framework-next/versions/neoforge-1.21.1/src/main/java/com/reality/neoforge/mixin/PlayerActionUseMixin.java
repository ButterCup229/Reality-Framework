package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reject the whole completion, including NeoForge Finish and rule dispatch, before consumption. */
@Mixin(LivingEntity.class)
public abstract class PlayerActionUseMixin {
    @Inject(method="completeUsingItem",at=@At("HEAD"),cancellable=true)
    private void reality$finish(CallbackInfo ci){
        if((Object)this instanceof Player player&&!PlayerActions.canContinueUse(player,player.getUseItem())){
            player.stopUsingItem();ci.cancel();
        }
    }
}
