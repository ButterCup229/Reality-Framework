package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.*;

/** Restore the caller even if a pane model or its buffer flush throws. Render thread only. */
final class PeekRenderState implements AutoCloseable {
    private final ShaderInstance shader=RenderSystem.getShader();
    private final int tex0=RenderSystem.getShaderTexture(0),tex2=RenderSystem.getShaderTexture(2);
    private final int draw=GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING),read=GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
    private final int depthFunction=GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
    private final int srcRgb=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),dstRgb=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
    private final int srcAlpha=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),dstAlpha=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
    private final boolean blend=GL11.glIsEnabled(GL11.GL_BLEND),depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST),cull=GL11.glIsEnabled(GL11.GL_CULL_FACE);
    private final boolean write=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),scissor=GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
    private final int[] viewport=new int[4],clip=new int[4];
    private final float[] color=RenderSystem.getShaderColor().clone();
    PeekRenderState(){GL11.glGetIntegerv(GL11.GL_VIEWPORT,viewport);GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX,clip);}
    @Override public void close(){
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,draw);GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,read);
        RenderSystem.viewport(viewport[0],viewport[1],viewport[2],viewport[3]);
        if(scissor)RenderSystem.enableScissor(clip[0],clip[1],clip[2],clip[3]);else RenderSystem.disableScissor();
        RenderSystem.depthMask(write);RenderSystem.depthFunc(depthFunction);
        if(depth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();
        if(cull)RenderSystem.enableCull();else RenderSystem.disableCull();
        RenderSystem.blendFuncSeparate(srcRgb,dstRgb,srcAlpha,dstAlpha);
        if(blend)RenderSystem.enableBlend();else RenderSystem.disableBlend();
        RenderSystem.setShaderTexture(0,tex0);RenderSystem.setShaderTexture(2,tex2);
        RenderSystem.setShaderColor(color[0],color[1],color[2],color[3]);RenderSystem.setShader(()->shader);
    }
}
