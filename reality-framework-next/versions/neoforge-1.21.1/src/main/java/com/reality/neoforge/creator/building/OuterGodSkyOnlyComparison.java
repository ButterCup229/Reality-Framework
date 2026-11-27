package com.reality.neoforge.creator.building;

import com.google.gson.GsonBuilder;
import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.client.render.block.PreparedSkyLight;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.lighting.*;
import net.minecraft.world.level.material.FluidState;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Paired standalone SKY passes on final client geometry. The private input keeps
 * native publication local; no game placements, BLOCK solver or mesh callbacks. */
final class OuterGodSkyOnlyComparison {
    record Column(LevelChunk chunk,ChunkSkyLightSources sources) implements LightChunk {
        public int getMinBuildHeight(){return chunk.getMinBuildHeight();}
        public int getHeight(){return chunk.getHeight();}
        public ChunkSkyLightSources getSkyLightSources(){return sources;}
        public BlockState getBlockState(BlockPos p){return chunk.getBlockState(p);}
        public FluidState getFluidState(BlockPos p){return chunk.getFluidState(p);}
        public BlockEntity getBlockEntity(BlockPos p){return chunk.getBlockEntity(p);}
        public void findBlockLightSources(java.util.function.BiConsumer<BlockPos,BlockState> visitor){throw new AssertionError("BLOCK in SKY-only pass");}
    }
    static final class Inputs implements PreparedSkyLight.Probe {
        final Long2ObjectLinkedOpenHashMap<Column> columns=new Long2ObjectLinkedOpenHashMap<>();
        final ClientLevel level;long storage,publication;
        Inputs(ClientLevel level){this.level=level;}
        public LightChunk getChunkForLighting(int x,int z){return columns.get(ChunkPos.asLong(x,z));}
        public BlockGetter getLevel(){return level;}
        public void recordSkyStorage(boolean publish,long ns){if(publish)publication+=ns;else storage+=ns;}
    }
    static Inputs collect(ClientLevel level,BuildingScene.Box box,List<ChunkPos> targets) {
        if(!level.dimensionType().hasSkyLight())throw new AssertionError("Missing SKY channel for isolated test");
        var inputs=new Inputs(level);
        for(int x=(box.min().x()>>4)-1;x<=(box.max().x()>>4)+1;x++)
            for(int z=(box.min().z()>>4)-1;z<=(box.max().z()>>4)+1;z++){
                var chunk=level.getChunkSource().getChunkNow(x,z);
                if(chunk==null)throw new AssertionError("Missing actual sky fixture column "+x+","+z);
                inputs.columns.put(chunk.getPos().toLong(),new Column(chunk,new ChunkSkyLightSources(level)));
                if(x>=(box.min().x()>>4)&&x<=(box.max().x()>>4)&&z>=(box.min().z()>>4)&&z<=(box.max().z()>>4))targets.add(chunk.getPos());
            }
        return inputs;
    }
    static void check(ClientLevel level,BuildingScene.Box box,int trial,Path output)throws IOException {
        if(trial<0)return;
        var targets=new ArrayList<ChunkPos>();
        var inputs=collect(level,box,targets);
        long start=System.nanoTime();for(var c:inputs.columns.values())c.sources.fillFrom(c.chunk);
        double scan=(System.nanoTime()-start)/1e6;int entranceErrors=0,open=0;long read=System.nanoTime();
        for(var c:inputs.columns.values())for(int z=0;z<16;z++)for(int x=0;x<16;x++){
            int h=c.sources.getLowestSourceY(x,z);if(h==Integer.MIN_VALUE)open++;
            if(h!=c.chunk.getSkyLightSources().getLowestSourceY(x,z))entranceErrors++;
        }
        double compareMs=(System.nanoTime()-read)/1e6;
        var runs=new ArrayList<Map<String,Object>>();long slots=0,implicit=0,different=0,topology=0;
        for(int round=0;round<2;round++){
            LevelLightEngine vanilla=null,fast=null;
            for(int step=0;step<2;step++){
                boolean bulk=(step+round)%2==1;
                long begin=System.nanoTime();var engine=new LevelLightEngine(inputs,false,true);
                var sky=engine.getLayerListener(LightLayer.SKY);
                for(var c:inputs.columns.values())for(int i=0;i<c.chunk.getSectionsCount();i++)if(!c.chunk.getSection(i).hasOnlyAir())
                    sky.updateSectionStatus(SectionPos.of(c.chunk.getPos(),c.chunk.getSectionYFromSectionIndex(i)),false);
                sky.runLightUpdates();long ready=System.nanoTime();inputs.storage=0;inputs.publication=0;
                var work=new PreparedSkyLight.Counts();
                var seed=bulk?PreparedSkyLight.attach(inputs,sky,engine.getMinLightSection(),engine.getMaxLightSection(),work):null;
                if(bulk&&seed==null)throw new AssertionError("SKY seed not attached to RF input");
                for(var c:inputs.columns.values()){
                    if(bulk)seed.seed(c.chunk.getPos());else sky.propagateLightSources(c.chunk.getPos());
                }
                long seeded=System.nanoTime();int entries=0;do{entries+=sky.runLightUpdates();}while(sky.hasLightWork());
                long done=System.nanoTime();
                var times=new LinkedHashMap<String,Object>();
                times.put("round",round);times.put("mode",bulk?"batchedDirectSky":"native");times.put("columns",inputs.columns.size());
                times.put("topologyMs",(ready-begin)/1e6);times.put("directAndQueueMs",(seeded-ready)/1e6);
                times.put("propagationMs",(done-seeded-inputs.storage-inputs.publication)/1e6);
                times.put("storageMs",inputs.storage/1e6);times.put("publicationMs",inputs.publication/1e6);
                times.put("totalMs",(done-begin)/1e6);times.put("propagationEntries",entries);if(bulk)times.put("work",work);
                runs.add(times);if(bulk)fast=engine;else vanilla=engine;
            }
            var a=vanilla.getLayerListener(LightLayer.SKY);var b=fast.getLayerListener(LightLayer.SKY);
            var pos=new BlockPos.MutableBlockPos();
            for(var column:targets)for(int sy=vanilla.getMinLightSection();sy<vanilla.getMaxLightSection();sy++){
                slots++;var at=SectionPos.of(column,sy);var left=a.getDataLayerData(at);var right=b.getDataLayerData(at);
                if((left==null)!=(right==null)){topology++;continue;}
                if(left==null){
                    for(int z=0;z<16;z++)for(int x=0;x<16;x++){
                        pos.set(at.minBlockX()+x,at.minBlockY(),at.minBlockZ()+z);implicit++;
                        if(a.getLightValue(pos)!=b.getLightValue(pos))different++;
                    }
                }else different+=OuterGodBlockOnlyComparison.differences(left,right);
            }
        }
        var record=new LinkedHashMap<String,Object>();
        record.put("trial",trial);record.put("block",false);record.put("placementsDuringTiming",0);record.put("targetColumns",targets.size());
        record.put("sourceRays",inputs.columns.size()*256);record.put("openToBottom",open);
        record.put("freshEntranceScanMs",scan);record.put("compareAgainstCurrentEntrancesMs",compareMs);record.put("entranceDifferences",entranceErrors);
        record.put("checkedSlotsBothRounds",slots);record.put("implicitRayChecks",implicit);record.put("differentBrightness",different);
        record.put("differentTopology",topology);record.put("runs",runs);
        Files.writeString(output.resolve("sky-only-"+trial+".json"),new GsonBuilder().setPrettyPrinting().create().toJson(record));
        if(different!=0||topology!=0||entranceErrors!=0)throw new AssertionError("SKY independent reference mismatch: "+different+" "+topology+" "+entranceErrors);
    }
}
