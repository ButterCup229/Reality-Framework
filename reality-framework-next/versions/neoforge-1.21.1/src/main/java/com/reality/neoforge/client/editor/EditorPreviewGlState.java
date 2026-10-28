package com.reality.neoforge.client.editor;

import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.*;

/** Restore state shared with the game, including when a third-party renderer throws. */
final class EditorPreviewGlState implements AutoCloseable {
    private final boolean depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST),blend=GL11.glIsEnabled(GL11.GL_BLEND),cull=GL11.glIsEnabled(GL11.GL_CULL_FACE),scissor=GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
    private final boolean depthWrite=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
    private final int depthFunction=GL11.glGetInteger(GL11.GL_DEPTH_FUNC),srcRgb=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),dstRgb=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),srcAlpha=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),dstAlpha=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
    private final int[] box=new int[4];
    private final float[] color=RenderSystem.getShaderColor().clone();
    EditorPreviewGlState(){GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX,box);RenderSystem.disableScissor();}
    @Override public void close(){
        if(depth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();
        if(blend)RenderSystem.enableBlend();else RenderSystem.disableBlend();
        if(cull)RenderSystem.enableCull();else RenderSystem.disableCull();
        RenderSystem.depthMask(depthWrite);RenderSystem.depthFunc(depthFunction);RenderSystem.blendFuncSeparate(srcRgb,dstRgb,srcAlpha,dstAlpha);
        if(scissor)RenderSystem.enableScissor(box[0],box[1],box[2],box[3]);else RenderSystem.disableScissor();
        RenderSystem.setShaderColor(color[0],color[1],color[2],color[3]);
    }
}
