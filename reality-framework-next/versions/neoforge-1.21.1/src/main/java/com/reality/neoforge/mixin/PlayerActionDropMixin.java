package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Q / Ctrl+Q: cancel before inventory.removeFromSelected, not in ItemTossEvent. */
@Mixin(ServerPlayer.class)
public abstract class PlayerActionDropMixin {
    @Inject(method="drop(Z)Z",at=@At("HEAD"),cancellable=true)
    private void reality$drop(boolean all,CallbackInfoReturnable<Boolean> cir){
        var player=(ServerPlayer)(Object)this;
        if(!PlayerActions.canDrop(player,player.getInventory().getSelected())){
            player.containerMenu.sendAllDataToRemote();
            cir.setReturnValue(false);
        }
    }
}
