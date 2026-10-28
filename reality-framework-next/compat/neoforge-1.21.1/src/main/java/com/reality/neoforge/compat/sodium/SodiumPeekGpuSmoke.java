package com.reality.neoforge.compat.sodium;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.reality.neoforge.RealityMod;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.*;

/** One disposable native GPU scene; no main-world RenderSection/region/buffer is reused.
 * Dev-only, excluded from the JAR. Reflection calls the installed Sodium implementation.
 */
final class SodiumPeekGpuSmoke implements AutoCloseable {
    private final BlockPos origin;
    private final Object device;
    private Object regions, renderer, region, section, renderList, iterable;
    private TextureTarget target;
    private int uploads, draws;
    private final Map<String,int[]> images = new HashMap<>();
    private static Class<?> cls(String suffix) throws ClassNotFoundException {
        return Class.forName("net.caffeinemc.mods.sodium.client."+suffix);
    }
    SodiumPeekGpuSmoke(BlockPos origin) throws Exception {
        this.origin = origin;
        device = cls("gl.device.RenderDevice").getField("INSTANCE").get(null);
        try (var state = new State()) {
            managed(true);
            try (var commands = commands()) {
                regions = cls("render.chunk.region.RenderRegionManager").getConstructor(cls("gl.device.CommandList")).newInstance(commands);
                region = regions.getClass().getMethod("createForChunk",int.class,int.class,int.class)
                        .invoke(regions,origin.getX()>>4,origin.getY()>>4,origin.getZ()>>4);
                section = cls("render.chunk.RenderSection").getConstructor(region.getClass(),int.class,int.class,int.class)
                        .newInstance(region,origin.getX()>>4,origin.getY()>>4,origin.getZ()>>4);
                region.getClass().getMethod("addSection",section.getClass()).invoke(region,section);
                var format = cls("render.chunk.vertex.format.ChunkMeshFormats").getField("COMPACT").get(null);
                renderer = cls("render.chunk.DefaultChunkRenderer")
                        .getConstructor(cls("gl.device.RenderDevice"),cls("render.chunk.vertex.format.ChunkVertexType")).newInstance(device,format);
                renderList = region.getClass().getMethod("getRenderList").invoke(region);
                var iface = cls("render.chunk.lists.ChunkRenderListIterable");
                iterable = Proxy.newProxyInstance(iface.getClassLoader(),new Class<?>[]{iface},(proxy,method,args)->{
                    if (method.getName().equals("iterator")) return List.of(renderList).iterator();
                    throw new UnsupportedOperationException(method.toString());
                });
                target = new TextureTarget(128,128,true,Minecraft.ON_OSX);
            } catch (Exception failure) {
                try { release(); } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            } finally { managed(false); }
        }
    }
    Object section() { return section; }
    void draw(String name,Object output) throws Exception {
        try (var state = new State()) {
            int[] before = pixels(Minecraft.getInstance().getMainRenderTarget());
            managed(true);
            try (var commands = commands()) {
                Object info = output.getClass().getField("info").get(output);
                section.getClass().getMethod("setInfo",info.getClass()).invoke(section,info);
                regions.getClass().getMethod("uploadResults",cls("gl.device.CommandList"),Collection.class).invoke(regions,commands,List.of(output));
                uploads++;
                renderList.getClass().getMethod("reset",int.class,boolean.class).invoke(renderList,uploads,true);
                renderList.getClass().getMethod("add",int.class,int.class).invoke(renderList,
                        section.getClass().getMethod("getSectionIndex").invoke(section),info.getClass().getField("flags").get(info));
                region.getClass().getMethod("clearAllCachedBatches").invoke(region);
                RenderSystem.disableScissor(); RenderSystem.colorMask(true,true,true,true);
                RenderSystem.depthMask(true); RenderSystem.enableDepthTest(); RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.disableBlend(); RenderSystem.enableCull();
                target.setClearColor(0,0,0,1); target.clear(Minecraft.ON_OSX); target.bindWrite(true);
                RenderSystem.setShaderTexture(0,TextureAtlas.LOCATION_BLOCKS);
                Minecraft.getInstance().gameRenderer.lightTexture().turnOnLightLayer();
                RenderSystem.setShaderFogStart(1000); RenderSystem.setShaderFogEnd(2000);
                var matrices = cls("render.chunk.ChunkRenderMatrices").getConstructor(Matrix4fc.class,Matrix4fc.class)
                        .newInstance(new Matrix4f().perspective((float)Math.toRadians(60),1,.1f,256),new Matrix4f().lookAlong(0,0,1,0,1,0));
                var camera = cls("render.viewport.CameraTransform").getConstructor(double.class,double.class,double.class)
                        .newInstance(origin.getX()+8d,origin.getY()+8d,origin.getZ()-24d);
                var passes = (Object[])cls("render.chunk.terrain.DefaultTerrainRenderPasses").getField("ALL").get(null);
                var render = renderer.getClass().getMethod("render",matrices.getClass(),cls("gl.device.CommandList"),
                        cls("render.chunk.lists.ChunkRenderListIterable"),cls("render.chunk.terrain.TerrainRenderPass"),camera.getClass(),boolean.class);
                for (var pass:passes) render.invoke(renderer,matrices,commands,iterable,pass,camera,true); draws++;
                cls("gl.device.CommandList").getMethod("flush").invoke(commands);
                int[] first = pixels(target);
                target.clear(Minecraft.ON_OSX); target.bindWrite(true);
                // Second draw reuses the same uploaded native geometry without a build/upload.
                for (var pass:passes) render.invoke(renderer,matrices,commands,iterable,pass,camera,true); draws++;
                cls("gl.device.CommandList").getMethod("flush").invoke(commands);
                int[] second = pixels(target);
                require(Arrays.equals(first,second),"cached native draw differs");
                require(Arrays.stream(first).anyMatch(p -> (p & 0xffffff) != 0),"empty framebuffer");
                images.put(name,first);
                var dir = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots"); Files.createDirectories(dir);
                try (var image = Screenshot.takeScreenshot(target)) { image.writeToFile(dir.resolve("sodium-peek-"+name+".png")); }
                require(GL11.glGetError()==GL11.GL_NO_ERROR,"OpenGL error in independent draw");
            } finally { managed(false); }
            require(Arrays.equals(before,pixels(Minecraft.getInstance().getMainRenderTarget())),"independent rendering modified main framebuffer");
        }
    }
    void verify() {
        require(images.keySet().containsAll(Set.of("stone","diamond","glass","water")),"missing native image");
        require(!Arrays.equals(images.get("stone"),images.get("diamond")),"different views produced identical pixels");
        require(!Arrays.equals(images.get("glass"),images.get("water")),"transparent and fluid pixels are identical");
        RealityMod.LOGGER.info("SODIUM_PEEK_GPU_PASS images=4 uploads={} draws={} cached_draws=4 main_framebuffer_unchanged=true",uploads,draws);
    }
    private static int[] pixels(com.mojang.blaze3d.pipeline.RenderTarget target) {
        try (var image = Screenshot.takeScreenshot(target)) {
            int[] pixels = new int[image.getWidth()*image.getHeight()];
            for(int y=0,i=0;y<image.getHeight();y++) for(int x=0;x<image.getWidth();x++) pixels[i++]=image.getPixelRGBA(x,y);
            return pixels;
        }
    }
    private void managed(boolean enter) throws Exception { cls("gl.device.RenderDevice").getMethod(enter?"enterManagedCode":"exitManagedCode").invoke(null); }
    private AutoCloseable commands() throws Exception { return (AutoCloseable)cls("gl.device.RenderDevice").getMethod("createCommandList").invoke(device); }
    private void release() throws Exception {
        try (var commands = commands()) {
            if (renderer != null) { renderer.getClass().getMethod("delete",cls("gl.device.CommandList")).invoke(renderer,commands); renderer=null; }
            if (regions != null) { regions.getClass().getMethod("delete",cls("gl.device.CommandList")).invoke(regions,commands); regions=null; }
        } finally { if(target!=null){target.destroyBuffers();target=null;} }
    }
    @Override public void close() throws Exception {
        try (var state = new State()) { managed(true); try {release();} finally {managed(false);} }
    }
    private static void require(boolean value,String message) { if(!value)throw new AssertionError(message); }

    /** Includes native program/VAO and texture bindings which are not covered by setShader alone. */
    private static final class State implements AutoCloseable {
        private final int draw=GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING), read=GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        private final int program=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM), vao=GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING), array=GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        private final int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE), depthFunc=GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        private final int src=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), dst=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB), srcA=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), dstA=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        private final int[] viewport=new int[4],clip=new int[4],textures=new int[3],samplers=new int[3],shaderTextures=new int[3];
        private final boolean depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST),blend=GL11.glIsEnabled(GL11.GL_BLEND),cull=GL11.glIsEnabled(GL11.GL_CULL_FACE),scissor=GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),write=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        private final java.nio.ByteBuffer mask=org.lwjgl.BufferUtils.createByteBuffer(4);
        private final float fogStart=RenderSystem.getShaderFogStart(),fogEnd=RenderSystem.getShaderFogEnd();
        private final net.minecraft.client.renderer.ShaderInstance shader=RenderSystem.getShader();
        State() {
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
}
