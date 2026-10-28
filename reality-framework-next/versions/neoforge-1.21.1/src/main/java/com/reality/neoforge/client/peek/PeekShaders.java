package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.reality.neoforge.RealityMod;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import java.io.IOException;

@EventBusSubscriber(modid = RealityMod.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class PeekShaders {
    static ShaderInstance scene, window;
    public static ShaderInstance timepiece,mesh;
    @SubscribeEvent public static void register(RegisterShadersEvent event) throws IOException {
        PeekRenderer.clear();
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath("reality", "peek_scene"), PeekVertexFormats.BLOCK), s -> scene = s);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath("reality", "peek_window"), DefaultVertexFormat.POSITION_TEX), s -> window = s);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath("reality", "peek_timepiece"), DefaultVertexFormat.NEW_ENTITY), s -> timepiece = s);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath("reality", "peek_mesh"), DefaultVertexFormat.NEW_ENTITY), s -> mesh = s);
    }
}
