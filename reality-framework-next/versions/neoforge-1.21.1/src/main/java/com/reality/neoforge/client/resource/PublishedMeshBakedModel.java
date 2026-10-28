package com.reality.neoforge.client.resource;

import com.reality.common.creator.assets.PublishedMesh;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import java.util.*;
import java.util.function.IntFunction;

/** Immutable native BLOCK quads. Baked once per hash/reload, never per visible instance. */
public final class PublishedMeshBakedModel extends BakedModelWrapper<BakedModel> {
    private final List<BakedQuad> all;
    private final Map<RenderType,List<BakedQuad>> layers;
    private final TextureAtlasSprite particle;
    private final double minY;
    private final net.minecraft.world.phys.AABB bounds;
    private final List<PublishedMeshBakedModel> frames;
    private final double duration;
    private final Map<String,List<BakedQuad>> parts;
    private final com.google.common.cache.Cache<List<String>,List<BakedQuad>> apertures=com.google.common.cache.CacheBuilder.newBuilder().maximumSize(64).build();
    private final com.google.common.cache.Cache<List<String>,PublishedMesh.Plane> planes=com.google.common.cache.CacheBuilder.newBuilder().maximumSize(64).build();
    public PublishedMeshBakedModel(BakedModel base,PublishedMesh mesh,IntFunction<TextureAtlasSprite> sprites){
        super(base);var all=new ArrayList<BakedQuad>();var layers=new LinkedHashMap<RenderType,List<BakedQuad>>();var parts=new LinkedHashMap<String,List<BakedQuad>>();double bottom=1e9;
        for(var part:mesh.parts()){
            var material=mesh.materials().get(part.material());var sprite=sprites.apply(part.material());
            var layer=switch(material.alpha()){case "BLEND"->RenderType.translucent();case "MASK"->RenderType.cutout();default->RenderType.solid();};
            var list=layers.computeIfAbsent(layer,k->new ArrayList<>());
            var partQuads=new ArrayList<BakedQuad>();
            for(int at=0;at<part.vertices().size();at+=36){
                var quad=quad(part.vertices(),at,sprite,false);list.add(quad);all.add(quad);partQuads.add(quad);
                if(material.doubleSided()){var back=quad(part.vertices(),at,sprite,true);list.add(back);all.add(back);}
                for(int i=0;i<3;i++)bottom=Math.min(bottom,part.vertices().get(at+i*12+1));
            }
            parts.put(part.id(),List.copyOf(partQuads));
        }
        this.parts=Map.copyOf(parts);
        this.all=List.copyOf(all);var frozen=new LinkedHashMap<RenderType,List<BakedQuad>>();layers.forEach((k,v)->frozen.put(k,List.copyOf(v)));this.layers=Collections.unmodifiableMap(frozen);
        this.particle=sprites.apply(mesh.parts().getFirst().material());this.minY=bottom;
        double x0=Double.POSITIVE_INFINITY,y0=x0,z0=x0,x1=Double.NEGATIVE_INFINITY,y1=x1,z1=x1;
        for(var part:mesh.parts())for(int at=0;at<part.vertices().size();at+=12){var v=part.vertices();x0=Math.min(x0,v.get(at)+.5);x1=Math.max(x1,v.get(at)+.5);y0=Math.min(y0,v.get(at+1)+.5);y1=Math.max(y1,v.get(at+1)+.5);z0=Math.min(z0,v.get(at+2)+.5);z1=Math.max(z1,v.get(at+2)+.5);}
        var extent=new net.minecraft.world.phys.AABB(x0,y0,z0,x1,y1,z1);
        if(mesh.motion()==null){frames=List.of();duration=0;}
        else{var baked=new ArrayList<PublishedMeshBakedModel>();for(int i=0;i<mesh.motion().frames().size();i++){var frame=new PublishedMeshBakedModel(base,mesh.frame(i),sprites);baked.add(frame);extent=extent.minmax(frame.bounds);}frames=List.copyOf(baked);duration=mesh.motion().duration();}
        this.bounds=extent;
    }
    public boolean animated(){return !frames.isEmpty();}
    private PublishedMeshBakedModel frame(){
        if(frames.isEmpty())return this;var mc=net.minecraft.client.Minecraft.getInstance();
        double ticks=mc.level==null?0:mc.level.getGameTime()+mc.getTimer().getGameTimeDeltaPartialTick(false);
        return frames.get(Math.clamp((int)Math.floor((ticks/20%duration)/duration*frames.size()),0,frames.size()-1));
    }
    public double minY(){return minY;}
    /** All sampled poses, computed once per shared model, not just the current animation frame. */
    public net.minecraft.world.phys.AABB bounds(){return bounds;}
    public net.minecraft.world.phys.AABB entityBounds(net.minecraft.world.phys.Vec3 position,double scale){
        double x=Math.max(Math.abs(bounds.minX-.5),Math.abs(bounds.maxX-.5)),z=Math.max(Math.abs(bounds.minZ-.5),Math.abs(bounds.maxZ-.5));
        double radius=Math.hypot(x,z)*scale;
        return new net.minecraft.world.phys.AABB(-radius,(bounds.minY-.5-minY)*scale,-radius,radius,(bounds.maxY-.5-minY)*scale,radius).move(position);
    }
    public List<BakedQuad> parts(List<String> selected){
        if(animated())return frame().parts(selected);
        var key=List.copyOf(selected);var cached=apertures.getIfPresent(key);if(cached!=null)return cached;
        var result=new ArrayList<BakedQuad>();for(var id:key){var quads=parts.get(id);if(quads==null)throw new IllegalArgumentException("镜片模型部件已失效");result.addAll(quads);}
        var frozen=List.copyOf(result);apertures.put(key,frozen);return frozen;
    }
    public PublishedMesh.Plane plane(List<String> selected){
        if(animated())return frame().plane(selected);
        var key=List.copyOf(selected);var cached=planes.getIfPresent(key);if(cached!=null)return cached;
        var quads=parts(key);if(quads.isEmpty())throw new IllegalArgumentException("镜片表面为空");
        var v=quads.getFirst().getVertices();var a=point(v,0);var b=point(v,1).sub(a,new org.joml.Vector3f());var c=point(v,2).sub(a,new org.joml.Vector3f());var normal=b.cross(c).normalize();
        if(!normal.isFinite())throw new IllegalArgumentException("镜片平面无效");
        var plane=new PublishedMesh.Plane(a.x,a.y,a.z,normal.x,normal.y,normal.z);planes.put(key,plane);return plane;
    }
    private static org.joml.Vector3f point(int[] data,int index){int at=index*(data.length/4);return new org.joml.Vector3f(Float.intBitsToFloat(data[at]),Float.intBitsToFloat(data[at+1]),Float.intBitsToFloat(data[at+2]));}
    private static BakedQuad quad(List<Double> source,int start,TextureAtlasSprite sprite,boolean reverse){
        var data=new int[32];int[] order=reverse?new int[]{2,1,0,0}:new int[]{0,1,2,2};float nx=0,ny=0,nz=0;
        for(int v=0;v<4;v++){
            int at=start+order[v]*12,out=v*8;
            for(int c=0;c<3;c++)data[out+c]=Float.floatToRawIntBits((float)(source.get(at+c)+.5));
            int color=0;for(int c=0;c<4;c++){double linear=source.get(at+8+c);double channel=c==3?linear:linear<=.0031308?12.92*linear:1.055*Math.pow(linear,1/2.4)-.055;color|=((int)Math.round(Math.clamp(channel,0,1)*255))<<(c*8);}data[out+3]=color;
            // glTF UVs address this material, not neighbouring sprites in Minecraft's atlas.
            // Clamp to texel centres (also makes an untextured 1x1 material unambiguous).
            data[out+4]=Float.floatToRawIntBits(sprite.getU(atlasUv(source.get(at+6).floatValue(),sprite.contents().width())));
            data[out+5]=Float.floatToRawIntBits(sprite.getV(atlasUv(source.get(at+7).floatValue(),sprite.contents().height())));
            float sign=reverse?-1:1;nx=source.get(at+3).floatValue()*sign;ny=source.get(at+4).floatValue()*sign;nz=source.get(at+5).floatValue()*sign;
            data[out+7]=((int)(nx*127)&255)|(((int)(ny*127)&255)<<8)|(((int)(nz*127)&255)<<16);
        }
        return new BakedQuad(data,-1,Direction.getNearest(nx,ny,nz),sprite,true,true);
    }
    static float atlasUv(float uv,int size){float inset=.5f/size;return Math.clamp(uv,inset,1-inset);}
    @Override public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random){return animated()?(state==null?frame().getQuads(null,side,random):List.of()):side==null?all:List.of();}
    @Override public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random,ModelData data,RenderType layer){return animated()?(state==null?frame().getQuads(null,side,random,data,layer):List.of()):side!=null?List.of():layer==null?all:layers.getOrDefault(layer,List.of());}
    @Override public ChunkRenderTypeSet getRenderTypes(BlockState state,RandomSource random,ModelData data){return ChunkRenderTypeSet.of(layers.keySet().toArray(RenderType[]::new));}
    @Override public List<RenderType> getRenderTypes(ItemStack stack,boolean fabulous){return List.of(RenderType.entityTranslucent(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));}
    @Override public List<BakedModel> getRenderPasses(ItemStack stack,boolean fabulous){return List.of(this);}
    @Override public TextureAtlasSprite getParticleIcon(){return particle;}
    @Override public TextureAtlasSprite getParticleIcon(ModelData data){return particle;}
    @Override public boolean isCustomRenderer(){return false;}
    @Override public boolean isGui3d(){return true;}
    @Override public BakedModel applyTransform(net.minecraft.world.item.ItemDisplayContext context,com.mojang.blaze3d.vertex.PoseStack poses,boolean left){originalModel.applyTransform(context,poses,left);return this;}

    /** Native entity vertex consumers preserve standard lighting and shader integration. */
    public void render(com.mojang.blaze3d.vertex.PoseStack poses,net.minecraft.client.renderer.MultiBufferSource buffers,int light,int overlay,boolean glowing){
        render(poses,buffers,light,overlay,glowing,1);
    }
    public void render(com.mojang.blaze3d.vertex.PoseStack poses,net.minecraft.client.renderer.MultiBufferSource buffers,int light,int overlay,boolean glowing,float alpha){
        if(animated()){frame().render(poses,buffers,light,overlay,glowing,alpha);return;}
        for(var entry:layers.entrySet()){
            var atlas=net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS;
            var type=glowing?RenderType.outline(atlas):alpha<1||entry.getKey()==RenderType.translucent()?RenderType.entityTranslucent(atlas):RenderType.entityCutout(atlas);
            var sink=buffers.getBuffer(type);
            for(var quad:entry.getValue())sink.putBulkData(poses.last(),quad,1,1,1,alpha,light,overlay,true);
        }
    }
}
