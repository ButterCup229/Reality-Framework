package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.reality.neoforge.mixin.client.PeekSkyAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

/** The normal world's outline target is never drawn into or processed by a peek. */
final class PeekOutlines {
    private static PostChain effect;
    private static RenderTarget owner,mask;
    private static ByteBufferBuilder allocation;
    private static MultiBufferSource.BufferSource outlines;
    private static int width,height;
    private static boolean used;
    private static long composites;
    private static boolean qaRedMask;
    static void begin(RenderTarget target){
        used=false;
        boolean needed=PublishedPeek.players().values().stream().anyMatch(v->v.entries().stream().anyMatch(e->e.kind().equals("glow")&&e.enabled()));
        if(!needed)return;
        try(var state=new PeekRenderState()){
            if(effect==null||owner!=target){
                clear();var mc=Minecraft.getInstance();
                effect=new PostChain(mc.getTextureManager(),mc.getResourceManager(),target,ResourceLocation.withDefaultNamespace("shaders/post/entity_outline.json"));
                owner=target;allocation=new ByteBufferBuilder(16384);outlines=MultiBufferSource.immediate(allocation);
            }
            if(width!=target.width||height!=target.height){width=target.width;height=target.height;effect.resize(width,height);mask=effect.getTempTarget("final");}
            // Clear the entire mask. A moving aperture must not leave last frame's
            // silhouette outside the scissor for the blur to sample back inside.
            RenderSystem.disableScissor();mask.clear(Minecraft.ON_OSX);
        }catch(java.io.IOException failure){throw new IllegalStateException("Cannot prepare independent peek outline",failure);}
    }
    static MultiBufferSource buffers(MultiBufferSource.BufferSource body,Entity entity){
        if(mask==null||PeekIrisPipeline.shadowPass()||!Minecraft.getInstance().shouldEntityAppearGlowing(entity))return body;
        int rgb=entity.getTeamColor();used=true;
        return type->{
            var outline=type.isOutline()?java.util.Optional.of(type):type.outline();
            if(outline.isEmpty())return body.getBuffer(type);
            VertexConsumer ink=new Ink(outlines.getBuffer(outline.get()),0xff000000|rgb);
            return type.isOutline()?ink:VertexMultiConsumer.create(ink,body.getBuffer(type));
        };
    }
    /** Flush while the caller's camera matrices still apply to the buffered vertices. */
    static void flush(net.neoforged.neoforge.client.event.RenderLevelStageEvent event,org.joml.Matrix4f projection){
        if(!used)return;var mc=Minecraft.getInstance();var access=(PeekSkyAccess)mc.levelRenderer;var previous=mc.levelRenderer.entityTarget();
        var view=RenderSystem.getModelViewStack();var oldProjection=new org.joml.Matrix4f(RenderSystem.getProjectionMatrix());var sorting=RenderSystem.getVertexSorting();view.pushMatrix();
        try(var state=new PeekRenderState()){
            view.set(event.getModelViewMatrix());RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(projection,VertexSorting.DISTANCE_TO_ORIGIN);
            // Outline masks need vanilla unlit colour, not the pack's deferred entity material.
            // Flush only after the independent Iris pipeline has finished and restored the caller.
            RenderSystem.disableScissor();access.reality$outline(mask);outlines.endBatch();
            if(Boolean.getBoolean("reality.peekVisualAssetSmoke")&&!qaRedMask&&composites>=20)try(var pixels=net.minecraft.client.Screenshot.takeScreenshot(mask)){
                int red=0;for(int y=0;y<pixels.getHeight();y++)for(int x=0;x<pixels.getWidth();x++)if((pixels.getPixelRGBA(x,y)&0xffffff)==0x0000ff)red++;
                qaRedMask=red>20;pixels.writeToFile(mc.gameDirectory.toPath().resolve("screenshots/peek-assets-mask-raw.png"));
            }catch(java.io.IOException e){throw new IllegalStateException(e);}
        }finally{access.reality$outline(previous);view.popMatrix();RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(oldProjection,sorting);owner.bindWrite(true);}
    }
    static void finish(float partial){
        if(!used)return;
        try(var state=new PeekRenderState()){
            // Match LevelRenderer's entry state. BlendMode caches its last applied
            // mode; entering the native post chain with scene blending still enabled
            // otherwise premultiplies the edge a second time and darkens the outline.
            RenderSystem.disableScissor();RenderSystem.disableBlend();
            effect.process(partial);owner.bindWrite(true);RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(org.lwjgl.opengl.GL11.GL_SRC_ALPHA,org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA,org.lwjgl.opengl.GL11.GL_ZERO,org.lwjgl.opengl.GL11.GL_ONE);
            mask.blitToScreen(width,height,false);composites++;
        }
    }
    static void clear(){if(effect!=null)effect.close();if(allocation!=null)allocation.close();effect=null;owner=null;mask=null;allocation=null;outlines=null;used=false;width=height=0;}
    private record Ink(VertexConsumer delegate,int color) implements VertexConsumer {
        public VertexConsumer addVertex(float x,float y,float z){delegate.addVertex(x,y,z).setColor(color);return this;}
        public VertexConsumer setColor(int r,int g,int b,int a){return this;}
        public VertexConsumer setUv(float u,float v){delegate.setUv(u,v);return this;}
        public VertexConsumer setUv1(int u,int v){return this;}
        public VertexConsumer setUv2(int u,int v){return this;}
        public VertexConsumer setNormal(float x,float y,float z){return this;}
    }
    private PeekOutlines(){}
}
