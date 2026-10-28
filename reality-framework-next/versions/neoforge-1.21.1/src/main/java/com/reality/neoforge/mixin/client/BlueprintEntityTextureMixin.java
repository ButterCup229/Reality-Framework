package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.render.entity.ClientEntityTextureOverride;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Only the base body's native render-type texture changes. Equipment, villager clothing,
 * eyes and other RenderLayers continue asking their own native renderer for their texture. */
@Mixin(LivingEntityRenderer.class)
public abstract class BlueprintEntityTextureMixin {
    @ModifyVariable(method="getRenderType",at=@At("STORE"),ordinal=0)
    private ResourceLocation reality$bodyTexture(ResourceLocation vanilla,LivingEntity entity,
                                                 boolean visible,boolean translucent,boolean glowing){
        return ClientEntityTextureOverride.texture(entity,vanilla);
    }
}
