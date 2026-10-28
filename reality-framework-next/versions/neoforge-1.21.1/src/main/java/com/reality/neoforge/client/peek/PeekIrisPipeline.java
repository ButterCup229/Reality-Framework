package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.mixin.client.PeekRenderTargetAccess;
import com.reality.neoforge.mixin.client.PeekSkyAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import java.lang.reflect.*;
import java.util.*;

/** Optional Iris 1.8 adapter. Each view owns its color/depth/history targets.
 * No shader source is patched. A system-property kill switch can disable this optional adapter. */
final class PeekIrisPipeline {
    private static final String PREFIX="net.irisshaders.iris.";
    private static final Map<String,Method> METHODS=new HashMap<>();
    private static final Map<String,Field> FIELDS=new HashMap<>();
    private static final Map<String,Class<?>> TYPES=new HashMap<>();
    private static Object pipeline,owner,dimension;
    private static Matrix4f shadowView,shadowProjection;
    private static net.minecraft.client.renderer.culling.Frustum shadowFrustum;
    private static VertexFormat format;
    private static Object settings,blockIds;
    private static Method beginBlock,endBlock;
    private static boolean active;
    private static long shadowFrames;
    static boolean enabled(){
        if(!Boolean.parseBoolean(System.getProperty("reality.peekIris","true"))||!net.neoforged.fml.ModList.get().isLoaded("iris"))return false;
        return Boolean.TRUE.equals(call(type("Iris"),"isPackInUseQuick"));
    }
    static boolean active(){return active;}
    static Object materialKey(){return enabled()?call(call(type("Iris"),"getPipelineManager"),"getPipelineNullable"):null;}
    static boolean shadowPass(){return active&&Boolean.TRUE.equals(get(type("shadows.ShadowRenderer"),"ACTIVE"));}
    static VertexFormat format(){
        if(!enabled())return PeekVertexFormats.BLOCK;
        if(format==null){
            format=(VertexFormat)get(type("vertices.IrisVertexFormats"),"TERRAIN");
            settings=get(type("shaderpack.materialmap.WorldRenderingSettings"),"INSTANCE");
            try{var sensitive=type("vertices.BlockSensitiveBufferBuilder");beginBlock=sensitive.getMethod("beginBlock",int.class,byte.class,byte.class,int.class,int.class,int.class);endBlock=sensitive.getMethod("endBlock");}
            catch(ReflectiveOperationException e){throw failure(e);}
        }
        blockIds=call(settings,"getBlockStateIds");return format;
    }
    static void beginBlock(BufferBuilder buffer,BlockState state,BlockPos position,BlockPos origin){
        @SuppressWarnings("unchecked") var ids=(it.unimi.dsi.fastutil.objects.Object2IntMap<BlockState>)blockIds;
        try{beginBlock.invoke(buffer,ids==null?-1:ids.getInt(state),(byte)-1,(byte)state.getLightEmission(),position.getX()-origin.getX(),position.getY()-origin.getY(),position.getZ()-origin.getZ());}
        catch(ReflectiveOperationException e){throw failure(e);}
    }
    static void endBlock(BufferBuilder buffer){try{endBlock.invoke(buffer);}catch(ReflectiveOperationException e){throw failure(e);}}
    static void captureShadow(){
        if(!enabled()){shadowFrustum=null;return;}
        var video=type("gui.option.IrisVideoSettings");
        if(((Number)call(video,"getOverriddenShadowDistance",get(video,"shadowDistance"))).intValue()==0){shadowFrustum=null;return;}
        var shadow=type("shadows.ShadowRenderer");var v=get(shadow,"MODELVIEW");var p=get(shadow,"PROJECTION");
        shadowView=v==null?null:new Matrix4f((Matrix4fc)v);shadowProjection=p==null?null:new Matrix4f((Matrix4fc)p);
        shadowFrustum=(net.minecraft.client.renderer.culling.Frustum)get(shadow,"FRUSTUM");
    }
    static boolean shadowVisible(AABB box){return shadowFrustum!=null&&shadowFrustum.isVisible(box);}
    static ShaderInstance shader(int layer,boolean shadow){
        String key=shadow?(PeekRenderLayers.translucent(layer)?"SHADOW_TRANSLUCENT":"SHADOW_TERRAIN_CUTOUT")
                :layer==PeekRenderLayers.SOLID?"TERRAIN_SOLID":PeekRenderLayers.translucent(layer)?"TERRAIN_TRANSLUCENT":"TERRAIN_CUTOUT";
        return (ShaderInstance)call(call(pipeline,"getShaderMap"),"getShader",get(type("pipeline.programs.ShaderKey"),key));
    }
    static void phase(String phase){call(pipeline,"setPhase",get(type("pipeline.WorldRenderingPhase"),phase));}
    /** Custom meshes use the same material/entity-ID wrapper as native renderers. */
    record MeshContext(net.minecraft.client.renderer.MultiBufferSource buffers,Object captured,String setter,Object previous) implements AutoCloseable{
        @Override public void close(){if(captured!=null)call(captured,setter,previous);}
    }
    static MeshContext entityMesh(net.minecraft.client.renderer.MultiBufferSource buffers,net.minecraft.world.entity.EntityType<?> entity){
        if(!active)return new MeshContext(buffers,null,null,null);
        var key=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity);Object id;
        try{id=type("shaderpack.materialmap.NamespacedId").getConstructor(String.class,String.class).newInstance(key.getNamespace(),key.getPath());}catch(ReflectiveOperationException e){throw failure(e);}
        @SuppressWarnings("rawtypes") var ids=(it.unimi.dsi.fastutil.objects.Object2IntFunction)call(settings,"getEntityIds");
        return meshContext(buffers,ids==null?0:ids.getInt(id),false);
    }
    static MeshContext blockMesh(net.minecraft.client.renderer.MultiBufferSource buffers,BlockState block){
        if(!active)return new MeshContext(buffers,null,null,null);
        @SuppressWarnings("unchecked") var ids=(it.unimi.dsi.fastutil.objects.Object2IntMap<BlockState>)blockIds;
        return meshContext(buffers,ids==null?-1:ids.getInt(block),true);
    }
    private static MeshContext meshContext(net.minecraft.client.renderer.MultiBufferSource buffers,int id,boolean block){
        var captured=get(type("uniforms.CapturedRenderingState"),"INSTANCE");String setter=block?"setCurrentBlockEntity":"setCurrentEntity";
        var previous=call(captured,block?"getCurrentRenderedBlockEntity":"getCurrentRenderedEntity");call(captured,setter,id);
        var shard=get(type(block?"layer.BlockEntityRenderStateShard":"layer.EntityRenderStateShard"),"INSTANCE");
        net.minecraft.client.renderer.MultiBufferSource wrapped=renderType->buffers.getBuffer((net.minecraft.client.renderer.RenderType)call(type("layer.OuterWrappedRenderType"),"wrapExactlyOnce",block?"iris:block_entity":"iris:entity",renderType,shard));
        return new MeshContext(wrapped,captured,setter,previous);
    }
    static void render(RenderLevelStageEvent event,Matrix4f projection,RenderTarget target,PeekTerrain terrain){
        if(active)throw new IllegalStateException("Recursive Iris peek rendering");
        var mc=Minecraft.getInstance();var main=mc.getMainRenderTarget();var manager=call(type("Iris"),"getPipelineManager");var normal=call(manager,"getPipelineNullable");
        var captured=get(type("uniforms.CapturedRenderingState"),"INSTANCE");
        var oldView=new Matrix4f((Matrix4fc)call(captured,"getGbufferModelView"));var oldProjection=new Matrix4f((Matrix4fc)call(captured,"getGbufferProjection"));
        var rsProjection=new Matrix4f(RenderSystem.getProjectionMatrix());var sorting=RenderSystem.getVertexSorting();
        var immediate=type("vertices.ImmediateState");var oldRendering=get(immediate,"isRenderingLevel");
        var levelPipeline=field(mc.levelRenderer.getClass(),"pipeline");var oldLevelPipeline=read(levelPipeline,mc.levelRenderer);
        var phase=call(normal,"getPhase");var bound=get(normal,"isMainBound");
        var state=new PeekIrisState();
        var hand=get(type("pathways.HandRenderer"),"INSTANCE");var handActive=get(hand,"ACTIVE");
        var entityId=call(captured,"getCurrentRenderedEntity");var blockId=call(captured,"getCurrentRenderedBlockEntity");var itemId=call(captured,"getCurrentRenderedItem");
        try{
            active=true;((PeekRenderTargetAccess)mc).reality$mainTarget(target);
            var pack=((Optional<?>)call(type("Iris"),"getCurrentPack")).orElseThrow();var dim=call(type("Iris"),"getCurrentDimension");
            if(pipeline==null||owner!=normal||!Objects.equals(dim,dimension)){
                close();active=true;var programs=call(pack,"getProgramSet",dim);
                try{pipeline=type("pipeline.IrisRenderingPipeline").getConstructor(type("shaderpack.programs.ProgramSet")).newInstance(programs);}
                catch(ReflectiveOperationException e){throw failure(e);}
                owner=normal;dimension=dim;
                // Same dimension/material map: do not invalidate the normal chunk renderer.
                put(pipeline,"initializedBlockIds",true);
                RealityMod.LOGGER.info("PEEK_IRIS_PIPELINE_CREATED independent pack targets; dimension={}",dim);
            }
            put(manager,"pipeline",pipeline);write(levelPipeline,mc.levelRenderer,pipeline);put(immediate,"isRenderingLevel",true);
            put(hand,"ACTIVE",false);
            call(captured,"setGbufferModelView",event.getModelViewMatrix());call(captured,"setGbufferProjection",projection);
            RenderSystem.setProjectionMatrix(projection,VertexSorting.DISTANCE_TO_ORIGIN);
            RenderSystem.disableScissor();RenderSystem.depthMask(true);target.clear(Minecraft.ON_OSX);target.bindWrite(true);
            PeekEntities.prepare(event,terrain::visible,true);
            call(pipeline,"beginLevelRendering");shadows(event,terrain);call(get(pipeline,"prepareRenderer"),"renderAll");
            if(Boolean.getBoolean("reality.peekIrisLifecycle"))PeekIrisLifecycleSmoke.checkpoint();
            phase("SKY");((PeekSkyAccess)mc.levelRenderer).reality$sky(event.getModelViewMatrix(),projection,event.getPartialTick().getGameTimeDeltaPartialTick(false),event.getCamera(),false,()->{});
            mc.gameRenderer.lightTexture().turnOnLightLayer();
            terrain.drawIris(event.getModelViewMatrix(),projection,event.getCamera().getPosition(),false,false);
            phase("BLOCK_ENTITIES");PeekBlockEntities.render(event,projection,terrain::visible);
            phase("ENTITIES");PeekEntities.renderPrepared(event,projection,terrain::visible,false);
            call(pipeline,"beginHand");call(pipeline,"beginTranslucents");
            terrain.drawIris(event.getModelViewMatrix(),projection,event.getCamera().getPosition(),true,false);
            atmosphere(event,projection);
            phase("NONE");call(pipeline,"finalizeLevelRendering");mc.gameRenderer.lightTexture().turnOffLightLayer();
        }finally{
            put(manager,"pipeline",normal);write(levelPipeline,mc.levelRenderer,oldLevelPipeline);call(normal,"setPhase",phase);put(normal,"isMainBound",bound);
            ((PeekRenderTargetAccess)mc).reality$mainTarget(main);call(captured,"setGbufferModelView",oldView);call(captured,"setGbufferProjection",oldProjection);
            put(immediate,"isRenderingLevel",oldRendering);put(hand,"ACTIVE",handActive);
            call(captured,"setCurrentEntity",entityId);call(captured,"setCurrentBlockEntity",blockId);call(captured,"setCurrentRenderedItem",itemId);
            call(type("gl.program.ProgramUniforms"),"clearActiveUniforms");
            try{state.close();}finally{active=false;RenderSystem.setProjectionMatrix(rsProjection,sorting);put(normal,"isMainBound",bound);}
        }
    }
    private static void shadows(RenderLevelStageEvent event,PeekTerrain terrain){
        var renderer=get(pipeline,"shadowRenderer");if(renderer==null)return;
        // Zero shadow distance is a legitimate pack/user setting, not a broken pane.
        if(shadowView==null||shadowProjection==null||shadowFrustum==null)return;
        var shadow=type("shadows.ShadowRenderer");Object previous=get(shadow,"ACTIVE");
        try{
            put(shadow,"ACTIVE",true);call(renderer,"setupShadowViewport");call(pipeline,"bindDefaultShadow");
            RenderSystem.setProjectionMatrix(shadowProjection,VertexSorting.ORTHOGRAPHIC_Z);
            if(Boolean.TRUE.equals(get(renderer,"shouldRenderTerrain")))terrain.drawIris(shadowView,shadowProjection,event.getCamera().getPosition(),false,true);
            var shadowEvent=new RenderLevelStageEvent(event.getStage(),event.getLevelRenderer(),null,shadowView,shadowProjection,event.getRenderTick(),event.getPartialTick(),event.getCamera(),shadowFrustum);
            boolean entities=Boolean.TRUE.equals(get(renderer,"shouldRenderEntities"));
            if(entities||Boolean.TRUE.equals(get(renderer,"shouldRenderPlayer"))){phase("ENTITIES");PeekEntities.renderPrepared(shadowEvent,shadowProjection,PeekIrisPipeline::shadowVisible,!entities);}
            boolean blocks=Boolean.TRUE.equals(get(renderer,"shouldRenderBlockEntities"));
            if(blocks||Boolean.TRUE.equals(get(renderer,"shouldRenderLightBlockEntities"))){phase("BLOCK_ENTITIES");PeekBlockEntities.render(shadowEvent,shadowProjection,PeekIrisPipeline::shadowVisible,!blocks);}
            call(get(pipeline,"shadowRenderTargets"),"copyPreTranslucentDepth");
            if(Boolean.TRUE.equals(get(renderer,"shouldRenderTranslucent")))terrain.drawIris(shadowView,shadowProjection,event.getCamera().getPosition(),true,true);
            callPrivate(renderer,"generateMipmaps");call(get(pipeline,"shadowCompositeRenderer"),"renderAll");
            shadowFrames++;
        }finally{put(shadow,"ACTIVE",previous);Minecraft.getInstance().getMainRenderTarget().bindWrite(true);}
    }
    private static void atmosphere(RenderLevelStageEvent event,Matrix4f projection){
        var mc=Minecraft.getInstance();var eye=event.getCamera().getPosition();float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var view=RenderSystem.getModelViewStack();view.pushMatrix();
        try{
            view.set(event.getModelViewMatrix());RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(projection,VertexSorting.DISTANCE_TO_ORIGIN);
            if(mc.options.getCloudsType()!=net.minecraft.client.CloudStatus.OFF){phase("CLOUDS");mc.levelRenderer.renderClouds(new PoseStack(),event.getModelViewMatrix(),projection,partial,eye.x,eye.y,eye.z);}
            phase("RAIN_SNOW");RenderSystem.depthMask(Boolean.TRUE.equals(call(pipeline,"shouldWriteRainAndSnowToDepthBuffer")));
            ((PeekSkyAccess)mc.levelRenderer).reality$weather(mc.gameRenderer.lightTexture(),partial,eye.x,eye.y,eye.z);
        }finally{view.popMatrix();RenderSystem.applyModelViewMatrix();RenderSystem.depthMask(true);}
    }
    static void close(){if(pipeline!=null){var old=pipeline;pipeline=null;owner=null;dimension=null;call(old,"destroy");}}
    private static Class<?> type(String name){return TYPES.computeIfAbsent(name,key->{try{return Class.forName(PREFIX+key);}catch(ClassNotFoundException e){throw failure(e);}});}
    private static Field field(Class<?> owner,String name){return FIELDS.computeIfAbsent(owner.getName()+"#"+name,k->{for(Class<?> c=owner;c!=null;c=c.getSuperclass())try{var f=c.getDeclaredField(name);f.setAccessible(true);return f;}catch(NoSuchFieldException ignored){}throw new IllegalStateException("Iris adapter field missing: "+k);});}
    private static Object get(Object owner,String name){return read(field(owner instanceof Class<?> c?c:owner.getClass(),name),owner instanceof Class<?>?null:owner);}
    private static void put(Object owner,String name,Object value){write(field(owner instanceof Class<?> c?c:owner.getClass(),name),owner instanceof Class<?>?null:owner,value);}
    private static Object read(Field field,Object owner){try{return field.get(owner);}catch(ReflectiveOperationException e){throw failure(e);}}
    private static void write(Field field,Object owner,Object value){try{field.set(owner,value);}catch(ReflectiveOperationException e){throw failure(e);}}
    private static Object call(Object owner,String name,Object... args){
        var c=owner instanceof Class<?> k?k:owner.getClass();var key=c.getName()+"#"+name+"/"+args.length;
        var method=METHODS.computeIfAbsent(key,k->Arrays.stream(c.getMethods()).filter(m->m.getName().equals(name)&&m.getParameterCount()==args.length).findFirst().orElseThrow(()->new IllegalStateException("Iris adapter method missing: "+k)));
        return invoke(method,owner instanceof Class<?>?null:owner,args);
    }
    private static void callPrivate(Object owner,String name){try{var method=owner.getClass().getDeclaredMethod(name);method.setAccessible(true);invoke(method,owner);}catch(ReflectiveOperationException e){throw failure(e);}}
    private static Object invoke(Method method,Object owner,Object...args){try{return method.invoke(owner,args);}catch(ReflectiveOperationException e){throw failure(e);}}
    private static IllegalStateException failure(Throwable e){return new IllegalStateException("Iris secondary-view adapter failed",e instanceof InvocationTargetException i?i.getCause():e);}
    private PeekIrisPipeline(){}
}
