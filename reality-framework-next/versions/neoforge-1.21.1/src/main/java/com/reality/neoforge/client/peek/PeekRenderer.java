package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.reality.neoforge.RealityMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

/** Independent, non-recursive render-to-texture peek. Does not call renderLevel or replace its caches. */
@EventBusSubscriber(modid = RealityMod.MOD_ID, value = Dist.CLIENT)
public final class PeekRenderer {
    private static TextureTarget target;
    private static boolean timepieceFrameReady;
    private static RenderLevelStageEvent timepieceFrame;
    static PeekViewVolume.PixelRect timepieceRect;
    public static boolean prepareTimepiece(PeekViewVolume.PixelRect rect) {
        if(timepieceFrame==null || rect.empty() || !PeekSession.timepieceVisible())return false;
        if(timepieceFrameReady&&rect.equals(timepieceRect))return true;
        timepieceFrameReady=false;
        timepieceRect=rect;
        renderScene(timepieceFrame);
        return timepieceFrameReady;
    }
    public static int timepieceTexture() {
        return timepieceFrameReady && target != null && PeekSession.timepieceVisible() ? target.getColorTextureId() : -1;
    }
    static boolean modelSurface(){return PublishedPeek.active()&&!PublishedPeek.watch();}
    static boolean prepareSurface(PeekViewVolume.PixelRect rect){
        if(timepieceFrame==null||rect.empty()||!modelSurface()||!PeekSession.visible())return false;
        if(timepieceFrameReady&&rect.equals(timepieceRect))return true;
        timepieceFrameReady=false;
        timepieceRect=rect;renderScene(timepieceFrame);return timepieceFrameReady;
    }
    static int surfaceTexture(){return timepieceFrameReady&&target!=null&&modelSurface()&&PeekSession.visible()?target.getColorTextureId():-1;}
    private static VertexBuffer windowBuffer;
    private static double pixelFraction, cpuMillis;
    private static final PeekWarmup warmup=new PeekWarmup();
    private static long warmVisits;
    private static double warmMillis;
    private static final PeekOcclusion occlusion=new PeekOcclusion();
    private static long occlusionEpoch, nextReport, renderedFrames, hiddenFrames;
    private static boolean occluded;
    private static final Matrix4f queryView=new Matrix4f(),queryProjection=new Matrix4f();
    private static Vec3 queryEye=Vec3.ZERO;
    private static int queryWidth,queryHeight;
    private static final PeekTerrain terrain = new PeekTerrain();
    public static void invalidate() { warmup.reset();warmVisits=0;warmMillis=0;terrain.close(); PeekEntities.clear(); PeekBlockEntities.clear(); occlusion.close(); occlusionEpoch++; renderedFrames=0;hiddenFrames=0;nextReport=0; }
    public static boolean tracksTerrain(){return PeekSession.enabled||terrain.hasCachedSections();}
    static void buildingViewChanged(){terrain.reselect();}
    public static void sectionDirty(int x,int y,int z) { if(tracksTerrain())terrain.dirty(x,y,z); }
    public static String status() { return terrain.status()+String.format(java.util.Locale.ROOT,
            " [peek-pane-v6] 窗口像素区域 %.1f%%；窥视 CPU 提交均值 %.2f ms（不含 GPU 完成时间）；遮挡跳过 %d 帧。",pixelFraction*100,cpuMillis,hiddenFrames)+String.format(java.util.Locale.ROOT," 预热执行 %d 次；最近 %.2f ms。",warmVisits,warmMillis); }
    public static void clear() {
        PeekIrisPipeline.close();
        PeekHandOverlay.clear();
        PeekOutlines.clear();
        PublishedMeshPeek.clear();
        timepieceFrameReady=false;
        timepieceFrame=null; timepieceRect=null;
        warmup.reset();warmVisits=0;warmMillis=0;terrain.close();occlusion.close();occluded=false;renderedFrames=0;hiddenFrames=0;nextReport=0;
        if(windowBuffer!=null){windowBuffer.close();windowBuffer=null;}
        pixelFraction=0;cpuMillis=0;
        if (target != null) { target.destroyBuffers(); target = null; }
        PeekEntities.clear();
        PeekBlockEntities.clear();
    }
    static void failed(RuntimeException failure){
        PeekSession.enabled=false;
        PublishedPeek.failSource();
        try{clear();}catch(RuntimeException cleanup){failure.addSuppressed(cleanup);}
        RealityMod.LOGGER.error("Peek preview disabled after render failure; real world is unchanged",failure);
        PeekSession.message("窥视渲染失败，已停止此来源；错误已记入日志。修正配置或重新取出装置后可重试。");
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if(PeekIrisPipeline.active())return;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        timepieceFrameReady=false; timepieceFrame=null;
        if (!PeekSession.visible() || PeekShaders.scene == null || PeekShaders.window == null) return;
        if (PeekSession.timepiece||modelSurface()) {
            // The hand's exact animated geometry is only known later in this same frame.
            timepieceFrame=new RenderLevelStageEvent(event.getStage(),event.getLevelRenderer(),null,
                    new Matrix4f(event.getModelViewMatrix()),new Matrix4f(event.getProjectionMatrix()),
                    event.getRenderTick(),event.getPartialTick(),event.getCamera(),event.getFrustum());
            if(modelSurface()&&PublishedPeek.surfaceBlock()!=null)PublishedMeshPeek.block(event);
            else PeekHandOverlay.render();
            return;
        }
        renderScene(event);
    }
    private static void renderScene(RenderLevelStageEvent event) {
        var camera = event.getCamera().getPosition();
        if (!PeekSession.hand && Math.abs(camera.subtract(PeekSession.center).dot(PeekSession.normal)) < .05) return;
        if (!PeekSession.hand && camera.distanceTo(PeekSession.center)>PeekSession.renderDistance())return;
        if (!PeekSession.hand && !modelSurface() && !event.getFrustum().isVisible(new AABB(PeekSession.center.subtract(2,2,2),PeekSession.center.add(2,2,2)))){
            prepareHidden(event,camera);return;
        }
        Vec3 n = PeekSession.hand ? Vec3.ZERO : PeekSession.normal;
        if (!PeekSession.hand && camera.subtract(PeekSession.center).dot(n) > 0) n = n.scale(-1);
        var projection = PeekSession.hand ? event.getProjectionMatrix() : PeekProjection.clip(
                event.getProjectionMatrix(), event.getModelViewMatrix(), new org.joml.Vector4f(
                (float)n.x,(float)n.y,(float)n.z,(float)camera.subtract(PeekSession.center).dot(n)));
        // A loose world AABB can intersect the frustum even when the window's retained half-space does not.
        // Looking away must skip this frame, not permanently disable the user's window.
        if (projection == null) {prepareHidden(event,camera);return;}
        var mc = Minecraft.getInstance();
        var main = mc.getMainRenderTarget();
        var rect = PeekSession.timepiece||modelSurface() ? timepieceRect
                : PeekSession.hand ? PeekViewVolume.pixels(main.width,main.height,-.38f,-.38f,.38f,.38f)
                : windowRect(event,camera,main.width,main.height);
        if(rect.empty()){prepareHidden(event,camera);return;}
        pixelFraction=(double)rect.pixels()/((long)main.width*main.height);
        long started=System.nanoTime();
        // Capture/restore even if a model throws. A failed preview must not leave Minecraft in its FBO or shader.
        var previousShader = RenderSystem.getShader();
        int tex0 = RenderSystem.getShaderTexture(0), tex2 = RenderSystem.getShaderTexture(2);
        int drawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int[] viewport = new int[4]; GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        boolean scissor=GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        int[] scissorBox=new int[4]; GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX,scissorBox);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND), depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST), cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        var colorMask=org.lwjgl.BufferUtils.createByteBuffer(4);
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK,colorMask);
        try {
            // Match the actual main-camera depth, with no color/depth writes. Results are polled next frame.
            // Moving the camera, resize, or tick advance makes old negative results invalid.
            if(!PeekSession.hand&&!modelSurface()){
                if(!queryEye.equals(camera)||!queryView.equals(event.getModelViewMatrix())
                        ||!queryProjection.equals(event.getProjectionMatrix())||queryWidth!=main.width||queryHeight!=main.height){
                    queryEye=camera;queryView.set(event.getModelViewMatrix());queryProjection.set(event.getProjectionMatrix());
                    queryWidth=main.width;queryHeight=main.height;occlusionEpoch++;
                }
                main.bindWrite(true);
                RenderSystem.enableDepthTest();RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.disableCull();RenderSystem.depthMask(false);RenderSystem.colorMask(false,false,false,false);
                RenderSystem.setShaderTexture(0,TextureAtlas.LOCATION_BLOCKS);
                PeekShaders.window.safeGetUniform("Viewport").set((float)main.width,(float)main.height);
                try { occluded=!occlusion.test(occlusionEpoch*1_000_003L+mc.level.getGameTime(),()->drawWindow(event,camera)); }
                finally { RenderSystem.colorMask(colorMask.get(0)!=0,colorMask.get(1)!=0,colorMask.get(2)!=0,colorMask.get(3)!=0); }
                if(occluded){hiddenFrames++;prepareHidden(event,camera);return;}
            }
            renderedFrames++;
            PeekIrisPipeline.captureShadow();
            terrain.update(event,projection);
            if(Boolean.getBoolean("reality.peekTerrainSmoke"))PeekTerrainClientSmoke.beforeScene();
            if (target == null) target = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            else if (target.width != main.width || target.height != main.height) target.resize(main.width, main.height, Minecraft.ON_OSX);
            Vec3 sky = mc.level.getSkyColor(camera, event.getPartialTick().getGameTimeDeltaPartialTick(false));
            target.setClearColor((float)sky.x, (float)sky.y, (float)sky.z, 1);
            RenderSystem.depthMask(true);
            // Full resolution and unchanged projective UVs; only the aperture's pixels are cleared/rasterized.
            RenderSystem.enableScissor(rect.x(),rect.y(),rect.width(),rect.height());
            target.clear(Minecraft.ON_OSX);
            target.bindWrite(true);
            RenderSystem.enableDepthTest(); RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.enableCull(); RenderSystem.enableBlend(); RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
            PeekOutlines.begin(target);
            mc.gameRenderer.lightTexture().turnOnLightLayer();
            if(PeekIrisPipeline.enabled())PeekIrisPipeline.render(event,projection,target,terrain);
            else{
                terrain.draw(event, projection, n, sky);
                PeekBlockEntities.render(event, projection, terrain::visible);
                PeekEntities.render(event, projection, terrain::visible);
            }
            mc.gameRenderer.lightTexture().turnOffLightLayer();
            PeekOutlines.flush(event,projection);
            PeekOutlines.finish(event.getPartialTick().getGameTimeDeltaTicks());
            if(scissor)RenderSystem.enableScissor(scissorBox[0],scissorBox[1],scissorBox[2],scissorBox[3]);
            else RenderSystem.disableScissor();
            main.bindWrite(true);
            if(Boolean.getBoolean("reality.peekTerrainSmoke"))PeekTerrainClientSmoke.afterScene();
            RenderSystem.disableCull(); RenderSystem.disableBlend(); RenderSystem.depthMask(false);
            if (PeekSession.hand) RenderSystem.disableDepthTest();
            else RenderSystem.enableDepthTest();
            RenderSystem.setShaderTexture(0, target.getColorTextureId());
            RenderSystem.setShader(() -> PeekShaders.window);
            PeekShaders.window.safeGetUniform("Viewport").set((float)main.width, (float)main.height);
            if (PeekSession.timepiece||modelSurface()) timepieceFrameReady=true;
            else {
                if(Boolean.getBoolean("reality.peekTerrainSmoke"))PeekTerrainClientSmoke.beforePane();
                drawWindow(event,camera);
                if(Boolean.getBoolean("reality.peekTerrainSmoke"))PeekTerrainClientSmoke.afterPane();
            }
        } catch (RuntimeException failure) {
            failed(failure);
        } finally {
            cpuMillis=cpuMillis==0?(System.nanoTime()-started)/1_000_000d:
                    cpuMillis*.95+(System.nanoTime()-started)/1_000_000d*.05;
            if(scissor)RenderSystem.enableScissor(scissorBox[0],scissorBox[1],scissorBox[2],scissorBox[3]);
            else RenderSystem.disableScissor();
            VertexBuffer.unbind();
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            RenderSystem.depthMask(depthWrite); RenderSystem.depthFunc(depthFunc);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            RenderSystem.setShaderTexture(0, tex0); RenderSystem.setShaderTexture(2, tex2);
            RenderSystem.setShader(() -> previousShader);
            if(System.nanoTime()>=nextReport){
                nextReport=System.nanoTime()+5_000_000_000L;
                RealityMod.LOGGER.info("[Peek metrics] {} renderedFrames={} occluded={}",status(),renderedFrames,occluded);
            }
        }
    }
    private static void prepareHidden(RenderLevelStageEvent event,Vec3 eye){
        var mc=Minecraft.getInstance();
        if(PublishedPeek.active()||PeekSession.hand||!warmup.acquire(System.nanoTime(),eye.distanceTo(PeekSession.center),mc.isPaused()))return;
        long started=System.nanoTime();
        // Warmup creates/uploads cached meshes only. It does not allocate a scene FBO or render entities.
        int vao=GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int array=GL11.glGetInteger(org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER_BINDING);
        try{
            var direction=PeekSession.center.subtract(eye);
            var view=PeekWarmup.view((float)direction.x,(float)direction.y,(float)direction.z);
            var n=PeekSession.normal;
            if(eye.subtract(PeekSession.center).dot(n)>0)n=n.scale(-1);
            var clipped=PeekProjection.clip(event.getProjectionMatrix(),view,new org.joml.Vector4f(
                    (float)n.x,(float)n.y,(float)n.z,(float)eye.subtract(PeekSession.center).dot(n)));
            if(clipped!=null){terrain.warm(view,clipped,eye);warmVisits++;}
        }catch(RuntimeException failure){
            failed(failure);
        }finally{
            VertexBuffer.unbind();GL30.glBindVertexArray(vao);
            org.lwjgl.opengl.GL15.glBindBuffer(org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER,array);
            long end=System.nanoTime();warmMillis=(end-started)/1_000_000d;warmup.completed(end,end-started);
            if(end>=nextReport){nextReport=end+5_000_000_000L;RealityMod.LOGGER.info("[Peek warmup] {}",status());}
        }
    }
    private static PeekViewVolume.PixelRect windowRect(RenderLevelStageEvent event,Vec3 camera,int width,int height){
        var center=PeekSession.center.subtract(camera);
        var right=PeekSession.right.scale(PeekSession.halfWindow());var up=new Vec3(0,PeekSession.halfWindow(),0);
        return PeekViewVolume.screenRect(width,height,event.getProjectionMatrix(),event.getModelViewMatrix(),
                new org.joml.Vector4f[]{point(center.subtract(right).subtract(up)),point(center.add(right).subtract(up)),
                        point(center.add(right).add(up)),point(center.subtract(right).add(up))});
    }
    private static org.joml.Vector4f point(Vec3 p){return new org.joml.Vector4f((float)p.x,(float)p.y,(float)p.z,1);}
    private static void drawWindow(RenderLevelStageEvent event, Vec3 camera) {
        var builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        if (PeekSession.hand) {
            // Optical viewport prototype; mounting this on an arbitrary animated hand model is a separate adapter.
            builder.addVertex(-.38f,-.38f,0).setUv(0,0);
            builder.addVertex(.38f,-.38f,0).setUv(1,0);
            builder.addVertex(.38f,.38f,0).setUv(1,1);
            builder.addVertex(-.38f,.38f,0).setUv(0,1);
        } else {
            Vec3 center = PeekSession.center.subtract(camera), right = PeekSession.right.scale(PeekSession.halfWindow()), up = new Vec3(0,PeekSession.halfWindow(),0);
            vertex(builder,center.subtract(right).subtract(up),0,0);
            vertex(builder,center.add(right).subtract(up),1,0);
            vertex(builder,center.add(right).add(up),1,1);
            vertex(builder,center.subtract(right).add(up),0,1);
        }
        if(windowBuffer==null)windowBuffer=new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        {
            windowBuffer.bind(); windowBuffer.upload(builder.buildOrThrow());
            windowBuffer.drawWithShader(PeekSession.hand ? new Matrix4f() : event.getModelViewMatrix(),
                    PeekSession.hand ? new Matrix4f() : event.getProjectionMatrix(), PeekShaders.window);
        }
    }
    private static void vertex(BufferBuilder builder, Vec3 p, float u, float v) {
        builder.addVertex((float)p.x,(float)p.y,(float)p.z).setUv(u,v);
    }
}
