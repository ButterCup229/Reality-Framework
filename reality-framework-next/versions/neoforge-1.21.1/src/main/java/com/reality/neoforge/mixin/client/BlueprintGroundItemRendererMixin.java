package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.reality.neoforge.client.render.item.BlueprintVisualProjection;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;

/** Set the form before getModel: ground bobbing/3D stacking must also use the target model. */
@Mixin(ItemEntityRenderer.class)
public abstract class BlueprintGroundItemRendererMixin {
    @WrapMethod(method="render(Lnet/minecraft/world/entity/item/ItemEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V")
    private void reality$ground(ItemEntity entity,float yaw,float partial,PoseStack poses,MultiBufferSource buffers,int light,Operation<Void> original){
        BlueprintVisualProjection.scoped(ItemDisplayContext.GROUND,()->original.call(entity,yaw,partial,poses,buffers,light));
    }
}
