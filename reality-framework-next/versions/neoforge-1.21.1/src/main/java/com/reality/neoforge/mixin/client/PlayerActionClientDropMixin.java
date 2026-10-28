package com.reality.neoforge.mixin.client;

import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LocalPlayer.class)
public abstract class PlayerActionClientDropMixin {
    @Inject(method="drop(Z)Z",at=@At("HEAD"),cancellable=true)
    private void reality$drop(boolean all,CallbackInfoReturnable<Boolean> cir){
        var player=(LocalPlayer)(Object)this;
        if(!PlayerActions.canDrop(player,player.getInventory().getSelected()))cir.setReturnValue(false);
    }
}
