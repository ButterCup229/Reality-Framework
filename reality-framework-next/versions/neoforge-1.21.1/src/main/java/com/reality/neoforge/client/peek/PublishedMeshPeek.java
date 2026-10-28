package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.reality.neoforge.client.render.block.ClientBlueprintBlocks;
import com.reality.neoforge.client.resource.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import java.util.List;

/** The normal native model stays in its ordinary pipeline. Only authorised pane triangles
 * receive a depth-tested optical overlay; no chunk rebuild when selecting another window. */
public final class PublishedMeshPeek {
    private static ByteBufferBuilder allocation;
    private static MultiBufferSource.BufferSource buffers;
    private PublishedMeshPeek(){}
    static void clear(){if(allocation!=null){allocation.close();allocation=null;buffers=null;}}
    private static void draw(PoseStack poses,List<BakedQuad> quads,int light,int overlay){
        if(PeekRenderer.surfaceTexture()<0)return;
        if(allocation==null){allocation=new ByteBufferBuilder(16384);buffers=MultiBufferSource.immediate(allocation);}
        var sink=buffers.getBuffer(MeshPeekRenderType.PANE);
        for(var quad:quads)sink.putBulkData(poses.last(),quad,1,1,1,1,light,overlay);
        buffers.endBatch(MeshPeekRenderType.PANE);
    }
    static PeekViewVolume.PixelRect bounds(Matrix4f transform,List<BakedQuad> quads,int width,int height){
        var aperture=new TimepieceAperture();boolean behind=false,inFront=false;
        for(var quad:quads){var v=quad.getVertices();for(int i=0;i<4;i++){
            int at=i*(v.length/4);float x=Float.intBitsToFloat(v[at]),y=Float.intBitsToFloat(v[at+1]),z=Float.intBitsToFloat(v[at+2]);
            float w=transform.m03()*x+transform.m13()*y+transform.m23()*z+transform.m33();
            if(w<=.001f)behind=true;else inFront=true;
            aperture.add(transform,x,y,z);
        }}
        // A near-plane crossing must not clip away the visible part or reuse stale pixels.
        return behind&&inFront?new PeekViewVolume.PixelRect(0,0,width,height):aperture.pixels(width,height);
    }
    public static void item(ItemStack stack,ItemDisplayContext context,boolean left,PoseStack pose,MultiBufferSource housing,PublishedMeshBakedModel mesh,int light,int overlay){
        if(PeekShaders.mesh==null||!PublishedPeek.surfaceHand(stack,context))return;
        try(var state=new PeekRenderState()){
            itemSurface(stack,context,left,pose,housing,mesh,light,overlay);
        }catch(RuntimeException failure){PeekRenderer.failed(failure);}
    }
    private static void itemSurface(ItemStack stack,ItemDisplayContext context,boolean left,PoseStack pose,MultiBufferSource housing,PublishedMeshBakedModel mesh,int light,int overlay){
        var surface=PublishedPeek.surface();
        var selected=com.reality.neoforge.client.render.item.ClientBlueprintView.resolve(stack,com.reality.core.creator.content.ItemBlueprint.Form.HELD).orElse(null);
        if(selected==null||!surface.matches(selected.visualAsset()))return;
        var quads=mesh.parts(surface.parts());pose.pushPose();
        try{
            mesh.applyTransform(context,pose,left);pose.translate(-.5,-.5,-.5);
            var transform=new Matrix4f(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
            var main=Minecraft.getInstance().getMainRenderTarget();var rect=bounds(transform,quads,main.width,main.height);
            if(rect.empty())return;
            if(housing instanceof MultiBufferSource.BufferSource source)source.endBatch();
            var captured=new PoseStack();captured.last().pose().set(pose.last().pose());captured.last().normal().set(pose.last().normal());
            if(PeekHandOverlay.defer(rect,out->{
                var sink=out.getBuffer(MeshPeekRenderType.PANE);
                for(var quad:quads)sink.putBulkData(captured.last(),quad,1,1,1,1,light,overlay);
                out.endBatch(MeshPeekRenderType.PANE);
            }))return;
            if(PeekRenderer.prepareSurface(rect))draw(pose,quads,light,overlay);
        }finally{pose.popPose();}
    }
    static void block(RenderLevelStageEvent event){
        if(PeekShaders.mesh==null)return;
        try(var state=new PeekRenderState()){
            blockSurface(event);
        }catch(RuntimeException failure){PeekRenderer.failed(failure);}
    }
    private static void blockSurface(RenderLevelStageEvent event){
        var surface=PublishedPeek.surface();var pos=PublishedPeek.surfaceBlock();var visual=ClientBlueprintBlocks.visual(pos);
        if(surface==null||visual==null)return;var ref=ClientBlueprintBlocks.texture(pos,visual);
        if(!surface.matches(ref)||!(ClientPublishedItemAssets.model(ref) instanceof PublishedMeshBakedModel mesh))return;
        var plane=mesh.plane(surface.parts());var quads=mesh.parts(surface.parts());var camera=event.getCamera().getPosition();
        PeekSession.center=new Vec3(pos.getX()+plane.x(),pos.getY()+plane.y(),pos.getZ()+plane.z());
        PeekSession.normal=new Vec3(plane.nx(),plane.ny(),plane.nz());
        PeekSession.right=PeekSession.normal.cross(Math.abs(plane.ny())>.99?new Vec3(1,0,0):new Vec3(0,1,0)).normalize();
        var pose=new PoseStack();pose.translate(pos.getX()-camera.x,pos.getY()-camera.y,pos.getZ()-camera.z);
        var main=Minecraft.getInstance().getMainRenderTarget();var transform=new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).mul(pose.last().pose());
        if(!PeekRenderer.prepareSurface(bounds(transform,quads,main.width,main.height)))return;
        var modelView=RenderSystem.getModelViewStack();var projection=new Matrix4f(RenderSystem.getProjectionMatrix());var sorting=RenderSystem.getVertexSorting();
        modelView.pushMatrix();
        try{
            modelView.set(event.getModelViewMatrix());RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(event.getProjectionMatrix(),VertexSorting.DISTANCE_TO_ORIGIN);
            draw(pose,quads,15728880,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
        }finally{modelView.popMatrix();RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(projection,sorting);}
    }
}
