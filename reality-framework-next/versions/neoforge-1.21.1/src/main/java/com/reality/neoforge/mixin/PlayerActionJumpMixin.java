package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class PlayerActionJumpMixin {
    @Inject(method="jumpFromGround",at=@At("HEAD"),cancellable=true)
    private void reality$groundJump(CallbackInfo ci){
        if((Object)this instanceof Player player&&!player.getAbilities().flying&&!PlayerActions.canJump(player))ci.cancel();
    }
}
