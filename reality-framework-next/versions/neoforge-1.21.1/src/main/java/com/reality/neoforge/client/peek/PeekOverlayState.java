package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.*;

/** State touched by Reality's native pane compositor, not by an Iris scene.
 * The nested secondary scene retains its full PeekIrisState isolation. Copying all
 * image/SSBO/array/cube slots a second time around this two-sampler draw is unnecessary. */
final class PeekOverlayState implements AutoCloseable {
    private final PeekRenderState render=new PeekRenderState();
    private final int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
    private final int program=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
    private final int vao=GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
    private final int array=GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
    private final int[] textures=new int[2],samplers=new int[2];
    PeekOverlayState(){
        for(int i=0;i<2;i++){
            RenderSystem.activeTexture(GL13.GL_TEXTURE0+i*2);
            textures[i]=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            samplers[i]=GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
        }
        RenderSystem.activeTexture(active);
    }
    @Override public void close(){
        for(int i=0;i<2;i++){
            RenderSystem.activeTexture(GL13.GL_TEXTURE0+i*2);
            RenderSystem.bindTexture(textures[i]);GL33.glBindSampler(i*2,samplers[i]);
        }
        RenderSystem.activeTexture(active);GL30.glBindVertexArray(vao);GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,array);
        render.close();com.mojang.blaze3d.platform.GlStateManager._glUseProgram(program);
    }
}
