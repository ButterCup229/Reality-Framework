package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.render.block.ClientLightScheduler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reset once before packet tasks, catch-up ticks and rendering share this frame.
 * RenderFrameEvent.Pre is too late: Minecraft has already run its game ticks. */
@Mixin(Minecraft.class)
public abstract class ClientLightFrameMixin {
    @Inject(method = "runTick", at = @At("HEAD"))
    private void reality$beginLightFrame(boolean renderLevel, CallbackInfo ci) {
        ClientLightScheduler.beginFrame();
    }
}
