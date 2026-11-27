package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.*;
import com.google.gson.GsonBuilder;
import java.lang.ref.*;
import java.nio.file.*;
import java.util.*;
import java.lang.management.ManagementFactory;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

/** Opt-in full production catalog load on an explicitly marked copy, never a live save. */
class BuildingCatalogMemoryProbeTest {
    static long used(){return Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory();}
    static void collect()throws Exception{System.gc();Thread.sleep(150);System.gc();Thread.sleep(150);}
    @Test void currentCatalogRetainedHeap()throws Exception{
        String fixture=System.getenv("RF_BUILDING_MEMORY_FIXTURE");assumeTrue(fixture!=null,"Explicit isolated catalog only");
        Path root=Path.of(fixture).toRealPath();assertTrue(root.toString().contains("deliverables"));assertTrue(Files.isRegularFile(root.resolve("memory-fixture.marker")));
        var rows=new ArrayList<Map<String,Object>>();BuildingDecodedCache.clear();BuildingDecodedCache.budget(64L<<20);
        for(int round=0;round<3;round++){
            collect();long before=used(),start=System.nanoTime();
            var store=BuildingSceneStore.open(root,p->new BuildingHybridStorage(p,BuildingMcaDeltas::new));double ms=(System.nanoTime()-start)/1e6;
            var scenes=new ArrayList<Map<String,Object>>();
            for(var e:store.all()){
                var d=e.draft();var cards=new LinkedHashMap<String,Integer>();cards.put("base",d.base().size());d.states().forEach((id,cells)->cards.put(id,cells.size()));
                scenes.add(Map.of("name",d.config().name(),"originalCells",d.original().size(),"cards",cards,"enabled",e.enabled(),"published",e.published()!=null));
            }
            collect();long retained=used();Reference.reachabilityFence(store);var weak=new WeakReference<>(store);store.close();store=null;collect();
            var row=new LinkedHashMap<String,Object>();row.put("round",round);row.put("loadMs",ms);row.put("beforeBytes",before);row.put("retainedJvmBytes",retained);row.put("incrementBytes",retained-before);row.put("releasedJvmBytes",used());row.put("collected",weak.get()==null);row.put("scenes",scenes);rows.add(row);
            assertNull(weak.get(),"closed catalog must not remain rooted");
        }
        var switches=new ArrayList<Map<String,Object>>();var scope=new LinkedHashMap<String,Object>();
        try(var store=BuildingSceneStore.open(root,p->new BuildingHybridStorage(p,BuildingMcaDeltas::new))){
            var recording=store.all().iterator().next().draft();
            String card=recording.states().entrySet().stream().max(Comparator.comparingInt(e->e.getValue().size())).orElseThrow().getKey();
            scope.put("cardId",card);scope.put("name",recording.config().phases().stream().filter(p->p.id().equals(card)).findFirst().orElseThrow().name());scope.put("box",recording.config().boxFor(card));scope.put("boxVolume",recording.config().boxFor(card).volume());scope.put("storedCells",recording.states().get(card).size());
            long air=0;for(var cell:recording.states().get(card).values())if(Set.of("minecraft:air","minecraft:cave_air","minecraft:void_air").contains(cell.block()))air++;scope.put("storedAirCells",air);
            var projections=new TreeMap<>(recording.cardProjectionSlices(card,List.of()));
            var window=new LinkedHashMap<String,BuildingScene.ProjectionSlice>();
            for(var e:projections.entrySet())if(!e.getValue().first().isEmpty()&&window.size()<512)window.put(e.getKey(),e.getValue());
            // JIT warmup, then explicitly discard decoded data. No model prewarming in production.
            consume(window);BuildingDecodedCache.clear();
            var cold=measure("cold_512_sections",window);switches.add(cold);
            var hit=measure("hit_512_sections",window);switches.add(hit);
            assertEquals(0L,hit.get("decodes"));assertEquals(cold.get("checksum"),hit.get("checksum"));
            BuildingDecodedCache.budget(0);assertEquals(0,BuildingDecodedCache.stats().retainedBytes());BuildingDecodedCache.budget(64L<<20);
            var reload=measure("evicted_reload_512_sections",window);switches.add(reload);assertEquals(cold.get("checksum"),reload.get("checksum"));
            for(int budget:List.of(16,64,128)){
                BuildingDecodedCache.clear();BuildingDecodedCache.budget((long)budget<<20);
                var first=measure("full_card_"+budget+"MiB",projections);switches.add(first);
                var again=measure("full_card_again_"+budget+"MiB",projections);switches.add(again);assertEquals(first.get("checksum"),again.get("checksum"));
                assertTrue(BuildingDecodedCache.stats().retainedBytes()<=((long)budget<<20));
            }
            BuildingDecodedCache.budget(0);collect();switches.add(Map.of("stage","after_eviction","jvmBytes",used(),"cache",BuildingDecodedCache.stats()));
        }finally{BuildingDecodedCache.clear();BuildingDecodedCache.budget(64L<<20);}
        var classes=new LinkedHashMap<String,String>();for(String name:List.of("BuildingScene","BuildingCellMap","BuildingProjectionCells"))classes.put(name,Class.forName("com.reality.common.creator.building."+name).getProtectionDomain().getCodeSource().getLocation().toString());
        Files.writeString(root.resolveSibling("catalog-memory-lazy.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("catalog",rows,"reads",switches,"scope",scope,"maxHeapBytes",Runtime.getRuntime().maxMemory(),"classes",classes)));
        for(var row:rows)System.out.println("CATALOG_MEMORY round="+row.get("round")+" retainedDelta="+row.get("incrementBytes")+" loadMs="+row.get("loadMs")+" collected="+row.get("collected"));
    }
    private static long consume(Map<String,BuildingScene.ProjectionSlice> projections){
        long checksum=0;
        for(var e:projections.entrySet()){
            var cells=e.getValue().localCells(BuildingScene.Pos.parse(e.getKey()));assertNotNull(cells);
            for(int i=0;i<cells.length;i++)if(cells[i]!=null)checksum+=((long)cells[i].block().hashCode()*31+i);
        }
        return checksum;
    }
    private static Map<String,Object> measure(String stage,Map<String,BuildingScene.ProjectionSlice> projections)throws Exception{
        collect();long before=used();var stats=BuildingDecodedCache.stats();
        var bean=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();long thread=Thread.currentThread().threadId(),allocated=bean.getThreadAllocatedBytes(thread);
        var running=new java.util.concurrent.atomic.AtomicBoolean(true);var peak=new java.util.concurrent.atomic.AtomicLong(before);
        var sampler=new Thread(()->{while(running.get()){peak.accumulateAndGet(used(),Math::max);try{Thread.sleep(2);}catch(InterruptedException ignored){return;}}},"catalog-heap-probe");sampler.setDaemon(true);sampler.start();
        long start=System.nanoTime();long checksum;double ms;
        try{checksum=consume(projections);ms=(System.nanoTime()-start)/1e6;}finally{running.set(false);sampler.join();}
        long temporary=used(),allocation=bean.getThreadAllocatedBytes(thread)-allocated;collect();var after=BuildingDecodedCache.stats();
        var row=new LinkedHashMap<String,Object>();row.put("stage",stage);row.put("sections",projections.size());row.put("ms",ms);row.put("checksum",checksum);
        row.put("decodeMs",(after.decodeNanos()-stats.decodeNanos())/1e6);row.put("decodes",after.decodes()-stats.decodes());row.put("hits",after.hits()-stats.hits());row.put("evictions",after.evictions()-stats.evictions());
        row.put("allocatedBytes",allocation);row.put("beforeJvmBytes",before);row.put("sampledPeakJvmBytes",Math.max(temporary,peak.get()));row.put("immediateJvmBytes",temporary);row.put("retainedJvmBytes",used());row.put("cache",after);
        System.out.println("CATALOG_READ "+stage+" ms="+ms+" decodeMs="+row.get("decodeMs")+" cacheBytes="+after.retainedBytes());return row;
    }
}
