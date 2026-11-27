package com.reality.neoforge.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.reality.neoforge.client.render.player.ClientPlayerViewRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
abstract class PlayerVisibilityMixin {
    /** Suppress the entire draw, including armor, held items, name, fire and shadow. */
    @Inject(method="render",at=@At("HEAD"),cancellable=true)
    private void reality$hideObservedPlayer(Entity target,double x,double y,double z,float yaw,float partialTick,
                                            PoseStack pose,MultiBufferSource buffers,int light,CallbackInfo ci){
        if(target instanceof Player&&ClientPlayerViewRenderer.hidden(target))ci.cancel();
    }
}
