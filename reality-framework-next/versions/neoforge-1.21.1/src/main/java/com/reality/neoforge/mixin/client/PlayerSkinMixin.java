package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.state.ClientPlayerSkins;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayer.class)
public abstract class PlayerSkinMixin {
    @Inject(method="getSkin",at=@At("RETURN"),cancellable=true)
    private void reality$skin(CallbackInfoReturnable<PlayerSkin> result) {
        result.setReturnValue(ClientPlayerSkins.override((AbstractClientPlayer)(Object)this, result.getReturnValue()));
    }
}
