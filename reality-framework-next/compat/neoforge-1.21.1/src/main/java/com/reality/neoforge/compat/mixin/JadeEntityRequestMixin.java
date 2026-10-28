package com.reality.neoforge.compat.mixin;

import com.reality.neoforge.compat.jade.JadeServerProtection;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "snownee.jade.impl.EntityAccessorImpl$SyncData", remap = false)
public abstract class JadeEntityRequestMixin {
    @Shadow public abstract int id();
    @Inject(method = "unpack", at = @At("HEAD"), cancellable = true, remap = false)
    private void reality$protect(ServerPlayer player, CallbackInfoReturnable<Object> callback) {
        if (JadeServerProtection.denyEntity(player, id())) callback.setReturnValue(null);
    }
}
