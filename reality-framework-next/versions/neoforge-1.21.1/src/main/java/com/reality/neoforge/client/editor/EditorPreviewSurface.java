package com.reality.neoforge.client.editor;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.joml.Matrix4f;
import org.lwjgl.opengl.*;
import java.util.Base64;
import java.util.function.Consumer;

/** Private off-screen target; does not replace the screen, world or resource pack. */
final class EditorPreviewSurface {
    static final int WIDTH=400,HEIGHT=320;
    private static TextureTarget target;
    static String snapshot(Consumer<GuiGraphics> render){
        RenderSystem.assertOnRenderThread();var mc=Minecraft.getInstance();
        var projection=new Matrix4f(RenderSystem.getProjectionMatrix());var sorting=RenderSystem.getVertexSorting();var view=RenderSystem.getModelViewStack();
        int draw=GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING),read=GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING),texture=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int[] viewport=new int[4];GL11.glGetIntegerv(GL11.GL_VIEWPORT,viewport);view.pushMatrix();var state=new EditorPreviewGlState();
        try(var allocator=new ByteBufferBuilder(262144)){
            if(target==null)target=new TextureTarget(WIDTH,HEIGHT,true,Minecraft.ON_OSX);
            target.setClearColor(0,0,0,0);target.clear(Minecraft.ON_OSX);target.bindWrite(true);
            view.identity();RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0,WIDTH,HEIGHT,0,-1000,1000),VertexSorting.ORTHOGRAPHIC_Z);
            RenderSystem.setShaderColor(1,1,1,1);RenderSystem.enableDepthTest();Lighting.setupFor3DItems();
            var gui=new GuiGraphics(mc,net.minecraft.client.renderer.MultiBufferSource.immediate(allocator));render.accept(gui);gui.flush();
            try(var pixels=new NativeImage(WIDTH,HEIGHT,false)){RenderSystem.bindTexture(target.getColorTextureId());pixels.downloadTexture(0,false);pixels.flipY();return "data:image/png;base64,"+Base64.getEncoder().encodeToString(pixels.asByteArray());}
        }catch(java.io.IOException e){throw new IllegalStateException("预览编码失败",e);}
        finally{view.popMatrix();RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(projection,sorting);GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,draw);GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,read);RenderSystem.viewport(viewport[0],viewport[1],viewport[2],viewport[3]);RenderSystem.bindTexture(texture);Lighting.setupFor3DItems();state.close();}
    }
    static void clear(){if(target!=null){target.destroyBuffers();target=null;}}
}
