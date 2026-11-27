package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingHybridStorage;
import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingDiskCache;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Same Outer God sections and client-decoded endpoint. Setup and oracle checks are untimed. */
class BuildingReadCostProbeTest {
    private record Sample(SectionPos pos, List<BuildingScene.ProjectionSlice> layers, String full, String recipe) {}
    @Test void compareIdenticalStructureResults() throws Throwable {
        String fixture=System.getenv("RF_READ_COST_FIXTURE"), output=System.getenv("RF_READ_COST_OUTPUT");
        assumeTrue(fixture!=null && output!=null, "Opt-in isolated structure replay");
        Path root=Path.of(fixture).toRealPath(), out=Path.of(output).toAbsolutePath();
        assertTrue(Files.isRegularFile(root.resolve("memory-fixture.marker")));
        Files.createDirectories(out);
        var scenes=root.resolve("building-scenes");
        var store=new BuildingHybridStorage(scenes,BuildingMcaDeltas::new);
        var rec=store.read(scenes.resolve("6fe58b05-e42c-4e6e-8a82-5a847ed6f3dd.json")).draft();
        String phase="13b3b4e6-eab9-482e-9d45-256151f83ace";
        var positions=rec.projectionSlices(phase).keySet().stream().map(BuildingScene.Pos::parse).toList();
        var entries=new ArrayList<>(rec.projectionSlices(phase,positions).entrySet());
        entries.sort(Map.Entry.comparingByKey());Collections.shuffle(entries,new Random(21874));
        String existing=System.getenv("RF_READ_COST_EXISTING");
        var cacheRoot=existing==null?out.resolve("client-cache/buildings-v1"):Path.of(existing).toRealPath();
        var disk=new BuildingDiskCache(cacheRoot,"a".repeat(64),"b".repeat(64));
        var portable=new BuildingDiskCache(cacheRoot,"a".repeat(64),"b".repeat(64));
        var lookup=java.lang.invoke.MethodHandles.privateLookupIn(BuildingDiskCache.class,java.lang.invoke.MethodHandles.lookup());
        lookup.findVarHandle(BuildingDiskCache.class,"nativeReads",boolean.class).set(portable,false);
        var samples=new ArrayList<Sample>();var unique=new HashSet<String>();
        long fullBytes=0, recipeBytes=0;
        for(var entry:entries){
            var p=BuildingScene.Pos.parse(entry.getKey());var layer=entry.getValue();
            var source=layer.preparedForClient(p);
            if(source==null || source.coverage().cardinality()==4096)continue;
            assertNull(layer.prepared(),"direct compile must actually rebuild the full snapshot");
            byte[] recipe=BuildingCacheBlob.withOwnedAir(source.contents().getFirst().bytes());
            String recipeHash=BuildingCacheBlob.hash(recipe);
            if(!unique.add(recipeHash))continue;
            var pos=SectionPos.of(p.x(),p.y(),p.z());var layers=List.of(layer);
            var full=BuildingBulkSection.prepare(layers,null,pos);
            var a=BuildingCacheBlob.decode(full.bytes());var b=BuildingCacheBlob.decode(recipe);
            for(int i=0;i<4096;i++){
                assertEquals(a.state(i),b.state(i));assertEquals(a.managed(i),b.managed(i));
            }
            if(existing==null){
                disk.put(full.hash(),full.bytes());disk.put(recipeHash,recipe);
            }else{
                assertArrayEquals(full.bytes(),disk.read(full.hash()));assertArrayEquals(recipe,disk.read(recipeHash));
            }
            samples.add(new Sample(pos,layers,full.hash(),recipeHash));
            fullBytes+=full.bytes().length;recipeBytes+=recipe.length;
            if(samples.size()==1024)break;
        }
        assertEquals(1024,samples.size());
        var rows=new ArrayList<>(List.of("round,lane,sections,payload_bytes,source_ms,verify_decode_ms,total_ms,cell_checksum"));
        var lanes=List.of("recompile","cached-full","cached-recipe","portable-full","portable-recipe");
        long expected=-1;
        for(int round=0;round<=6;round++){
            Collections.shuffle(samples,new Random(104729L+round));
            for(int step=0;step<lanes.size();step++){
                String lane=lanes.get((round+step)%lanes.size());long sourceNs=0,decodeNs=0,sum=0;
                long begin=System.nanoTime();
                for(var sample:samples){
                    long start=System.nanoTime();byte[] bytes;
                    if(lane.equals("recompile")){
                        var full=BuildingBulkSection.prepare(sample.layers(),null,sample.pos());
                        assertEquals(sample.full(),full.hash());bytes=full.bytes();
                    }else{
                        var reader=lane.startsWith("portable")?portable:disk;
                        bytes=Objects.requireNonNull(reader.readEntry(lane.endsWith("full")?sample.full():sample.recipe())).content();
                    }
                    long ready=System.nanoTime();
                    if(lane.equals("recompile"))BuildingCacheBlob.verify(sample.full(),bytes);
                    var result=BuildingCacheBlob.decode(bytes);
                    sum+=result.cellCount()+result.state(128).hashCode()+result.state(2049).hashCode();
                    long end=System.nanoTime();sourceNs+=ready-start;decodeNs+=end-ready;
                }
                double total=(System.nanoTime()-begin)/1e6;
                if(expected==-1)expected=sum;else assertEquals(expected,sum);
                if(round>0)rows.add(round+","+lane+","+samples.size()+","+(lane.endsWith("recipe")?recipeBytes:fullBytes)
                        +","+sourceNs/1e6+","+decodeNs/1e6+","+total+","+sum);
            }
        }
        Files.write(out.resolve("same-sections.csv"),rows,StandardOpenOption.CREATE_NEW);
        measureOldFileOperations(cacheRoot,out,samples);
    }

