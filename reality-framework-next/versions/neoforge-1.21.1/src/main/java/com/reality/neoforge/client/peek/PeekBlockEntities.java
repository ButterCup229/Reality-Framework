package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.reality.neoforge.client.render.block.NativeBlockTextureScope;
import com.reality.neoforge.client.resource.ClientPublishedItemAssets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import java.util.*;

/** Read-only native block-renderer proxies, never inserted into a world or ticked.
 * Discovery only visits already loaded chunks; view changes do not rebuild terrain meshes. */
final class PeekBlockEntities {
    private static final Map<BlockPos,BlockEntity> copies=new HashMap<>();
    private static List<BlockPos> candidates=List.of();
    private static long sampled=Long.MIN_VALUE;
    private static ByteBufferBuilder allocation;
    private static MultiBufferSource.BufferSource buffers;
    static void clear(){copies.clear();candidates=List.of();sampled=Long.MIN_VALUE;if(allocation!=null){allocation.close();allocation=null;buffers=null;}}
    static void render(RenderLevelStageEvent event,Matrix4f projection,java.util.function.Predicate<AABB> visible){
        render(event,projection,visible,false);
    }
    static void render(RenderLevelStageEvent event,Matrix4f projection,java.util.function.Predicate<AABB> visible,boolean lightsOnly){
        var mc=Minecraft.getInstance();var level=mc.level;var eye=event.getCamera().getPosition();
        long now=level.getGameTime();
        if(sampled==Long.MIN_VALUE||now<sampled||now-sampled>=10){
            sampled=now;var found=new HashSet<BlockPos>(PublishedPeek.blocks().keySet());
            int radius=(PeekSession.renderDistance()+15)/16,cx=net.minecraft.util.Mth.floor(eye.x)>>4,cz=net.minecraft.util.Mth.floor(eye.z)>>4;
            for(int x=cx-radius;x<=cx+radius;x++)for(int z=cz-radius;z<=cz+radius;z++){
                var chunk=level.getChunk(x,z,ChunkStatus.FULL,false);
                if(chunk instanceof LevelChunk loaded)found.addAll(loaded.getBlockEntities().keySet());
            }
            double distance=(double)PeekSession.renderDistance()*PeekSession.renderDistance();
            candidates=found.stream().filter(p->p.distToCenterSqr(eye)<=distance)
                    .sorted(Comparator.comparingDouble(p->p.distToCenterSqr(eye))).limit(512).toList();
            copies.keySet().retainAll(candidates);
        }
        // Discovery/eviction still runs above. An empty pass needs no matrix changes or flush.
        if(candidates.isEmpty()&&!Boolean.getBoolean("reality.peekEmptyLegacyPasses"))return;
        var retained=new HashSet<BlockPos>();
        var oldProjection=new Matrix4f(RenderSystem.getProjectionMatrix());var sorting=RenderSystem.getVertexSorting();
        var modelView=RenderSystem.getModelViewStack();modelView.pushMatrix();
        try{
            modelView.set(event.getModelViewMatrix());RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(projection,VertexSorting.DISTANCE_TO_ORIGIN);
            for(var pos:candidates){
                if(!level.hasChunkAt(pos)||!visible.test(new AABB(pos).inflate(1)))continue;
                // A missing published projection must not leak the normal viewer's private appearance.
                var state=PublishedPeek.active()?PublishedPeek.blocks().get(pos):null;
                var real=level.getBlockEntity(pos);
                if(state==null){if(real instanceof com.reality.neoforge.item.blueprint.BlueprintBlockEntity)continue;state=level.getBlockState(pos);}
                if(lightsOnly&&state.getLightEmission()==0)continue;
                var ref=PublishedPeek.active()?PublishedPeek.textures().get(pos):null;
                var model=ClientPublishedItemAssets.model(ref);
                if(model instanceof com.reality.neoforge.client.resource.PublishedMeshBakedModel mesh){
                    if(mesh.animated()){
                        if(allocation==null){allocation=new ByteBufferBuilder(131072);buffers=MultiBufferSource.immediate(allocation);}
                        var pose=new PoseStack();pose.translate(pos.getX()-eye.x,pos.getY()-eye.y,pos.getZ()-eye.z);
                        try(var material=PeekIrisPipeline.blockMesh(buffers,state)){
                            mesh.render(pose,material.buffers(),LevelRenderer.getLightColor(level,state,pos),OverlayTexture.NO_OVERLAY,false);
                        }retained.add(pos);
                    }
                    if(retained.size()>=128)break;continue;
                }
                if(state.getRenderShape()!=RenderShape.ENTITYBLOCK_ANIMATED||!(state.getBlock() instanceof EntityBlock factory))continue;
                var copy=copies.get(pos);
                if(copy==null||!copy.getBlockState().equals(state)){
                    copy=factory.newBlockEntity(pos,state);if(copy==null)continue;copy.setLevel(level);copies.put(pos,copy);
                }
                retained.add(pos);var renderer=mc.getBlockEntityRenderDispatcher().getRenderer(copy);if(renderer==null)continue;
                PeekBlockVisualData.sync(copy,real,now);
                if(allocation==null){allocation=new ByteBufferBuilder(131072);buffers=MultiBufferSource.immediate(allocation);}
                var pose=new PoseStack();pose.translate(pos.getX()-eye.x,pos.getY()-eye.y,pos.getZ()-eye.z);
                try(var scope=NativeBlockTextureScope.push(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),ref)){
                    mc.getBlockEntityRenderDispatcher().render(copy,event.getPartialTick().getGameTimeDeltaPartialTick(false),pose,buffers);
                }
                if(retained.size()>=128)break;
            }
            if(buffers!=null)buffers.endBatch();
        }finally{
            modelView.popMatrix();RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(oldProjection,sorting);
        }
    }
    private PeekBlockEntities(){}
}
