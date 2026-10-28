package com.reality.neoforge.client.render.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/** A chest/skull/shield appearance needs the target item's custom renderer, not the carrier's.
 * The proxy is a visual stack only; no use/capability or inventory data is borrowed from it. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class BlueprintItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static long renders;
    private BlueprintItemRenderer(){super(Minecraft.getInstance().getBlockEntityRenderDispatcher(),Minecraft.getInstance().getEntityModels());}
    @SubscribeEvent public static void register(RegisterClientExtensionsEvent event){
        event.registerItem(new IClientItemExtensions(){
            private BlueprintItemRenderer renderer;
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer(){if(renderer==null)renderer=new BlueprintItemRenderer();return renderer;}
        },RealityMod.CRAFTED_ITEM.get());
    }
    public static long renders(){return renders;}
    @Override public void renderByItem(ItemStack source,ItemDisplayContext context,PoseStack poses,MultiBufferSource buffers,int light,int overlay){
        var resolved=ClientBlueprintView.resolve(source).orElse(null);if(resolved==null)return;
        var id=ResourceLocation.tryParse(resolved.appearance());if(id==null||!BuiltInRegistries.ITEM.containsKey(id))return;
        var item=BuiltInRegistries.ITEM.get(id);if(item instanceof BlueprintItem)return;
        var proxy=new ItemStack(item);var mc=Minecraft.getInstance();
        // ItemRenderer already applied the selected appearance's transform to poses.
        // Delegate only the custom draw, not renderStatic (which would transform a second time).
        IClientItemExtensions.of(item).getCustomRenderer().renderByItem(proxy,context,poses,buffers,light,overlay);
        renders++;
    }
}
