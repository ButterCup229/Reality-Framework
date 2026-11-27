package com.reality.neoforge.creator.building;

import com.google.gson.GsonBuilder;
import com.reality.common.creator.building.storage.BuildingPreparedPak;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.lighting.LevelLightEngine;
import java.nio.file.*;
import java.util.*;

/** Timed after placement in the isolated client. Both arms read identical frozen-in-place
 * blocks on their owner, with BLOCK-only private engines. No Sodium or live-world writes. */
final class OuterGodBlockOnlyComparison {
    private OuterGodBlockOnlyComparison(){}
    static void run(ClientLevel level,Collection<SectionPos> coverage,Long2ObjectMap<BlockLightMask> eligible,Path pak,String indexHash,Path output)throws Exception{
        var targets=new ArrayList<SectionPos>();var footprint=new LongOpenHashSet();
        for(var at:coverage){
            boolean loaded=true;
            for(int x=-1;x<=1&&loaded;x++)for(int z=-1;z<=1;z++)
                if(!level.hasChunk(at.x()+x,at.z()+z)){loaded=false;break;}
            if(!loaded)continue;
            targets.add(at);
            for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)footprint.add(ChunkPos.asLong(at.x()+x,at.z()+z));
        }
        if(targets.isEmpty()||eligible.isEmpty())throw new AssertionError("Missing fixed geometry for whole-card test");
        var runs=new ArrayList<Map<String,Object>>();
        long earlyChecked=0,earlyErrors=0;
        for(int round=0;round<2;round++){
            LevelLightEngine baseline=null,remaining=null,display=null;Long2ObjectMap<DataLayer> frames=null,frozen=null,early=null;
            for(int pass=0;pass<2;pass++){
                boolean prepared=(pass+round)%2==1;
                var times=new LinkedHashMap<String,Double>();int mounted=0;
                if(prepared){
                    // A player's existing light-storage topology is already available
                    // when a section is committed. Prepare this independent target off-clock.
                    // ClientChunkCache forwards onLightUpdate to Sodium. A private
                    // LightChunkGetter reads the same chunks and keeps notifications local.
                    display=new LevelLightEngine(new LightChunkGetter(){
                        public LightChunk getChunkForLighting(int x,int z){return level.getChunkSource().getChunkNow(x,z);}
                        public BlockGetter getLevel(){return level;}
                    },true,false);
                    for(long key:footprint){
                        var chunk=level.getChunkSource().getChunkNow(ChunkPos.getX(key),ChunkPos.getZ(key));
                        for(int i=0;i<chunk.getSectionsCount();i++)if(!chunk.getSection(i).hasOnlyAir())
                            display.updateSectionStatus(SectionPos.of(chunk.getPos(),chunk.getSectionYFromSectionIndex(i)),false);
                    }
                    display.runLightUpdates();long start=System.nanoTime();
                    var masks=new Long2ObjectOpenHashMap<BlockLightMask>();var mixed=new Long2ObjectOpenHashMap<DataLayer>();
                    frames=new Long2ObjectOpenHashMap<>();frozen=new Long2ObjectOpenHashMap<>();early=new Long2ObjectOpenHashMap<>();
                    try(var file=new BuildingPreparedPak(pak)){
                        var selected=BuildingBlockLightIndex.read(file,indexHash).entries().stream().filter(row->eligible.containsKey(row.section())).toList();
                        var bytes=file.read(selected.stream().map(BuildingBlockLightIndex.Entry::frame).toList());
                        for(var row:selected){
                            byte[] data=bytes.get(row.frame());
                            var ready=data.length==1?new DataLayer(data[0]):new DataLayer(data);
                            frozen.put(row.section(),ready);
                            var mask=eligible.get(row.section());
                            if(mask==BlockLightMask.ALL)frames.put(row.section(),ready);
                            else{masks.put(row.section(),mask);mixed.put(row.section(),ready);}
                        }
                    }
                    long read=System.nanoTime();
                    for(var row:frozen.long2ObjectEntrySet()){
                        var mask=eligible.get(row.getLongKey());
                        var old=display.getLayerListener(LightLayer.BLOCK).getDataLayerData(SectionPos.of(row.getLongKey()));
                        if(old!=null)early.put(row.getLongKey(),mask.apply(old,row.getValue()));
                    }
                    mounted=PreparedBlockLightPropagation.install(display,early);
                    times.put("pakReadMs",(read-start)/1e6);times.put("directInstallMs",(System.nanoTime()-read)/1e6);
                    // Keep the arrays actually observed before starting the live-boundary pass.
                    for(var row:early.long2ObjectEntrySet())
                        row.setValue(display.getLayerListener(LightLayer.BLOCK).getDataLayerData(SectionPos.of(row.getLongKey())));
                    remaining=OuterGodIndependentLightSmoke.fromCurrentBlocks(level,footprint,false,frames,masks,mixed,times).engine();
                    long mergeStart=System.nanoTime();
                    var mixedResults=new Long2ObjectOpenHashMap<DataLayer>();
                    for(var entry:eligible.long2ObjectEntrySet()){
                        if(entry.getValue()==BlockLightMask.ALL)continue;
                        var at=SectionPos.of(entry.getLongKey());
                        var live=remaining.getLayerListener(LightLayer.BLOCK).getDataLayerData(at);
                        var initial=early.get(entry.getLongKey());
                        if(live!=null&&initial!=null)mixedResults.put(entry.getLongKey(),entry.getValue().apply(live,initial));
                    }
                    PreparedBlockLightPropagation.install(display,mixedResults);
                    times.put("publishMixedMs",(System.nanoTime()-mergeStart)/1e6);
                }else{
                    baseline=OuterGodIndependentLightSmoke.fromCurrentBlocks(level,footprint,false,Long2ObjectMaps.emptyMap(),times).engine();
                }
                // Serial sum is conservative. Mixed-game overlap is measured in its own run.
                times.put("serialTotalMs",times.get("solverMs")+times.getOrDefault("pakReadMs",0d)+times.getOrDefault("directInstallMs",0d)+times.getOrDefault("publishMixedMs",0d));
                runs.add(Map.of("round",round,"mode",prepared?"pak":"native","stages",times,"mountedArrays",mounted));
            }
            long different=0,topology=0;
            for(var at:targets){
                var expected=baseline.getLayerListener(LightLayer.BLOCK).getDataLayerData(at);
                var mask=eligible.get(at.asLong());
                var installed=display.getLayerListener(LightLayer.BLOCK).getDataLayerData(at);
                var actual=remaining.getLayerListener(LightLayer.BLOCK).getDataLayerData(at);
                if(mask!=null){
                    earlyChecked+=mask.count();
                    var a=expected==null?new DataLayer():expected;
                    var beforeLive=early.get(at.asLong());
                    var b=beforeLive==null?new DataLayer():beforeLive;
                    earlyErrors+=differences(a,mask.apply(a,b));
                    if(mask==BlockLightMask.ALL||actual!=null)actual=installed;
                }
                if((expected==null)!=(actual==null))topology++;
                different+=differences(expected,actual);
            }
            if(different!=0||topology!=0||earlyErrors!=0)throw new AssertionError("Whole-card block light differs "+different+" cells, "+topology+" slots, early cells "+earlyErrors);
        }
        var report=new LinkedHashMap<String,Object>(Map.of("sky",false,"placementsDuringTiming",0,"availableSections",targets.size(),"totalCovered",coverage.size(),
                "eligibleSections",eligible.size(),"checkedCellsPerRound",4096L*targets.size(),"differentCells",0,"differentTopology",0,"runs",runs));
        report.put("directCheckedBothRounds",earlyChecked);report.put("directErrors",earlyErrors);
        report.put("mixedNativeSections",eligible.values().stream().filter(m->m!=BlockLightMask.ALL).count());
        Files.writeString(output,new GsonBuilder().setPrettyPrinting().create().toJson(report));
    }
    static int differences(DataLayer a,DataLayer b){
        if(a==b)return 0;
        boolean fixedA=a==null||a.isDefinitelyHomogenous(),fixedB=b==null||b.isDefinitelyHomogenous();
        int va=fixedA&&a!=null?a.get(0,0,0):0,vb=fixedB&&b!=null?b.get(0,0,0):0;
        if(fixedA&&fixedB)return va==vb?0:4096;
        byte[] left=fixedA?null:a.getData(),right=fixedB?null:b.getData();
        if(!fixedA&&!fixedB&&Arrays.equals(left,right))return 0;
        int differences=0;
        for(int i=0;i<2048;i++){
            int xor=(fixedA?va*17:left[i])^(fixedB?vb*17:right[i]);
            if((xor&15)!=0)differences++;if((xor&240)!=0)differences++;
        }
        return differences;
    }
}
