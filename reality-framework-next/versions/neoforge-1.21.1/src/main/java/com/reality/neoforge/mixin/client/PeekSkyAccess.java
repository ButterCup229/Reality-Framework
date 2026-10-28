package com.reality.neoforge.mixin.client;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(LevelRenderer.class)
public interface PeekSkyAccess {
    @Invoker("renderSky") void reality$sky(Matrix4f view,Matrix4f projection,float partial,Camera camera,boolean foggy,Runnable fog);
    @Invoker("renderSnowAndRain") void reality$weather(net.minecraft.client.renderer.LightTexture light,float partial,double x,double y,double z);
    @org.spongepowered.asm.mixin.gen.Accessor("entityTarget") void reality$outline(com.mojang.blaze3d.pipeline.RenderTarget target);
}
