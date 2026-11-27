package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.media.WorldColorFilter;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class WorldColorFilterMixin {
    // Inside the rendered-world branch, after the vanilla post chain and before the HUD.
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;bindWrite(Z)V", ordinal = 0, shift = At.Shift.AFTER))
    private void reality$gradeWorld(DeltaTracker delta, boolean renderLevel, CallbackInfo ci) {
        WorldColorFilter.render(delta.getGameTimeDeltaTicks());
    }

    @Inject(method = {"reloadShaders", "close"}, at = @At("HEAD"))
    private void reality$releaseFilter(CallbackInfo ci) {
        WorldColorFilter.clear();
    }
}
