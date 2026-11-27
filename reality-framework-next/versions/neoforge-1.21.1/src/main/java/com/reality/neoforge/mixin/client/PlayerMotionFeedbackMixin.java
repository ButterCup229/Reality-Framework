package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.render.player.ClientPlayerViewRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
abstract class PlayerMotionFeedbackMixin {
    @Inject(method={"spawnSprintParticle","doWaterSplashEffect"},at=@At("HEAD"),cancellable=true)
    private void reality$motionParticles(CallbackInfo info){
        if((Object)this instanceof Player player&&player.level().isClientSide&&ClientPlayerViewRenderer.hiddenFeedback(player))info.cancel();
    }
}
