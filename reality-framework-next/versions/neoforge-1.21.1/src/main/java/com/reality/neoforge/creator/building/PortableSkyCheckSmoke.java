package com.reality.neoforge.creator.building;

import com.reality.neoforge.client.render.block.PortableSkyReplay;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.lighting.*;
import java.util.*;
import java.util.function.LongToIntFunction;

/** Isolated SKY oracle on fixed geometry. Neither engine can call into BLOCK light
 * or the game's published layers. Checks native implicit layers as well as arrays. */
final class PortableSkyCheckSmoke {
    private record Run(LevelLightEngine engine, double ms, int nativeSeeds, PortableSkyReplay plan) {}
    static void actual(net.minecraft.client.multiplayer.ClientLevel level,
                       com.reality.common.creator.building.BuildingScene.Box box,int leg,java.nio.file.Path report) throws java.io.IOException {
        var targets=new ArrayList<ChunkPos>();
        var input=OuterGodSkyOnlyComparison.collect(level,box,targets);
        var chunks=new HashMap<Long,ChunkAccess>();var keys=new LongOpenHashSet();
        for(var row:input.columns.long2ObjectEntrySet()){
            var column=row.getValue();column.sources().fillFrom(column.chunk());chunks.put(row.getLongKey(),column.chunk());
        }
        for(var target:targets)keys.add(target.toLong());
        var runs=new ArrayList<Map<String,Object>>();
        for(boolean reverse:new boolean[]{false,true})
            runs.add(check(input,chunks,keys,com.reality.neoforge.client.refresh.ClientBuildingSchedule::skyProof,reverse));
        java.nio.file.Files.writeString(report.resolve("portable-sky-fixed-"+leg+".json"),
                new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(runs));
        if(leg==0 && (int)runs.getFirst().get("dark")==0)throw new AssertionError("Real model did not exercise its prepared SKY index");
    }
    private static Run solve(LightChunkGetter input, Map<Long,? extends ChunkAccess> columns,
                             LongSet targets, LongToIntFunction proofs) {
        long start = System.nanoTime();
        var engine = new LevelLightEngine(input,false,true);
        var sky = engine.getLayerListener(LightLayer.SKY);
        for (var chunk : columns.values()) for(int i=0;i<chunk.getSectionsCount();i++)
            if (!chunk.getSection(i).hasOnlyAir())
                sky.updateSectionStatus(SectionPos.of(chunk.getPos(),chunk.getSectionYFromSectionIndex(i)),false);
        sky.runLightUpdates();
        var rays = new Long2ObjectOpenHashMap<int[]>();
        var geometry = new PortableSkyReplay.Geometry(){
            public int proof(long key){ return proofs.applyAsInt(key); }
            public int[] sources(int x,int z){
                var chunk=input.getChunkForLighting(x,z);if(chunk==null)return null;
                return rays.computeIfAbsent(ChunkPos.asLong(x,z),k->{
                    var values=new int[256];var sources=chunk.getSkyLightSources();
                    for(int zz=0;zz<16;zz++)for(int xx=0;xx<16;xx++)values[xx+16*zz]=sources.getLowestSourceY(xx,zz);
                    return values;
                });
            }
            public boolean sealed(int cx,int y,int cz){
                var c=columns.get(ChunkPos.asLong(cx,cz));
                int i=c.getSectionIndexFromSectionY(y);
                if(i<0||i>=c.getSectionsCount())return false;
                var section=c.getSection(i);
                return PortableDarkSky.sealed((x,dy,z)->PortableDarkSky.opaque(section.getBlockState(x,dy,z)));
            }
        };
        boolean hasProof=false;
        if(proofs!=null)outer: for(long column:targets)for(int y=engine.getMinLightSection();y<engine.getMaxLightSection();y++){
            if(proofs.applyAsInt(SectionPos.asLong(ChunkPos.getX(column),y,ChunkPos.getZ(column)))!=0){hasProof=true;break outer;}
        }
        var plan=hasProof?PortableSkyReplay.classify(geometry,targets,engine.getMinLightSection(),engine.getMaxLightSection(),sky):null;
        var seed=plan!=null && plan.dark>0 ? com.reality.neoforge.client.render.block.PreparedSkyLight.attach(
                (com.reality.neoforge.client.render.block.PreparedSkyLight.Inputs)input,sky,engine.getMinLightSection(),engine.getMaxLightSection(),null):null;
        int seeds=0;
        for(long key:columns.keySet())if(plan==null||plan.needsInput(key)){
            if(seed==null)sky.propagateLightSources(new ChunkPos(key));else seed.seed(new ChunkPos(key),plan.inputSlices(key));
            seeds++;
        }
        do { sky.runLightUpdates(); } while(sky.hasLightWork());
        if(plan!=null){
            for(long key:targets){
                var column=new ChunkPos(key);
                for(int y=engine.getMinLightSection();y<engine.getMaxLightSection();y++){
                    var at=SectionPos.of(column,y);int v=plan.value(at.asLong());
                    if(v>=0)engine.queueSectionData(LightLayer.SKY,at,new DataLayer(v));
                }
            }
            do { sky.runLightUpdates(); } while(sky.hasLightWork());
        }
        return new Run(engine,(System.nanoTime()-start)/1e6,seeds,plan);
    }