    private static void measureOldFileOperations(Path cacheRoot,Path out,List<Sample> samples) throws Throwable {
        // Replay the old file acquisition on these same full, raw RFC blobs; the actual
        // ancestor checker is shared with production writes and Java-platform reads.
        var lookup=java.lang.invoke.MethodHandles.privateLookupIn(BuildingDiskCache.class,java.lang.invoke.MethodHandles.lookup());
        var check=lookup.findStatic(BuildingDiskCache.class,"checkAncestors",
                java.lang.invoke.MethodType.methodType(void.class,Path.class));
        var dir=cacheRoot.resolve("a".repeat(64)).resolve("b".repeat(64));
        var rows=new ArrayList<>(List.of("round,sections,ancestors_ms,exists_ms,open_read_close_ms,hash_ms"));
        for(int round=0;round<=3;round++){
            long ancestors=0,exists=0,read=0,hash=0;
            for(var sample:samples){
                var file=dir.resolve(sample.full()+".rfc");
                long a=System.nanoTime();check.invokeExact(dir);long b=System.nanoTime();
                assertTrue(Files.exists(file,LinkOption.NOFOLLOW_LINKS));long c=System.nanoTime();
                byte[] data;
                try(var channel=Files.newByteChannel(file,Set.of(StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS))){
                    var bytes=java.nio.ByteBuffer.allocate(Math.toIntExact(channel.size()));
                    while(bytes.hasRemaining())if(channel.read(bytes)<0)throw new java.io.EOFException();
                    data=bytes.array();
                }
                long d=System.nanoTime();BuildingCacheBlob.verify(sample.full(),data);long e=System.nanoTime();
                ancestors+=b-a;exists+=c-b;read+=d-c;hash+=e-d;
            }
            if(round>0)rows.add(round+","+samples.size()+","+ancestors/1e6+","+exists/1e6+","+read/1e6+","+hash/1e6);
        }
        Files.write(out.resolve("file-stages.csv"),rows,StandardOpenOption.CREATE_NEW);
    }
}
