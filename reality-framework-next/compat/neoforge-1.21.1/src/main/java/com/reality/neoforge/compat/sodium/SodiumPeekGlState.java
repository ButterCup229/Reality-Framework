package com.reality.neoforge.compat.sodium;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.*;

/** Restore native bindings as well as RenderSystem's cached state after optional terrain work. */
final class SodiumPeekGlState implements AutoCloseable {
    private final int draw=GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING), read=GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
    private final int program=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM), vao=GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING), array=GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
    private final int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE), depthFunc=GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
    private final int src=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), dst=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB), srcA=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), dstA=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
    private final int[] viewport=new int[4],clip=new int[4],textures=new int[3],samplers=new int[3],shaderTextures=new int[3];
    private final boolean depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST),blend=GL11.glIsEnabled(GL11.GL_BLEND),cull=GL11.glIsEnabled(GL11.GL_CULL_FACE),scissor=GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),write=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
    private final java.nio.ByteBuffer mask=org.lwjgl.BufferUtils.createByteBuffer(4);
    private final float fogStart=RenderSystem.getShaderFogStart(),fogEnd=RenderSystem.getShaderFogEnd();
    private final net.minecraft.client.renderer.ShaderInstance shader=RenderSystem.getShader();
    SodiumPeekGlState() {
        GL11.glGetIntegerv(GL11.GL_VIEWPORT,viewport);GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX,clip);GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK,mask);
        for(int i=0;i<3;i++){GlStateManager._activeTexture(GL13.GL_TEXTURE0+i);textures[i]=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);samplers[i]=GL30.glGetIntegeri(GL33.GL_SAMPLER_BINDING,i);shaderTextures[i]=RenderSystem.getShaderTexture(i);}
        GlStateManager._activeTexture(active);
    }
    @Override public void close() {
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,draw);GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,read);RenderSystem.viewport(viewport[0],viewport[1],viewport[2],viewport[3]);
        if(scissor)RenderSystem.enableScissor(clip[0],clip[1],clip[2],clip[3]);else RenderSystem.disableScissor();
        RenderSystem.colorMask(mask.get(0)!=0,mask.get(1)!=0,mask.get(2)!=0,mask.get(3)!=0);
        RenderSystem.depthMask(write);RenderSystem.depthFunc(depthFunc);RenderSystem.blendFuncSeparate(src,dst,srcA,dstA);
        if(depth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();if(blend)RenderSystem.enableBlend();else RenderSystem.disableBlend();if(cull)RenderSystem.enableCull();else RenderSystem.disableCull();
        RenderSystem.setShaderFogStart(fogStart);RenderSystem.setShaderFogEnd(fogEnd);RenderSystem.setShader(()->shader);
        for(int i=0;i<3;i++){RenderSystem.setShaderTexture(i,shaderTextures[i]);GlStateManager._activeTexture(GL13.GL_TEXTURE0+i);GlStateManager._bindTexture(textures[i]);GL33.glBindSampler(i,samplers[i]);}
        GlStateManager._activeTexture(active);GlStateManager._glUseProgram(program);GlStateManager._glBindVertexArray(vao);GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER,array);
    }
}
