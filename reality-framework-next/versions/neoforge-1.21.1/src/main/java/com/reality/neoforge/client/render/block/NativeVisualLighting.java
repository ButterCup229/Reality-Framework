package com.reality.neoforge.client.render.block;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import java.util.*;

/** Client-only, event-driven relighting. The vanilla engine propagates visual opacity/emission;
 * server light, block storage, collision and gameplay remain untouched. Never evaluated per frame. */
public final class NativeVisualLighting {
    private static final com.reality.neoforge.creator.building.BuildingPendingSet PENDING=new com.reality.neoforge.creator.building.BuildingPendingSet();
    private static final com.reality.neoforge.client.refresh.BlockLightScanQueue SCANS=new com.reality.neoforge.client.refresh.BlockLightScanQueue();
    private static long processed;
    private NativeVisualLighting(){}
    public static void changed(BlockPos pos,BlockState before,BlockState after){
        var level=Minecraft.getInstance().level;if(level==null)return;
        if(before==null)before=level.getBlockState(pos);
        if(net.minecraft.world.level.lighting.LightEngine.hasDifferentLightProperties(level,pos,before,after))enqueue(pos);
    }
    public static void enqueue(BlockPos pos){PENDING.add(pos.immutable());}
    /** Merge section bit masks; receiving a chunk's light must not enumerate its entire building. */
    public static void enqueueAll(com.reality.neoforge.creator.building.BuildingPendingSet positions){PENDING.addAll(positions);}
    public static void enqueueMask(net.minecraft.core.SectionPos section,BitSet positions){PENDING.addSectionMask(section,positions);}
    public static void enqueueSection(net.minecraft.core.SectionPos section,Set<net.minecraft.resources.ResourceLocation> types){SCANS.enqueue(section,types);}
    public static void unload(int x,int z){SCANS.unload(x,z);PENDING.removeChunk(x,z);}
    public static void clear(){PENDING.clear();SCANS.clear();processed=0;}
    public static String stats(){return "pending="+PENDING.size()+", scanSections="+SCANS.size()+", processed="+processed;}
    public static boolean hasPending(){return !PENDING.isEmpty()||SCANS.size()!=0||SpatialBuildingLight.pending();}
    // 每次处理开始时已登记的位置，原版光照数组提交后再叠加个人视图。
    // 天空光源读取使用区块局部 X/Z，普通光照引擎使用全局方块坐标，二者不能混用。
    public static void process(){
        var level=Minecraft.getInstance().level;if(level==null)return;
        if(PENDING.isEmpty()&&SCANS.size()==0)return;
        long beforeProcessed=processed;
        try(var metric=com.reality.common.diagnostics.PipelineMetrics.begin(
                com.reality.common.diagnostics.PipelineMetrics.Stage.LIGHT_PROCESS)){
        if(PENDING.size()<512)SCANS.drain(256,s->level.getChunkSource().getChunk(s.x(),s.z(),false)!=null,(pos,types)->{
            if(types.contains(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock())))enqueue(pos);
        });
        if(PENDING.isEmpty())return;
        var engine=level.getLightEngine();
        // Commit received light arrays BEFORE applying local edits, otherwise the received arrays
        // can overwrite freshly propagated observer light in the same runLightUpdates call.
        engine.runLightUpdates();
        // A sliced native wave may still be propagating, with received arrays not
        // committed yet. Keep repair positions intact until that barrier completes.
        if(ClientLightScheduler.enabled()&&engine.hasLightWork())return;
        // Drain this delivery, including a large received column. Reentrant additions belong to the next pass.
        for(int remaining=PENDING.size();remaining>0&&!PENDING.isEmpty();remaining--){
            var pos=PENDING.pollFirst();var chunk=level.getChunkSource().getChunk(pos.getX()>>4,pos.getZ()>>4,false);if(chunk==null)continue;
            int baseX=chunk.getPos().getMinBlockX(),baseZ=chunk.getPos().getMinBlockZ();
            // ChunkSkyLightSources uses LOCAL X/Z, unlike the light engine's global block positions.
            BlockGetter view=new BlockGetter(){
                private BlockPos absolute(BlockPos p){return p.offset(baseX,0,baseZ);}
                public BlockState getBlockState(BlockPos p){var a=absolute(p);return NativeBlockVisuals.resolve(level.getBlockState(a),a);}
                public BlockEntity getBlockEntity(BlockPos p){return level.getBlockEntity(absolute(p));}
                public FluidState getFluidState(BlockPos p){return getBlockState(p).getFluidState();}
                public int getHeight(){return level.getHeight();}
                public int getMinBuildHeight(){return level.getMinBuildHeight();}
            };
            chunk.getSkyLightSources().update(view,pos.getX()&15,pos.getY(),pos.getZ()&15);
            engine.checkBlock(pos);processed++;
        }
        metric.units(processed-beforeProcessed);
        }
    }
}
