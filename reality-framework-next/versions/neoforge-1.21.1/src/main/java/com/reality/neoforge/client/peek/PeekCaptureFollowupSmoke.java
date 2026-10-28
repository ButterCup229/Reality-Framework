package com.reality.neoforge.client.peek;

import com.reality.neoforge.RealityMod;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import java.util.*;

/** Runs only from the isolated window harness; excluded from the release JAR. */
final class PeekCaptureFollowupSmoke {
    private static volatile Object consumed;
    static void run(BlockPos origin, BlockPos sample, Object emptyData) {
        var level=Minecraft.getInstance().level;
        var none=new PeekSceneSnapshot(Map.of(),Map.of(),List.of(),Map.of());
        var types=new PeekSceneSnapshot(Map.of(ResourceLocation.withDefaultNamespace("stone"),Blocks.GOLD_BLOCK.defaultBlockState()),Map.of(),List.of(),Map.of());
        var positions=new HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        for(var p:BlockPos.betweenClosed(origin.offset(-2,-2,-2),origin.offset(17,17,17)))
            positions.put(p.immutable(),Blocks.STONE.defaultBlockState());
        positions.put(sample,Blocks.AIR.defaultBlockState());
        var explicit=new PeekSceneSnapshot(types.types(),positions,List.of(),Map.of());
        if(explicit.visual(sample,Blocks.STONE.defaultBlockState())!=Blocks.AIR.defaultBlockState())
            throw new AssertionError("Explicit air must precede the type rule");
        int comparisons=0,fullSnapshots=0;
        for(var snapshot:List.of(none,types,explicit)) {
            for(var point:List.of(origin,origin.offset(-16,0,-16),
                    new BlockPos(origin.getX(),level.getMinBuildHeight(),origin.getZ()),
                    new BlockPos(origin.getX(),level.getMaxBuildHeight()-16,origin.getZ()),
                    new BlockPos(1_000_000,origin.getY(),1_000_000))) {
                if(compare(point,snapshot,emptyData))fullSnapshots++;comparisons++;
            }
        }
        var fluid=new PeekSceneSnapshot(Map.of(),Map.of(sample,Blocks.WATER.defaultBlockState()),List.of(),Map.of());
        if(compare(origin,fluid,emptyData))fullSnapshots++;
        comparisons++;
        if(PeekSodiumCapture.capture(origin,fluid,emptyData)!=null)throw new AssertionError("Fluid must still choose fallback");
        for(var scene:List.of(none,types,explicit))benchmark(origin,scene,emptyData,scene==none?"unchanged":scene==types?"types":"positions");
        RealityMod.LOGGER.info("PEEK_CAPTURE_FOLLOWUP_PASS comparisons={} full_snapshots={} fallback_pairs={} checked_cells={} states_light_sources_and_fallback=true",
                comparisons,fullSnapshots,comparisons-fullSnapshots,fullSnapshots*8000);
    }
    private static boolean compare(BlockPos origin,PeekSceneSnapshot scene,Object emptyData) {
        var before=PeekSodiumCaptureBeforeSmoke.capture(origin,scene,emptyData);
        var after=PeekSodiumCapture.capture(origin,scene,emptyData);
        if(before==null||after==null){if(before!=null||after!=null)throw new AssertionError("Capture fallback changed");return false;}
        if(!before.sources().equals(after.sources()))throw new AssertionError("Invalidation sources changed");
        for(var p:BlockPos.betweenClosed(origin.offset(-2,-2,-2),origin.offset(17,17,17))) {
            if(before.section().state(p.getX(),p.getY(),p.getZ())!=after.section().state(p.getX(),p.getY(),p.getZ()))
                throw new AssertionError("Captured state differs at "+p);
            for(var layer:LightLayer.values())if(before.section().brightness(layer,p)!=after.section().brightness(layer,p))
                throw new AssertionError("Captured light differs at "+p);
        }
        return true;
    }
    private static double measure(BlockPos origin,PeekSceneSnapshot scene,Object data,boolean optimized,int count) {
        long start=System.nanoTime();
        for(int i=0;i<count;i++)consumed=optimized?PeekSodiumCapture.capture(origin,scene,data):PeekSodiumCaptureBeforeSmoke.capture(origin,scene,data);
        return (System.nanoTime()-start)/(double)count;
    }
    private static void benchmark(BlockPos origin,PeekSceneSnapshot scene,Object data,String label) {
        if(PeekSodiumCapture.capture(origin,scene,data)==null)throw new AssertionError("Benchmark must capture real content");
        for(int i=0;i<4;i++){measure(origin,scene,data,false,16);measure(origin,scene,data,true,16);}
        for(int i=0;i<7;i++){
            double before,after;
            if((i&1)==0){before=measure(origin,scene,data,false,32);after=measure(origin,scene,data,true,32);}
            else{after=measure(origin,scene,data,true,32);before=measure(origin,scene,data,false,32);}
            RealityMod.LOGGER.info("PEEK_CAPTURE_BENCH scene={} round={} beforeNs={} afterNs={} operations=32",label,i,before,after);
        }
    }
}
