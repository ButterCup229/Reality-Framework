package com.reality.neoforge.client.render.block;

import com.mojang.blaze3d.vertex.PoseStack;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import java.util.*;

/** Native entity-rendered block appearances (notably chests) have no baked terrain mesh.
 * Render a client-only visual proxy. It never receives inventories or runs a ticker/onLoad. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class BlueprintBlockEntityRenderer implements BlockEntityRenderer<BlueprintBlockEntity> {
    private static final Map<BlueprintBlockEntity,BlockEntity> PROXIES=new WeakHashMap<>();
    private static long renders;
    public BlueprintBlockEntityRenderer(BlockEntityRendererProvider.Context context){}
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event){event.registerBlockEntityRenderer(BlueprintBlocks.ENTITY.get(),BlueprintBlockEntityRenderer::new);}
    public static void clear(){PROXIES.clear();renders=0;}
    public static void forget(BlueprintBlockEntity block){PROXIES.remove(block);}
    public static long renders(){return renders;}
    @Override public net.minecraft.world.phys.AABB getRenderBoundingBox(BlueprintBlockEntity block){
        var base=new net.minecraft.world.phys.AABB(block.getBlockPos());var visual=ClientBlueprintBlocks.visual(block.getBlockPos());
        var model=visual==null?null:com.reality.neoforge.client.resource.ClientPublishedItemAssets.model(ClientBlueprintBlocks.texture(block.getBlockPos(),visual));
        return model instanceof com.reality.neoforge.client.resource.PublishedMeshBakedModel mesh?base.minmax(mesh.bounds().move(block.getBlockPos())):base;
    }
    @Override public void render(BlueprintBlockEntity block,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        var visual=ClientBlueprintBlocks.visual(block.getBlockPos());
        if(visual!=null){
            var model=com.reality.neoforge.client.resource.ClientPublishedItemAssets.model(ClientBlueprintBlocks.texture(block.getBlockPos(),visual));
            if(model instanceof com.reality.neoforge.client.resource.PublishedMeshBakedModel mesh&&(mesh.animated()||visual.getRenderShape()==RenderShape.ENTITYBLOCK_ANIMATED)){mesh.render(poses,buffers,light,overlay,false);PROXIES.remove(block);return;}
        }
        if(visual==null||visual.getRenderShape()!=RenderShape.ENTITYBLOCK_ANIMATED||!(visual.getBlock() instanceof EntityBlock factory)){PROXIES.remove(block);return;}
        var proxy=PROXIES.get(block);
        if(proxy==null||!proxy.getBlockState().equals(visual)){
            proxy=factory.newBlockEntity(block.getBlockPos(),visual);if(proxy==null)return;
            proxy.setLevel(block.getLevel());PROXIES.put(block,proxy);
        }
        var renderer=Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(proxy);
        if(renderer!=null)try(var texture=NativeBlockTextureScope.push(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(visual.getBlock()).toString(),ClientBlueprintBlocks.texture(block.getBlockPos(),visual))){renderer.render(proxy,partial,poses,buffers,light,overlay);renders++;}
    }
}
