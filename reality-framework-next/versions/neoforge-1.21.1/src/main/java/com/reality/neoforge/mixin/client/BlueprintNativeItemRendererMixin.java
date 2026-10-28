package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.reality.neoforge.client.render.item.BlueprintVisualProjection;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ItemRenderer.class)
public abstract class BlueprintNativeItemRendererMixin {
    @WrapMethod(method="getModel")
    private BakedModel reality$model(ItemStack stack,Level level,LivingEntity entity,int seed,Operation<BakedModel> original){
        var form=BlueprintVisualProjection.context()==ItemDisplayContext.GROUND?com.reality.core.creator.content.ItemBlueprint.Form.GROUND:com.reality.core.creator.content.ItemBlueprint.Form.HELD;
        var ref=com.reality.neoforge.client.render.item.ClientBlueprintView.resolve(stack,form)
                .map(r->BlueprintVisualProjection.asset(r,BlueprintVisualProjection.context())).orElse(null);
        var custom=com.reality.neoforge.client.resource.ClientPublishedItemAssets.model(ref);
        if(custom!=null)return custom;
        var visual=BlueprintVisualProjection.project(stack,BlueprintVisualProjection.context());
        var target=visual==stack?original.call(stack,level,entity,seed):BlueprintVisualProjection.modelProperties(stack,visual,()->original.call(visual,level,entity,seed));
        return com.reality.neoforge.client.render.block.PublishedBlockTextures.itemModel(target,ref);
    }
    @WrapMethod(method="renderStatic(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/level/Level;III)V")
    private void reality$context(LivingEntity entity,ItemStack stack,ItemDisplayContext context,boolean left,PoseStack poses,MultiBufferSource buffers,Level level,int light,int overlay,int seed,Operation<Void> original){
        BlueprintVisualProjection.scoped(context,()->original.call(entity,stack,context,left,poses,buffers,level,light,overlay,seed));
    }
    @WrapMethod(method="render")
    private void reality$render(ItemStack stack,ItemDisplayContext context,boolean left,PoseStack poses,MultiBufferSource buffers,int light,int overlay,BakedModel model,Operation<Void> original){
        var proxy=BlueprintVisualProjection.project(stack,context);
        var form=context==ItemDisplayContext.GROUND?com.reality.core.creator.content.ItemBlueprint.Form.GROUND:com.reality.core.creator.content.ItemBlueprint.Form.HELD;
        var ref=com.reality.neoforge.client.render.item.ClientBlueprintView.resolve(stack,form)
                .map(r->BlueprintVisualProjection.asset(r,context)).orElse(null);
        var custom=com.reality.neoforge.client.resource.ClientPublishedItemAssets.model(ref);
        // Native trident/spyglass handling may replace the supplied model. A generated texture
        // uses the actual plain blueprint item, not the fallback appearance's special renderer.
        if(custom!=null){proxy=stack;model=custom;}
        else model=com.reality.neoforge.client.render.block.PublishedBlockTextures.itemModel(model,ref);
        // getModel has already resolved the native target with the caller's actual entity/seed.
        String block=proxy.getItem() instanceof BlockItem b?net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b.getBlock()).toString():"";
        try(var texture=com.reality.neoforge.client.render.block.NativeBlockTextureScope.push(block,ref)){
            original.call(proxy,context,left,poses,buffers,light,overlay,model);
        }
        if(custom instanceof com.reality.neoforge.client.resource.PublishedMeshBakedModel mesh)
            com.reality.neoforge.client.peek.PublishedMeshPeek.item(stack,context,left,poses,buffers,mesh,light,overlay);
        if(proxy!=stack||custom!=null)BlueprintVisualProjection.rendered(model.isCustomRenderer());
    }
}
