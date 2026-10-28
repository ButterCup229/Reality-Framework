package com.reality.neoforge.compat.mixin;

import com.reality.neoforge.compat.jade.JadeServerProtection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "snownee.jade.impl.BlockAccessorImpl$SyncData", remap = false)
public abstract class JadeBlockRequestMixin {
    @Shadow public abstract BlockHitResult hit();
    @Inject(method = "unpack", at = @At("HEAD"), cancellable = true, remap = false)
    private void reality$protect(ServerPlayer player, CallbackInfoReturnable<Object> callback) {
        if (JadeServerProtection.denyBlock(player, hit().getBlockPos())) callback.setReturnValue(null);
    }
}
