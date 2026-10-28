package com.reality.neoforge.client.peek;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.*;
/** Preserve Iris sampler slots as well as vanilla draw state. Render thread only. */
final class PeekIrisState implements AutoCloseable {
    private final PeekRenderState render=new PeekRenderState();
    private final int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
    private final int[] textures=new int[Math.min(32,GL11.glGetInteger(GL20.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS))];
    private final int[] samplers=new int[textures.length],shaderTextures=new int[12];
    private static final int[] TARGETS={GL11.GL_TEXTURE_1D,GL12.GL_TEXTURE_3D,GL30.GL_TEXTURE_2D_ARRAY,GL13.GL_TEXTURE_CUBE_MAP};
    private static final int[] BINDINGS={GL11.GL_TEXTURE_BINDING_1D,GL12.GL_TEXTURE_BINDING_3D,GL30.GL_TEXTURE_BINDING_2D_ARRAY,GL13.GL_TEXTURE_BINDING_CUBE_MAP};
    private final int[][] otherTextures=new int[textures.length][TARGETS.length];
    private final int program=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
    private final int[][] images=GL.getCapabilities().OpenGL42?new int[GL11.glGetInteger(GL42.GL_MAX_IMAGE_UNITS)][6]:new int[0][];
    private static final int[] IMAGE_FIELDS={GL42.GL_IMAGE_BINDING_NAME,GL42.GL_IMAGE_BINDING_LEVEL,GL42.GL_IMAGE_BINDING_LAYERED,GL42.GL_IMAGE_BINDING_LAYER,GL42.GL_IMAGE_BINDING_ACCESS,GL42.GL_IMAGE_BINDING_FORMAT};
    private final long[][] storage=GL.getCapabilities().OpenGL43?new long[GL11.glGetInteger(GL43.GL_MAX_SHADER_STORAGE_BUFFER_BINDINGS)][3]:new long[0][];
    private final int storageBuffer=GL.getCapabilities().OpenGL43?GL11.glGetInteger(GL43.GL_SHADER_STORAGE_BUFFER_BINDING):0;
    private final float fogStart=RenderSystem.getShaderFogStart(),fogEnd=RenderSystem.getShaderFogEnd();
    private final float[] fogColor=RenderSystem.getShaderFogColor().clone();
    private final com.mojang.blaze3d.shaders.FogShape fogShape=RenderSystem.getShaderFogShape();
    private final int vao=GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING),array=GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
    PeekIrisState(){
        for(int i=0;i<textures.length;i++){
            RenderSystem.activeTexture(GL13.GL_TEXTURE0+i);textures[i]=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);samplers[i]=GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            for(int j=0;j<TARGETS.length;j++)otherTextures[i][j]=GL11.glGetInteger(BINDINGS[j]);
        }
        for(int i=0;i<images.length;i++)for(int j=0;j<IMAGE_FIELDS.length;j++)images[i][j]=GL30.glGetIntegeri(IMAGE_FIELDS[j],i);
        for(int i=0;i<storage.length;i++){storage[i][0]=GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_BINDING,i);storage[i][1]=GL32.glGetInteger64i(GL43.GL_SHADER_STORAGE_BUFFER_START,i);storage[i][2]=GL32.glGetInteger64i(GL43.GL_SHADER_STORAGE_BUFFER_SIZE,i);}
        for(int i=0;i<shaderTextures.length;i++)shaderTextures[i]=RenderSystem.getShaderTexture(i);RenderSystem.activeTexture(active);
    }
    @Override public void close(){
        for(int i=0;i<textures.length;i++){
            RenderSystem.activeTexture(GL13.GL_TEXTURE0+i);RenderSystem.bindTexture(textures[i]);GL33.glBindSampler(i,samplers[i]);
            for(int j=0;j<TARGETS.length;j++)GL11.glBindTexture(TARGETS[j],otherTextures[i][j]);
        }
        for(int i=0;i<images.length;i++){var b=images[i];GL42.glBindImageTexture(i,b[0],b[1],b[2]!=0,b[3],b[4],b[5]);}
        for(int i=0;i<storage.length;i++){var b=storage[i];if(b[0]!=0&&b[2]>0)GL30.glBindBufferRange(GL43.GL_SHADER_STORAGE_BUFFER,i,(int)b[0],b[1],b[2]);else GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER,i,(int)b[0]);}
        if(storage.length>0)GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER,storageBuffer);
        for(int i=0;i<shaderTextures.length;i++)RenderSystem.setShaderTexture(i,shaderTextures[i]);
        RenderSystem.activeTexture(active);GL30.glBindVertexArray(vao);GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,array);render.close();
        RenderSystem.setShaderFogStart(fogStart);RenderSystem.setShaderFogEnd(fogEnd);RenderSystem.setShaderFogColor(fogColor[0],fogColor[1],fogColor[2],fogColor[3]);RenderSystem.setShaderFogShape(fogShape);
        com.mojang.blaze3d.platform.GlStateManager._glUseProgram(program);
    }
}
