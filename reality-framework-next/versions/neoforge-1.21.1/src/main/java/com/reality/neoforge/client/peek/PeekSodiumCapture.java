package com.reality.neoforge.client.peek;

import com.reality.neoforge.compat.sodium.SodiumPeekSection;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Main-thread-only capture. Unsupported content keeps the legacy implementation for this section. */
final class PeekSodiumCapture {
    record Capture(SodiumPeekSection section,Set<ResourceLocation> sources) {}
    static Capture capture(BlockPos origin,PeekSceneSnapshot scene,Object emptyModelData) {
        try(var metric=com.reality.common.diagnostics.PipelineMetrics.begin(com.reality.common.diagnostics.PipelineMetrics.Stage.PEEK_CAPTURE).units(1)){
            return captureSnapshot(origin,scene,emptyModelData);
        }
    }
    private static Capture captureSnapshot(BlockPos origin,PeekSceneSnapshot scene,Object emptyModelData) {
        var mc=Minecraft.getInstance();var level=mc.level;
        if(!scene.textures().isEmpty() && scene.textures().keySet().stream().anyMatch(p->inside(p,origin)))return null;
        for(var object:scene.objects()) {
            var b=object.getWorldBounds();
            if(b.maxX()>origin.getX()-2 && b.minX()<origin.getX()+18 && b.maxY()>origin.getY()-2
                    && b.minY()<origin.getY()+18 && b.maxZ()>origin.getZ()-2 && b.minZ()<origin.getZ()+18)return null;
        }
        var states=new BlockState[SodiumPeekSection.CELLS];var sky=new byte[states.length];var light=new byte[states.length];
        var sources=new HashSet<ResourceLocation>();var checked=Collections.newSetFromMap(new IdentityHashMap<BlockState,Boolean>());
        // Capture is synchronous on the client thread. Reuse presence only within this
        // call; no loaded-chunk assumption survives unload, a tick or another world.
        int minChunkX=(origin.getX()-2)>>4, minChunkZ=(origin.getZ()-2)>>4;
        var loadedColumns=new boolean[9];
        var realStates=Collections.newSetFromMap(new IdentityHashMap<BlockState,Boolean>());
        var p=new BlockPos.MutableBlockPos();
        for(int y=0;y<20;y++)for(int z=0;z<20;z++)for(int x=0;x<20;x++) {
            p.set(origin.getX()+x-2,origin.getY()+y-2,origin.getZ()+z-2);int i=(y*20+z)*20+x;
            if(level.isOutsideBuildHeight(p)){states[i]=Blocks.AIR.defaultBlockState();continue;}
            int column=(((p.getZ()>>4)-minChunkZ)*3)+((p.getX()>>4)-minChunkX);
            if(!loadedColumns[column]) {
                if(!level.hasChunkAt(p))return null;
                loadedColumns[column]=true;
            }
            // Keep the level API (including other Mods' hooks), not a direct palette read.
            var real=level.getBlockState(p);
            if(realStates.add(real))sources.add(BuiltInRegistries.BLOCK.getKey(real.getBlock()));
            var state=scene.visual(p,real);
            if(checked.add(state) && !supported(state,p))return null;
            states[i]=state;sky[i]=(byte)level.getBrightness(LightLayer.SKY,p);light[i]=(byte)level.getBrightness(LightLayer.BLOCK,p);
        }
        return new Capture(new SodiumPeekSection(origin,0,states,sky,light,emptyModelData),Set.copyOf(sources));
    }
    private static boolean supported(BlockState state,BlockPos pos) {
        if(!state.getFluidState().isEmpty())return false;
        if(state.hasBlockEntity())return com.reality.neoforge.compat.sodium.SodiumPeekModels.separateAnimated(state);
        if(state.isAir())return true;
        // No broad 'decorative block' whitelist. Mod/model-data wrappers remain on the old path.
        if(!BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("minecraft"))return false;
        var model=Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        return com.reality.neoforge.compat.sodium.SodiumPeekModels.supports(model,state,state.getSeed(pos));
    }
    private static boolean inside(BlockPos p,BlockPos o){return p.getX()>=o.getX()-2 && p.getX()<o.getX()+18 && p.getY()>=o.getY()-2 && p.getY()<o.getY()+18 && p.getZ()>=o.getZ()-2 && p.getZ()<o.getZ()+18;}
}
