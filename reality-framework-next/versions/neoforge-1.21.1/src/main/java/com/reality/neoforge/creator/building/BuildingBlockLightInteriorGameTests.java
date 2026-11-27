package com.reality.neoforge.creator.building;

import com.google.gson.GsonBuilder;
import com.reality.common.creator.building.storage.BuildingPreparedPak;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.lighting.*;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.ticks.ProtoChunkTicks;
import net.neoforged.neoforge.gametest.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BiConsumer;

/** Dedicated-server fixture. World construction, geometry edits and verification take
 * place outside the timers. Only the private block-light engine exists in each solve. */
@GameTestHolder("reality_block_ring_qa")
@PrefixGameTestTemplate(false)
public final class BuildingBlockLightInteriorGameTests {
    private static final BlockState AIR=Blocks.AIR.defaultBlockState();
    private static final SectionPos HIGH=SectionPos.of(3,4,4);
    private static boolean owned(SectionPos s){return s.x()>=0&&s.x()<8&&s.y()>=0&&s.y()<8&&s.z()>=0&&s.z()<8;}
    private static final class Area implements LightChunkGetter,BlockGetter {
        final Long2ObjectMap<ProtoChunk> chunks=new Long2ObjectOpenHashMap<>();
        final Long2ObjectMap<LightChunk> views=new Long2ObjectOpenHashMap<>();
        LongSet skip=LongSets.EMPTY_SET;Long2ObjectMap<BlockLightMask> partial=Long2ObjectMaps.emptyMap();long enumerated,skippedCells;
        Area(Registry<Biome> biomes,boolean overlay){
            for(int x=-1;x<=8;x++)for(int z=-1;z<=8;z++){
                var sections=new LevelChunkSection[8];
                for(int y=0;y<8;y++){
                    var section=new LevelChunkSection(biomes);
                    var s=SectionPos.of(x,y,z);
                    if(owned(s)){
                        for(int u=0;u<16;u++)for(int v=0;v<16;v++)if((u+v)%7!=0)section.setBlockState(u,0,v,Blocks.STONE.defaultBlockState());
                        if((x+y+z)%2==0)section.setBlockState(15,7,8,Blocks.GLOWSTONE.defaultBlockState());
                        // A higher card only replaces two cells in its section.
                        if(s.equals(HIGH)){
                            section.setBlockState(0,15,0,overlay?AIR:Blocks.GLOWSTONE.defaultBlockState());
                            section.setBlockState(15,1,15,overlay?Blocks.GLOWSTONE.defaultBlockState():AIR);
                        }
                    }else if(overlay&&x==-1&&z==3&&y==3)section.setBlockState(15,5,8,Blocks.GLOWSTONE.defaultBlockState());
                    sections[y]=section;
                }
                var cp=new ChunkPos(x,z);
                var chunk=new ProtoChunk(cp,UpgradeData.EMPTY,sections,new ProtoChunkTicks<>(),new ProtoChunkTicks<>(),this,biomes,null);
                chunks.put(cp.toLong(),chunk);
                views.put(cp.toLong(),new LightChunk(){
                    public BlockState getBlockState(BlockPos p){return chunk.getBlockState(p);}
                    public FluidState getFluidState(BlockPos p){return chunk.getFluidState(p);}
                    public BlockEntity getBlockEntity(BlockPos p){return null;}
                    public int getHeight(){return 128;}public int getMinBuildHeight(){return 0;}
                    public ChunkSkyLightSources getSkyLightSources(){throw new AssertionError("Sky queried in block-only run");}
                    public void findBlockLightSources(BiConsumer<BlockPos,BlockState> visitor){
                        if(skip.isEmpty()&&partial.isEmpty()){
                            chunk.findBlockLightSources((p,state)->{enumerated++;visitor.accept(p,state);});
                            return;
                        }
                        var pos=new BlockPos.MutableBlockPos();
                        for(int i=0;i<8;i++){
                            long key=SectionPos.asLong(cp.x,i,cp.z);if(skip.contains(key))continue;
                            var mask=partial.get(key);
                            var section=chunk.getSection(i);
                            if(!section.maybeHas(s->s.hasDynamicLightEmission()||s.getLightEmission(EmptyBlockGetter.INSTANCE,BlockPos.ZERO)!=0))continue;
                            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
                                if(mask!=null&&mask.includes((y<<8)|(z<<4)|x)){skippedCells++;continue;}
                                pos.set(cp.getMinBlockX()+x,(i<<4)+y,cp.getMinBlockZ()+z);
                                var state=section.getBlockState(x,y,z);
                                if(state.getLightEmission(chunk,pos)!=0){enumerated++;visitor.accept(pos,state);}
                            }
                        }
                    }
                });
            }
        }
        public int getHeight(){return 128;}public int getMinBuildHeight(){return 0;}
        public BlockGetter getLevel(){return this;}
        public LightChunk getChunkForLighting(int x,int z){return views.get(ChunkPos.asLong(x,z));}
        public BlockEntity getBlockEntity(BlockPos p){throw new AssertionError("Unexpected block entity");}
        public BlockState getBlockState(BlockPos p){var c=chunks.get(ChunkPos.asLong(p));return c==null?AIR:c.getBlockState(p);}
        public FluidState getFluidState(BlockPos p){return getBlockState(p).getFluidState();}
    }
    private record Solved(LevelLightEngine engine,double millis,long sources,int interfaceChecks,Map<String,Double> stages){}
    private static LevelLightEngine emptyEngine(Area area){
        var engine=new LevelLightEngine(area,true,false);
        for(var chunk:area.chunks.values())for(int i=0;i<8;i++)if(!chunk.getSection(i).hasOnlyAir())
            engine.updateSectionStatus(SectionPos.of(chunk.getPos(),i),false);
        engine.runLightUpdates();
        return engine;
    }
    private static Solved solve(Area area,Long2ObjectMap<DataLayer> seeds){
        return solve(area,seeds,Long2ObjectMaps.emptyMap(),Long2ObjectMaps.emptyMap());
    }
    private static Solved solve(Area area,Long2ObjectMap<DataLayer> seeds,Long2ObjectMap<BlockLightMask> partial,Long2ObjectMap<DataLayer> mixed){
        long start=System.nanoTime();area.skip=seeds.keySet();area.partial=partial;area.enumerated=0;area.skippedCells=0;
        var engine=emptyEngine(area);
        long ready=System.nanoTime();
        if(partial.isEmpty())PreparedBlockLightPropagation.install(engine,seeds);
        long mounted=System.nanoTime();
        int checks=partial.isEmpty()?PreparedBlockLightPropagation.checkInterfaces(engine,seeds):PreparedBlockLightPropagation.seedForLiveNeighbors(engine,seeds,partial,mixed);
        long seams=System.nanoTime();
        for(var chunk:area.chunks.values())engine.propagateLightSources(chunk.getPos());
        long sources=System.nanoTime();
        do{engine.runLightUpdates();}while(engine.hasLightWork());
        long done=System.nanoTime();
        return new Solved(engine,(done-start)/1e6,area.enumerated,checks,Map.of(
                "topology",(ready-start)/1e6,"directInstall",(mounted-ready)/1e6,
                "interfaceEnqueue",(seams-mounted)/1e6,"remainingSourceSubmit",(sources-seams)/1e6,
                "nativeDrainAndPublish",(done-sources)/1e6));
    }
    private static int differences(LevelLightEngine a,LevelLightEngine b,Collection<SectionPos> cells){
        var left=a.getLayerListener(LightLayer.BLOCK);var right=b.getLayerListener(LightLayer.BLOCK);
        var p=new BlockPos.MutableBlockPos();int errors=0;
        for(var s:cells)for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
            p.set(s.minBlockX()+x,s.minBlockY()+y,s.minBlockZ()+z);
            if(left.getLightValue(p)!=right.getLightValue(p))errors++;
        }
        return errors;
    }
    @GameTest(template="empty",timeoutTicks=1200)
    public static void fixedGeometryBlockOnly(GameTestHelper helper)throws Exception{
        var registry=helper.getLevel().registryAccess().registryOrThrow(Registries.BIOME);
        var base=new Area(registry,false);var overlay=new Area(registry,true);
        var all=new ArrayList<SectionPos>();var core=new ArrayList<SectionPos>();var seam=new ArrayList<SectionPos>();var shell=new ArrayList<SectionPos>();
        for(int x=0;x<8;x++)for(int y=0;y<8;y++)for(int z=0;z<8;z++){
            var s=SectionPos.of(x,y,z);all.add(s);
            if(!BuildingBlockLightLayout.interior(s,BuildingBlockLightInteriorGameTests::owned))shell.add(s);
            else if(BuildingBlockLightLayout.touchesOverlay(s,HIGH::equals))seam.add(s);
            else core.add(s);
        }
        if(core.size()!=189||seam.size()!=27||shell.size()!=296)throw new AssertionError("Wrong section layout");
        Path folder=System.getenv("RF_BLOCK_ONLY_REPORT")==null?Files.createTempDirectory("rf-block-ring"):
                Files.createDirectories(Path.of(System.getenv("RF_BLOCK_ONLY_REPORT")));
        var empty=new Long2ObjectOpenHashMap<DataLayer>();var cooked=solve(base,empty);
        var truth=solve(overlay,empty);
        int changedShell=differences(cooked.engine,truth.engine,shell),changedSeam=differences(cooked.engine,truth.engine,seam);
        if(changedShell==0||changedSeam==0||differences(cooked.engine,truth.engine,core)!=0)throw new AssertionError("One-section dependency proof differs");
        var contents=new HashMap<String,byte[]>();var refs=new HashMap<SectionPos,String>();var memory=new Long2ObjectOpenHashMap<DataLayer>();
        for(var s:all)if(!shell.contains(s)){
            var layer=cooked.engine.getLayerListener(LightLayer.BLOCK).getDataLayerData(s);
            byte[] raw=layer==null?new byte[2048]:layer.copy().getData();String key=BuildingPreparedPak.hash(raw);
            contents.putIfAbsent(key,raw);refs.put(s,key);
            if(!seam.contains(s))memory.put(s.asLong(),new DataLayer(raw));
        }
        var warm=solve(overlay,memory);
        // Read immediately after install, before submitting any source or boundary.
        var instant=emptyEngine(overlay);
        int directCount=PreparedBlockLightPropagation.install(instant,memory);
        int directErrors=differences(instant,truth.engine,core);
        if(directCount!=core.size()||directErrors!=0)throw new AssertionError("Pre-seam interior differs "+directErrors);
        var runtimeEdges=emptyEngine(overlay);overlay.skip=memory.keySet();
        int rimChecks=PreparedBlockLightPropagation.seedForLiveNeighbors(runtimeEdges,memory);
        for(var chunk:overlay.chunks.values())runtimeEdges.propagateLightSources(chunk.getPos());
        do{runtimeEdges.runLightUpdates();}while(runtimeEdges.hasLightWork());
        int liveErrors=differences(runtimeEdges,truth.engine,shell)+differences(runtimeEdges,truth.engine,seam);
        if(liveErrors!=0)throw new AssertionError("Boundary-only solver differs at "+liveErrors+" live cells");
        int beforePak=differences(warm.engine,truth.engine,all);
        if(beforePak!=0)throw new AssertionError("Memory-only bake differs at "+beforePak+" cells");
        var directory=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(directory)){
            out.writeInt(all.size());
            for(var s:all){
                out.writeLong(s.asLong());String frame=refs.get(s);out.writeBoolean(frame!=null);
                if(frame!=null)out.write(HexFormat.of().parseHex(frame));
            }
        }
        String directoryHash=BuildingPreparedPak.hash(directory.toByteArray());int uniqueLightFrames=contents.size();
        contents.put(directoryHash,directory.toByteArray());
        var path=folder.resolve("fixed-block.pak");BuildingPreparedPak.write(path,contents);
        var timings=new ArrayList<Map<String,Object>>();var byOrder=new LinkedHashMap<String,Object>();
        var variants=List.of("native","memory","pak");
        for(int round=0;round<3;round++)for(int step=0;step<3;step++){
            String mode=variants.get((step+round)%3);
            var seeds=mode.equals("native")?empty:memory;double read=0;
            if(mode.equals("pak")){
                var loaded=new Long2ObjectOpenHashMap<DataLayer>();
                var order=BuildingUpdateOrder.values()[round];var sorted=new ArrayList<>(core);
                sorted.sort((a,b)->order.compare(a,b,13,55,86));long start=System.nanoTime();
                try(var file=new BuildingPreparedPak(path)){
                    var persisted=new HashMap<SectionPos,String>();
                    try(var in=new DataInputStream(new ByteArrayInputStream(file.read(List.of(directoryHash)).get(directoryHash)))){
                        if(in.readInt()!=512)throw new AssertionError("Wrong PAK directory");
                        for(int k=0;k<512;k++){
                            var s=SectionPos.of(in.readLong());
                            if(in.readBoolean())persisted.put(s,HexFormat.of().formatHex(in.readNBytes(32)));
                        }
                        if(in.read()!=-1||persisted.size()!=216)throw new AssertionError("Incomplete PAK directory");
                    }
                    for(int i=0;i<sorted.size();i+=32){
                        var batch=sorted.subList(i,Math.min(i+32,sorted.size()));
                        var frames=file.read(batch.stream().map(persisted::get).toList());
                        for(var s:batch)loaded.put(s.asLong(),new DataLayer(frames.get(persisted.get(s))));
                    }
                }
                read=(System.nanoTime()-start)/1e6;seeds=loaded;
                byOrder.put(order.name(),List.of(sorted.getFirst().asLong(),sorted.getLast().asLong(),loaded.size()));
            }
            var measured=solve(overlay,seeds);int mismatch=differences(measured.engine,truth.engine,all);
            if(mismatch!=0)throw new AssertionError(mode+" differs at "+mismatch+" cells");
            timings.add(Map.of("round",round,"mode",mode,"readMs",read,"blockMs",measured.millis,"endToEndMs",measured.millis+read,
                    "sources",measured.sources,"interfaceChecks",measured.interfaceChecks,"checked",all.size()*4096,"different",mismatch,"stageMs",measured.stages));
        }
        var report=new LinkedHashMap<String,Object>();
        report.put("skyEnabled",false);report.put("placementInTimedWindow",0);report.put("shell",shell.size());report.put("overlapAndHalo",seam.size());
        report.put("unchangedInterior",core.size());report.put("changedEdgeCells",changedShell);report.put("changedOverlayCells",changedSeam);report.put("memoryOnlyDifferent",beforePak);
        report.put("cookMs",cooked.millis);report.put("pakBytes",Files.size(path));report.put("uniqueLightFrames",uniqueLightFrames);report.put("directoryHash",directoryHash);
        report.put("priorityReads",byOrder);report.put("runs",timings);
        report.put("immediateInterior",Map.of("installed",directCount,"checked",core.size()*4096,"different",directErrors,
                "sky",false,"sourcesSubmitted",0,"seamsSubmitted",0));
        report.put("boundaryOnly",Map.of("checks",rimChecks,"liveCells",(shell.size()+seam.size())*4096,"different",liveErrors));
        Files.writeString(folder.resolve("fixed-block.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=1200)
    public static void unalignedBlockLightLayer(GameTestHelper helper)throws Exception{
        var registry=helper.getLevel().registryAccess().registryOrThrow(Registries.BIOME);
        var base=new Area(registry,false);var overlay=new Area(registry,true);
        // Change an exterior light directly across an unaligned face as well as the two inner lamps.
        overlay.chunks.get(ChunkPos.asLong(0,3)).getSection(3).setBlockState(4,4,8,Blocks.GLOWSTONE.defaultBlockState());
        var bounds=new BlockLightShell(5,3,7,123,126,123);
        var high=new BlockLightShell(48,65,64,63,79,79);
        var whole=new Long2ObjectOpenHashMap<DataLayer>();
        var cooked=solve(base,whole).engine();var reference=solve(overlay,whole).engine();
        var display=emptyEngine(overlay);var all=new ArrayList<SectionPos>();
        var masks=new Long2ObjectOpenHashMap<BlockLightMask>();var prepared=new Long2ObjectOpenHashMap<DataLayer>();
        var partial=new Long2ObjectOpenHashMap<BlockLightMask>();var partLight=new Long2ObjectOpenHashMap<DataLayer>();
        int mixed=0;long directCells=0,liveCells=0,changedLive=0;
        for(int sx=0;sx<8;sx++)for(int sy=0;sy<8;sy++)for(int sz=0;sz<8;sz++){
            var at=SectionPos.of(sx,sy,sz);all.add(at);
            var mask=bounds.core(at).minus(high.withOuterRing(at));long key=at.asLong();masks.put(key,mask);
            var baked=cooked.getLayerListener(LightLayer.BLOCK).getDataLayerData(at);
            if(mask==BlockLightMask.ALL)whole.put(key,baked);
            if(mask!=BlockLightMask.NONE&&mask!=BlockLightMask.ALL){mixed++;partial.put(key,mask);partLight.put(key,baked);}
            prepared.put(key,mask.apply(new DataLayer(11),baked));
        }
        PreparedBlockLightPropagation.install(display,prepared);
        var remaining=solve(overlay,whole,partial,partLight).engine();
        if(overlay.skippedCells==0)throw new AssertionError("Mixed emitters were scanned twice");var finished=new Long2ObjectOpenHashMap<DataLayer>();
        for(var at:all){
            long k=at.asLong();var mask=masks.get(k);
            var immediately=display.getLayerListener(LightLayer.BLOCK).getDataLayerData(at);
            var truth=reference.getLayerListener(LightLayer.BLOCK).getDataLayerData(at);
            var original=cooked.getLayerListener(LightLayer.BLOCK).getDataLayerData(at);
            for(int i=0;i<4096;i++){
                int x=i&15,y=i>>>8,z=(i>>>4)&15;
                int nativeValue=truth.get(x,y,z),early=immediately.get(x,y,z);
                if(mask.includes(i)){
                    directCells++;if(early!=nativeValue)throw new AssertionError("Incorrect early BLOCK value at "+at+" nibble "+i);
                }else{
                    liveCells++;if(early!=11)throw new AssertionError("Direct install crossed live boundary at "+at+" nibble "+i);
                    if(nativeValue!=original.get(x,y,z))changedLive++;
                }
            }
            var real=remaining.getLayerListener(LightLayer.BLOCK).getDataLayerData(at);
            finished.put(k,mask.apply(real,immediately));
        }
        PreparedBlockLightPropagation.install(display,finished);
        int different=differences(display,reference,all);
        if(different!=0||mixed==0||changedLive==0)throw new AssertionError("Unaligned boundary failed "+different);
        String output=System.getenv("RF_BLOCK_ONLY_REPORT");
        if(output!=null)Files.writeString(Files.createDirectories(Path.of(output)).resolve("unaligned-block.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("sky",false,"placementDuringTest",0,"mixedNativeSections",mixed,
                        "earlyBakedCells",directCells,"earlyLiveCellsPreserved",liveCells,"actuallyChangedLiveCells",changedLive,
                        "fullyCheckedCells",4096L*all.size(),"differentCells",different,"omittedSourceChecks",overlay.skippedCells)));
        helper.succeed();
    }
}
