package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.reality.neoforge.client.render.block.NativeBlockTextureScope;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.Material;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.*;
import java.util.function.Function;

@Mixin(Material.class)
public abstract class NativeBlockMaterialMixin {
    @Shadow public abstract ResourceLocation texture();
    @WrapMethod(method="buffer(Lnet/minecraft/client/renderer/MultiBufferSource;Ljava/util/function/Function;)Lcom/mojang/blaze3d/vertex/VertexConsumer;")
    private VertexConsumer reality$material(MultiBufferSource buffers,Function<ResourceLocation,RenderType> type,Operation<VertexConsumer> original){
        var sprite=NativeBlockTextureScope.sprite(texture());
        return sprite==null?original.call(buffers,type):sprite.wrap(buffers.getBuffer(type.apply(sprite.atlasLocation())));
    }
    @WrapMethod(method="buffer(Lnet/minecraft/client/renderer/MultiBufferSource;Ljava/util/function/Function;Z)Lcom/mojang/blaze3d/vertex/VertexConsumer;")
    private VertexConsumer reality$foil(MultiBufferSource buffers,Function<ResourceLocation,RenderType> type,boolean foil,Operation<VertexConsumer> original){
        var sprite=NativeBlockTextureScope.sprite(texture());
        return sprite==null?original.call(buffers,type,foil):sprite.wrap(ItemRenderer.getFoilBufferDirect(buffers,type.apply(sprite.atlasLocation()),true,foil));
    }
}