    static Map<String,Object> check(LightChunkGetter input,Map<Long,? extends ChunkAccess> columns,LongSet targets,
                                    LongToIntFunction flags,boolean reverse) {
        Run nativeSky, portable;
        if(reverse){portable=solve(input,columns,targets,flags);nativeSky=solve(input,columns,targets,null);}
        else {nativeSky=solve(input,columns,targets,null);portable=solve(input,columns,targets,flags);}
        var a=nativeSky.engine.getLayerListener(LightLayer.SKY);var b=portable.engine.getLayerListener(LightLayer.SKY);
        long slots=0,nibbles=0,implicit=0,different=0,topology=0;
        var pos=new BlockPos.MutableBlockPos();String first="";
        for(long k:targets)for(int y=nativeSky.engine.getMinLightSection();y<nativeSky.engine.getMaxLightSection();y++){
            var at=SectionPos.of(new ChunkPos(k),y);var left=a.getDataLayerData(at);var right=b.getDataLayerData(at);
            slots++;
            if((left==null)!=(right==null)){topology++;if(first.isEmpty())first=at.toString();continue;}
            if(left!=null){
                // Check storage bytes and a published brightness independently.
                nibbles+=4096;long diff=OuterGodBlockOnlyComparison.differences(left,right);
                if(diff>0 && first.isEmpty())first=at.toString();different+=diff;
                pos.set(at.minBlockX()+8,at.minBlockY()+8,at.minBlockZ()+8);
                if(a.getLightValue(pos)!=b.getLightValue(pos))different++;
            }else{
                for(int dz=0;dz<16;dz++)for(int dx=0;dx<16;dx++){
                    pos.set(at.minBlockX()+dx,at.minBlockY(),at.minBlockZ()+dz);implicit++;
                    if(a.getLightValue(pos)!=b.getLightValue(pos)){different++;if(first.isEmpty())first=pos.toString();}
                }
            }
        }
        var report=new LinkedHashMap<String,Object>();
        report.put("nativeMs",nativeSky.ms);report.put("portableMs",portable.ms);
        report.put("nativeInputColumns",nativeSky.nativeSeeds);report.put("portableInputColumns",portable.nativeSeeds);
        var plan=portable.plan;
        report.put("candidates",plan==null?0:plan.candidates);report.put("dark",plan==null?0:plan.dark);
        report.put("invalidated",plan==null?0:plan.rejected);report.put("completeColumns",plan==null?0:plan.fullColumns);
        report.put("testedSections",slots);report.put("explicitNibbles",nibbles);report.put("implicitRays",implicit);
        report.put("brightnessDifferences",different);report.put("topologyDifferences",topology);
        if(different!=0||topology!=0)throw new AssertionError("Portable sky mismatch "+first+" "+report);
        return report;
    }
}
