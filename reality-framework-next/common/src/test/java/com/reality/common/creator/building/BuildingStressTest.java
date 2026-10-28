package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in, reproducible storage benchmark. Latencies are observations, never machine-specific assertions. */
@EnabledIfSystemProperty(named="reality.buildingStress", matches="true")
class BuildingStressTest {
    @TempDir Path directory;
    private static final BuildingScene.Cell AIR=new BuildingScene.Cell("minecraft:air");
    private static final BuildingScene.Cell STONE=new BuildingScene.Cell("minecraft:stone");
    private static final BuildingScene.Cell GLASS=new BuildingScene.Cell("minecraft:glass");
    private static final com.sun.management.ThreadMXBean THREADS=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
    private static long allocated(){return THREADS.getThreadAllocatedBytes(Thread.currentThread().threadId());}
    private static long gcMs(){return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(b->Math.max(0,b.getCollectionTime())).sum();}
    private static void report(String mode,int size,long[] samples,long bytes){
        Arrays.sort(samples);System.out.printf(Locale.ROOT,"BUILDING_STRESS mode=%s cells=%d n=%d p50_us=%.2f p95_us=%.2f max_us=%.2f allocated_bytes_per_op=%d%n",mode,size,samples.length,samples[samples.length/2]/1000d,samples[(int)Math.ceil(samples.length*.95)-1]/1000d,samples[samples.length-1]/1000d,bytes/samples.length);
    }
    private static BuildingScene.Recording seed(int width,int height){
        var box=new BuildingScene.Box(new BuildingScene.Pos(0,0,0),new BuildingScene.Pos(width-1,height-1,width-1));
        var config=new BuildingScene.Config(UUID.randomUUID().toString(),"压力测试","minecraft:overworld",box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var cells=new HashMap<String,BuildingScene.Cell>();
        for(int x=0;x<width;x++)for(int z=0;z<width;z++)for(int y=0;y<height;y++)cells.put(new BuildingScene.Pos(x,y,z).key(),AIR);
        return BuildingScene.Recording.empty(config).capture("base",cells,cells).markInitialized("base");
    }
    @Test void denseBuildingsLocalEditsAndDurability()throws Exception{
        THREADS.setThreadAllocatedMemoryEnabled(true);
        for(int width:new int[]{32,128}){
            int height=64,size=width*width*height;long gc=gcMs();
            var published=seed(width,height);String id=published.config().id();
            try(var store=new BuildingSceneStore(directory.resolve("dense-"+size))){
                long started=System.nanoTime();var row=store.publish(published,0);long initialBytes=store.lastWrite().bytes();
                System.out.printf(Locale.ROOT,"BUILDING_STRESS_INITIAL cells=%d ms=%.2f slice_bytes=%d%n",size,(System.nanoTime()-started)/1e6,initialBytes);
                var single=Map.of("1,16,1",STONE);
                // Warm edit/copy-on-write paths without timing JIT startup as sustained throughput.
                for(int i=0;i<300;i++)row=store.record(row.draft().edit("base",new BuildingScene.Pos(1,16,1),AIR,(i&1)==0?STONE:GLASS),row.revision());
                for(String mode:List.of("single","local_4x4x4","boundary_2x2x2","noop")){
                    var edits=new HashMap<String,BuildingScene.Cell>();
                    if(mode.equals("single")||mode.equals("noop"))edits.putAll(single);
                    else {int start=mode.startsWith("local")?4:15,n=mode.startsWith("local")?4:2;
                        for(int x=start;x<start+n;x++)for(int z=start;z<start+n;z++)for(int y=start;y<start+n;y++)edits.put(new BuildingScene.Pos(x,y,z).key(),STONE);}
                    var actual=new HashMap<String,BuildingScene.Cell>();edits.keySet().forEach(k->actual.put(k,AIR));
                    long[] samples=new long[500];long allocation=allocated();
                    for(int i=0;i<samples.length;i++){
                        final var cell=mode.equals("noop")?STONE:(i&1)==0?STONE:GLASS;edits.replaceAll((k,v)->cell);
                        long begin=System.nanoTime();row=store.record(row.draft().capture("base",actual,edits),row.revision());samples[i]=System.nanoTime()-begin;
                    }
                    report(mode,size,samples,allocated()-allocation);store.flush();
                }
                // Measure IO separately: explicit barrier is NOT the edit/tick cost.
                for(String mode:List.of("single","boundary")){
                    long[] times=new long[6];long bytes=0;long cells=0,slices=0,manifestBytes=0;
                    for(int i=0;i<times.length;i++){
                        var changes=new HashMap<String,BuildingScene.Cell>();var actual=new HashMap<String,BuildingScene.Cell>();
                        for(int x=15;x<=(mode.equals("single")?15:16);x++)for(int y=15;y<=(mode.equals("single")?15:16);y++)for(int z=15;z<=(mode.equals("single")?15:16);z++){String key=new BuildingScene.Pos(x,y,z).key();actual.put(key,AIR);changes.put(key,(i&1)==0?STONE:GLASS);}
                        row=store.record(row.draft().capture("base",actual,changes),row.revision());long begin=System.nanoTime();store.flush();times[i]=System.nanoTime()-begin;
                        var stats=store.lastWrite();assertEquals(mode.equals("single")?1:8,stats.slices());assertEquals(stats.slices()*4096,stats.cells());bytes+=stats.bytes();cells+=stats.cells();slices+=stats.slices();manifestBytes+=Files.size(directory.resolve("dense-"+size).resolve("building-scenes").resolve(id+".json"));
                    }
                    report("flush_"+mode,size,times,0);System.out.printf("BUILDING_STRESS_IO mode=%s cells=%d avg_slices=%d avg_serialized_cells=%d avg_slice_bytes=%d avg_manifest_bytes=%d%n",mode,size,slices/times.length,cells/times.length,bytes/times.length,manifestBytes/times.length);
                }
                assertSame(published,row.published());assertEquals(AIR,published.base().get("1,16,1"));assertFalse(store.hasPendingWrites());
                started=System.nanoTime();try(var disk=new BuildingSceneStore(directory.resolve("dense-"+size))){assertEquals(row,disk.get(id));}
                System.out.printf(Locale.ROOT,"BUILDING_STRESS_RELOAD cells=%d ms=%.2f gc_ms=%d heap_used_mib=%d%n",size,(System.nanoTime()-started)/1e6,gcMs()-gc,(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())/1048576);
            }
        }
    }
    @Test void hugeSparseRangeDoesNotScaleEditsByEmptyVolume()throws Exception{
        var box=new BuildingScene.Box(new BuildingScene.Pos(-10000,0,-10000),new BuildingScene.Pos(10000,255,10000));
        var config=new BuildingScene.Config(UUID.randomUUID().toString(),"大范围稀疏","minecraft:overworld",box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        try(var store=new BuildingSceneStore(directory.resolve("sparse"))){
            var row=store.record(BuildingScene.Recording.empty(config).markInitialized("base"),0);long[] samples=new long[4096];long allocation=allocated();
            for(int i=0;i<samples.length;i++){long begin=System.nanoTime();row=store.record(row.draft().edit("base",new BuildingScene.Pos(i%16,64,i/16),AIR,STONE),row.revision());samples[i]=System.nanoTime()-begin;}
            report("sparse_burst_4096",4096,samples,allocated()-allocation);store.flush();assertEquals(4096,row.draft().base().size());assertEquals(8192,store.lastWrite().cells());
            System.out.printf("BUILDING_STRESS_SPARSE volume=%d recorded=%d bytes=%d%n",box.volume(),row.draft().base().size(),store.lastWrite().bytes());
        }
    }
}
