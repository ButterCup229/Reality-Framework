package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.render.entity.ClientEntityVisualManager;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Overrides the rendering query only; never touches synchronized glowing flags. */
@Mixin(Minecraft.class)
public abstract class EntityGlowMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void reality$glow(Entity entity, CallbackInfoReturnable<Boolean> callback) {
        if (entity instanceof net.minecraft.world.entity.player.Player) {
            Boolean playerGlow = com.reality.neoforge.client.render.player.ClientPlayerViewRenderer.glowOverride(entity);
            if (playerGlow != null) callback.setReturnValue(playerGlow);
            return;
        }
        Boolean glow = ClientEntityVisualManager.getInstance().glowOverride(entity);
        if (glow != null) callback.setReturnValue(glow);
    }
}
