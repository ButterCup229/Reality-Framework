package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.render.player.ClientPlayerViewRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Supplies only the outline draw color. The real scoreboard team is never changed. */
@Mixin(Entity.class)
public abstract class PlayerViewColorMixin {
    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void reality$playerViewColor(CallbackInfoReturnable<Integer> callback) {
        var entity = (Entity) (Object) this;
        if (!entity.level().isClientSide()) return;
        Integer color = ClientPlayerViewRenderer.colorOverride(entity);
        if (color != null) callback.setReturnValue(color);
    }
}
