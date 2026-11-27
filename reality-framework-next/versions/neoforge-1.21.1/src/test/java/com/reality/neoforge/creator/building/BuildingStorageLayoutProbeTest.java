package com.reality.neoforge.creator.building;

import com.google.gson.*;
import com.reality.common.path.SafePathAncestors;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionFileVersion;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Opt-in storage-only experiment. Uses native RegionFile but a private payload,
 * not vanilla world NBT. No world, renderer, authoring, or production store is changed.
 * The caller supplies an isolated fixture and a NEW empty output directory. */
class BuildingStorageLayoutProbeTest {
    private static final Gson JSON=new GsonBuilder().setPrettyPrinting().create();
    private static volatile long consumed;
    private static long looseRenameRetries;
    private record Slice(String ref,int layer,int x,int y,int z,byte[] bytes){}
    record Column(int layer,int x,int z){
        String name(){return layer+"/"+x+","+z;}
        String region(){return layer+"/r."+(x>>5)+"."+(z>>5)+".mca";}
        ChunkPos pos(){return new ChunkPos(x,z);}
    }
    private record Fixture(List<Slice> slices,LinkedHashMap<Column,byte[]> columns,String manifestHash){}
    private final Map<String,Object> report=new LinkedHashMap<>();
    private Path output;

    @Test @Timeout(value=10,unit=TimeUnit.MINUTES)
    void compareRealBuildingPayloadsAndNativeRegionUpdates()throws Exception{
        String reportPath=System.getenv("RF_STORAGE_PROBE_REPORT"),fixturePath=System.getenv("RF_STORAGE_PROBE_FIXTURE");
        assumeTrue(reportPath!=null&&fixturePath!=null,"Opt-in disk benchmark; not part of ordinary unit runs");
        output=Path.of(reportPath).toAbsolutePath().normalize();
        assertFalse(Files.exists(output),"Never overwrite an earlier run or a world");
        Path manifest=Path.of(fixturePath).toAbsolutePath().normalize();
        assertTrue(manifest.toString().contains("run-outer-god-benchmark"),"Use the existing disposable fixture");
        assertFalse(manifest.startsWith(output));
        assertFalse(output.startsWith(manifest.getParent()),"Output must be outside fixture storage");
        Files.createDirectories(output);
        report.put("started",java.time.Instant.now().toString());
        report.put("java",System.getProperty("java.version"));report.put("logicalProcessors",Runtime.getRuntime().availableProcessors());
        report.put("fixture",manifest.toString());
        report.put("scope","Storage only. Warm OS cache; no cache purge, Minecraft ticks, FPS, GPU, or Axiom end-to-end measurement. PAK is ZIP-backed, not Unreal Pak.");
        try{
            long fixtureStarted=System.nanoTime();Fixture fixture=fixture(manifest);
            report.put("fixturePreparationMs",ms(fixtureStarted));report.put("manifestSha256",fixture.manifestHash);
            report.put("slices",fixture.slices.size());report.put("columns",fixture.columns.size());
            report.put("sourceBytes",fixture.slices.stream().mapToLong(s->s.bytes.length).sum());
            warmup(fixture);
            var stores=new LinkedHashMap<String,Path>();
            for(String type:List.of("pak","mca-deflate","mca-lz4","loose")){
                Path path=output.resolve(type);long begun=System.nanoTime();
                try(var store=open(type,path,true)){
                    for(var entry:fixture.columns.entrySet())store.put(entry.getKey(),entry.getValue());
                    store.flush();
                }
                stores.put(type,path);report.put(type+"CreationMs",ms(begun));report.put(type+"Files",size(path));
            }
            // A small nearby subset, independent of total map size. All formats
            // use the identical column payload/granularity and verify every byte.
            var nearby=fixture.columns.entrySet().stream().sorted(Comparator.comparingLong(e->distance(e.getKey(),12,8))).limit(32).toList();
            var layoutResults=new ArrayList<Map<String,Object>>();report.put("layouts",layoutResults);
            for(int round=0;round<2;round++){
                var order=new ArrayList<>(stores.keySet());if(round==1)Collections.reverse(order);
                for(String type:order){
                    long start=System.nanoTime();
                    try(var store=open(type,stores.get(type),false)){
                        double indexMs=ms(start);long local=System.nanoTime();
                        for(var entry:nearby)verify(entry.getValue(),store.get(entry.getKey()));
                        double nearbyMs=ms(local);long all=System.nanoTime();
                        for(var entry:fixture.columns.entrySet())verify(entry.getValue(),store.get(entry.getKey()));
                        double allMs=ms(all);long parse=System.nanoTime();
                        for(var entry:fixture.columns.entrySet())parseColumn(store.get(entry.getKey()));
                        layoutResults.add(row("format",type,"round",round,"openHandleMs",indexMs,"nearbyColumns",nearby.size(),"nearbyReadMs",nearbyMs,"openAndNearbyReadMs",indexMs+nearbyMs,"allReadAndVerifyMs",allMs,"allReadAndJsonParseMs",ms(parse)));
                    }
                }
                save();
            }
            report.put("layouts",layoutResults);save();
            var edits=new ArrayList<Map<String,Object>>();report.put("incremental",edits);
            for(String type:List.of("mca-deflate","mca-lz4","loose")){
                edits.add(updateRun(type,"hot",true));edits.add(updateRun(type,"hot",false));
                edits.add(updateRun(type,"spread",true));edits.add(updateRun(type,"spread",false));
                save();
            }
            report.put("incremental",edits);save();
            var bulk=new ArrayList<Map<String,Object>>();report.put("bulk",bulk);
            // Use the actual column bytes, as an Axiom-like burst of already
            // prepared replacements; this does not measure Axiom placement itself.
            for(String type:List.of("mca-deflate","mca-lz4","loose")){bulk.add(bulkRun(type,fixture));save();}
            report.put("bulk",bulk);report.put("consumed",consumed);report.put("passed",true);
        }finally{report.put("looseAtomicRenameRetries",looseRenameRetries);report.put("finished",java.time.Instant.now().toString());save();}
    }

    private static Fixture fixture(Path manifest)throws Exception{
        String text=Files.readString(manifest);var root=JsonParser.parseString(text).getAsJsonObject();
        String scene=root.getAsJsonObject("draft").getAsJsonObject("config").get("id").getAsString();
        var groups=new ArrayList<JsonObject>();var draft=root.getAsJsonObject("draft");
        groups.add(draft.getAsJsonObject("original"));groups.add(draft.getAsJsonObject("base"));
        for(var entry:draft.getAsJsonObject("states").entrySet())groups.add(entry.getValue().getAsJsonObject());
        var slices=new ArrayList<Slice>();var seen=new HashSet<String>();var grouped=new LinkedHashMap<Column,List<Slice>>();
        assertEquals(scene,UUID.fromString(scene).toString());
        Path directory=manifest.getParent().resolve(scene+".slices");
        for(int layer=0;layer<groups.size();layer++)for(var entry:groups.get(layer).entrySet()){
            String ref=entry.getValue().getAsString();if(!seen.add(ref))continue;assertEquals(ref,UUID.fromString(ref).toString());
            int[] xyz=Arrays.stream(entry.getKey().split(",")).mapToInt(Integer::parseInt).toArray();assertEquals(3,xyz.length);
            Path path=directory.resolve(ref+".json");SafePathAncestors.validateRealAncestors(path);
            var slice=new Slice(ref,layer,xyz[0],xyz[1],xyz[2],Files.readAllBytes(path));slices.add(slice);
            grouped.computeIfAbsent(new Column(layer,xyz[0],xyz[2]),k->new ArrayList<>()).add(slice);
        }
        var columns=new LinkedHashMap<Column,byte[]>();
        for(var entry:grouped.entrySet()){
            var bytes=new ByteArrayOutputStream();try(var data=new DataOutputStream(bytes)){
                data.writeInt(entry.getValue().size());
                for(var slice:entry.getValue()){data.writeInt(slice.y);data.writeUTF(slice.ref);data.writeInt(slice.bytes.length);data.write(slice.bytes);}
            }columns.put(entry.getKey(),bytes.toByteArray());
        }
        return new Fixture(List.copyOf(slices),columns,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))));
    }

    /** Reuses a verified generated fixture, never a live world. Compression and
     * column bytes are identical so this comparison isolates layout and merging. */
    @Test @Timeout(value=5,unit=TimeUnit.MINUTES)
    void compareIndexedPakAndMcaWithModificationLayers()throws Exception{
        String sourcePath=System.getenv("RF_STORAGE_HYBRID_SOURCE"),reportPath=System.getenv("RF_STORAGE_PROBE_REPORT");
        assumeTrue(sourcePath!=null&&reportPath!=null,"Opt-in two-layer storage experiment");
        Path source=Path.of(sourcePath).toAbsolutePath().normalize();
        output=Path.of(reportPath).toAbsolutePath().normalize();
        assertFalse(Files.exists(output));assertFalse(output.startsWith(source));
        SafePathAncestors.validateRealAncestors(source);
        var previous=JsonParser.parseString(Files.readString(source.resolve("results.json"))).getAsJsonObject();
        assertTrue(previous.get("passed").getAsBoolean(),"Reuse only a completed verified run");
        Files.createDirectories(output);
        report.put("started",java.time.Instant.now().toString());report.put("source",source.toString());
        report.put("sourceManifestSha256",previous.get("manifestSha256").getAsString());
        report.put("scope","Warm OS cache. Same native LZ4 codec and canonical column payload. No game startup, FPS, rendering or production migration. Modified columns replace one section; not single-block timing.");
        var results=new ArrayList<Map<String,Object>>();report.put("hybrid",results);
        try{
            // Canonicalize only the outer section envelope, not block JSON. Both
            // baselines contain identical bytes; cold fixture preparation is excluded.
            var base=new LinkedHashMap<Column,byte[]>();Path original=source.resolve("pak/building.pak");
            report.put("sourcePakSha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(original))));
            try(var zip=new ZipFile(original.toFile())){
                for(var entry:zip.stream().toList()){
                    String[] key=entry.getName().split("[/,]");assertEquals(3,key.length);
                    var col=new Column(Integer.parseInt(key[0]),Integer.parseInt(key[1]),Integer.parseInt(key[2]));
                    try(var in=zip.getInputStream(entry)){assertNull(base.put(col,encodeSections(decodeSections(in.readAllBytes()))));}
                }
            }
            assertEquals(previous.get("columns").getAsInt(),base.size());report.put("columns",base.size());
            Path pakRoot=output.resolve("indexed-pak-lz4"),mcaRoot=output.resolve("base-mca-lz4");
            IndexedPak.write(pakRoot,base);
            try(var store=open("mca-lz4",mcaRoot,true)){for(var e:base.entrySet())store.put(e.getKey(),e.getValue());store.flush();}
            report.put("pakBaseFiles",size(pakRoot));report.put("mcaBaseFiles",size(mcaRoot));
            var nearby=base.keySet().stream().sorted(Comparator.comparingLong(c->distance(c,12,8))).limit(32).toList();
            var shuffled=new ArrayList<>(base.keySet());Collections.shuffle(shuffled,new Random(20261114));
            for(int percent:List.of(0,1,10,25,50)){
                var changes=new LinkedHashMap<Column,byte[]>();var expected=new LinkedHashMap<>(base);
                int count=(base.size()*percent+99)/100;
                for(var col:shuffled.subList(0,count)){
                    var sections=decodeSections(base.get(col));var chosen=sections.firstEntry();
                    var json=JsonParser.parseString(new String(chosen.getValue().bytes,StandardCharsets.UTF_8)).getAsJsonObject();
                    var palette=json.getAsJsonArray("palette");assertNotNull(palette);assertFalse(palette.isEmpty());
                    palette.set(0,new JsonPrimitive(palette.get(0).getAsString().equals("minecraft:air")?"minecraft:stone":"minecraft:air"));
                    byte[] bytes=new Gson().toJson(json).getBytes(StandardCharsets.UTF_8);
                    var replacement=new SectionPayload(UUID.nameUUIDFromBytes((col.name()+"/modified").getBytes(StandardCharsets.UTF_8)).toString(),bytes);
                    changes.put(col,encodeSections(new TreeMap<>(Map.of(chosen.getKey(),replacement))));
                    sections.put(chosen.getKey(),replacement);expected.put(col,encodeSections(sections));
                }
                Path deltaRoot=output.resolve("delta-"+percent),mergedRoot=percent==0?mcaRoot:output.resolve("merged-"+percent);
                try(var delta=open("mca-lz4",deltaRoot,true)){for(var e:changes.entrySet())delta.put(e.getKey(),e.getValue());delta.flush();}
                writeDirtyIndex(deltaRoot,changes.keySet());
                if(percent!=0)try(var merged=open("mca-lz4",mergedRoot,true)){for(var e:expected.entrySet())merged.put(e.getKey(),e.getValue());merged.flush();}
                report.put("deltaFiles"+percent,size(deltaRoot));report.put("mergedFiles"+percent,size(mergedRoot));
                // Warm both codecs, merge paths and JSON parser before measurement.
                for(String layout:List.of("pak+mca","mca+mca","mca-merged"))try(var reader=hybridReader(layout,pakRoot,mcaRoot,deltaRoot,mergedRoot)){
                    for(var key:shuffled.subList(0,Math.min(64,shuffled.size()))){verify(expected.get(key),reader.get(key));parseColumn(reader.get(key));}
                }
                // Rotate first/middle/last across three passes, without rebooting
                // or flushing OS caches. Each pass reopens readers and the dirty index.
                for(int round=0;round<3;round++){
                    var order=new ArrayList<>(List.of("pak+mca","mca+mca","mca-merged"));Collections.rotate(order,round);
                    for(String layout:order){
                        long opened=System.nanoTime();
                        try(var reader=hybridReader(layout,pakRoot,mcaRoot,deltaRoot,mergedRoot)){
                            for(var col:nearby)verify(expected.get(col),reader.get(col));
                            double localMs=ms(opened);long all=System.nanoTime();
                            for(var col:base.keySet())verify(expected.get(col),reader.get(col));
                            double readMs=ms(all);long parse=System.nanoTime();
                            for(var col:base.keySet())parseColumn(reader.get(col));
                            results.add(row("layout",layout,"modifiedColumnPercent",percent,"modifiedColumns",count,"round",round,"openAndNearby32Ms",localMs,"allReadMergeVerifyMs",readMs,"allReadMergeJsonParseMs",ms(parse)));
                        }
                    }
                    save();
                }
            }
            report.put("passed",true);report.put("consumed",consumed);
        }finally{report.put("finished",java.time.Instant.now().toString());save();}
    }

    private record SectionPayload(String ref,byte[] bytes){}
    private static TreeMap<Integer,SectionPayload> decodeSections(byte[] payload)throws IOException{
        var result=new TreeMap<Integer,SectionPayload>();
        try(var in=new DataInputStream(new ByteArrayInputStream(payload))){
            int count=in.readInt();assertTrue(count>=0&&count<=4096);
            for(int i=0;i<count;i++){
                int y=in.readInt();String ref=in.readUTF();int length=in.readInt();assertTrue(length>=0&&length<=payload.length);
                byte[] bytes=in.readNBytes(length);assertEquals(length,bytes.length);assertNull(result.put(y,new SectionPayload(ref,bytes)));
            }assertEquals(-1,in.read());
        }return result;
    }
    private static byte[] encodeSections(SortedMap<Integer,SectionPayload> sections)throws IOException{
        var buffer=new ByteArrayOutputStream();try(var out=new DataOutputStream(buffer)){
            out.writeInt(sections.size());for(var e:sections.entrySet()){out.writeInt(e.getKey());out.writeUTF(e.getValue().ref);out.writeInt(e.getValue().bytes.length);out.write(e.getValue().bytes);}
        }return buffer.toByteArray();
    }
    private static void writeDirtyIndex(Path root,Set<Column> columns)throws IOException{
        try(var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(root.resolve("dirty.index"),StandardOpenOption.CREATE_NEW)))){
            out.writeInt(columns.size());for(var col:columns){out.writeInt(col.layer);out.writeInt(col.x);out.writeInt(col.z);}
        }
    }
    private static Set<Column> readDirtyIndex(Path root)throws IOException{
        // Read the small index once. One OS call per integer would measure a
        // deliberately inefficient parser rather than two-layer lookup costs.
        byte[] bytes=Files.readAllBytes(root.resolve("dirty.index"));assertTrue(bytes.length<=1200004);
        var result=new HashSet<Column>();try(var in=new DataInputStream(new ByteArrayInputStream(bytes))){
            int count=in.readInt();assertTrue(count>=0&&count<=100000);
            for(int i=0;i<count;i++)assertTrue(result.add(new Column(in.readInt(),in.readInt(),in.readInt())));assertEquals(-1,in.read());
        }return result;
    }
    private static Store hybridReader(String layout,Path pak,Path mca,Path delta,Path merged)throws Exception{
        if(layout.equals("mca-merged"))return open("mca-lz4",merged,false);
        var dirty=readDirtyIndex(delta);Store base=layout.equals("pak+mca")?new IndexedPak(pak):open("mca-lz4",mca,false);
        Store changes;
        try{changes=open("mca-lz4",delta,false);}catch(Exception failure){base.close();throw failure;}
        return new Store(){
            public byte[] get(Column col)throws Exception{
                byte[] value=base.get(col);if(!dirty.contains(col))return value;
                var sections=decodeSections(value);sections.putAll(decodeSections(changes.get(col)));return encodeSections(sections);
            }
            public void put(Column col,byte[] value){throw new UnsupportedOperationException("Read-only overlay experiment");}
            public void flush(){}
            public void close()throws Exception{try{changes.close();}finally{base.close();}}
        };
    }

    /** Indexed immutable experiment package: offset/length index and independent
     * column frames using the EXACT native RegionFile LZ4 wrapper. Not UE Pak. */
    static final class IndexedPak implements Store {
        private static final int MAGIC=0x52465031,INDEX_BYTES=28;
        private record Location(long offset,int length,int rawLength){}
        private final RandomAccessFile file;private final Map<Column,Location> index=new HashMap<>();
        IndexedPak(Path root)throws IOException{
            Path path=root.resolve("building.pak");SafePathAncestors.validateRealAncestors(path);file=new RandomAccessFile(path.toFile(),"r");
            try{
                assertEquals(MAGIC,file.readInt());assertEquals(1,file.readInt());int count=file.readInt();assertTrue(count>=0&&count<=100000);
                long fileLength=file.length();var bytes=new byte[INDEX_BYTES*count];file.readFully(bytes);
                try(var input=new DataInputStream(new ByteArrayInputStream(bytes))){for(int i=0;i<count;i++){
                    var col=new Column(input.readInt(),input.readInt(),input.readInt());var loc=new Location(input.readLong(),input.readInt(),input.readInt());
                    assertTrue(loc.offset>=12L+INDEX_BYTES*count&&loc.length>=0&&loc.rawLength>=0&&loc.rawLength<=64*1024*1024&&loc.offset<=fileLength-loc.length);
                    assertNull(index.put(col,loc));
                }}
            }catch(Throwable failure){file.close();throw failure;}
        }
        static void write(Path root,Map<Column,byte[]> columns)throws IOException{
            Files.createDirectories(root);Path path=root.resolve("building.pak");SafePathAncestors.validateRealAncestors(path);Files.createFile(path);
            try(var out=new RandomAccessFile(path.toFile(),"rw")){
                var indexBytes=new ByteArrayOutputStream(12+INDEX_BYTES*columns.size());var indexOut=new DataOutputStream(indexBytes);
                indexOut.writeInt(MAGIC);indexOut.writeInt(1);indexOut.writeInt(columns.size());long offset=12L+INDEX_BYTES*columns.size();out.seek(offset);
                for(var e:columns.entrySet()){
                    var buffer=new ByteArrayOutputStream();try(var compressor=RegionFileVersion.VERSION_LZ4.wrap(buffer)){compressor.write(e.getValue());}
                    byte[] compressed=buffer.toByteArray();out.write(compressed);
                    indexOut.writeInt(e.getKey().layer);indexOut.writeInt(e.getKey().x);indexOut.writeInt(e.getKey().z);indexOut.writeLong(offset);indexOut.writeInt(compressed.length);indexOut.writeInt(e.getValue().length);offset+=compressed.length;
                }indexOut.close();out.seek(0);out.write(indexBytes.toByteArray());out.getChannel().force(true);
            }
        }
        public byte[] get(Column col)throws IOException{
            var loc=index.get(col);if(loc==null)throw new EOFException(col.name());var compressed=new byte[loc.length];file.seek(loc.offset);file.readFully(compressed);
            try(var in=RegionFileVersion.VERSION_LZ4.wrap(new ByteArrayInputStream(compressed))){var bytes=in.readNBytes(loc.rawLength);assertEquals(loc.rawLength,bytes.length);assertEquals(-1,in.read());return bytes;}
        }
        public void put(Column col,byte[] bytes){throw new UnsupportedOperationException("Immutable experiment package");}
        public void flush(){}
        public void close()throws IOException{file.close();}
    }
    private static void parseColumn(byte[] bytes)throws Exception{
        try(var data=new DataInputStream(new ByteArrayInputStream(bytes))){
            int count=data.readInt();for(int i=0;i<count;i++){
                consumed+=data.readInt();consumed+=data.readUTF().length();int size=data.readInt();
                var json=JsonParser.parseString(new String(data.readNBytes(size),StandardCharsets.UTF_8)).getAsJsonObject();consumed+=json.size();
            }assertEquals(-1,data.read());
        }
    }
    private static long distance(Column col,int x,int z){long dx=col.x-x,dz=col.z-z;return dx*dx+dz*dz;}

    private void warmup(Fixture fixture)throws Exception{
        for(String type:List.of("pak","mca-deflate","mca-lz4","loose")){
            Path path=output.resolve("warmup").resolve(type);
            var entries=fixture.columns.entrySet().stream().limit(8).toList();
            try(var store=open(type,path,true)){for(var entry:entries)store.put(entry.getKey(),entry.getValue());store.flush();}
            try(var store=open(type,path,false)){for(var entry:entries){verify(entry.getValue(),store.get(entry.getKey()));parseColumn(entry.getValue());}}
        }
    }
    private Map<String,Object> updateRun(String type,String pattern,boolean sync)throws Exception{
        long retriesBefore=looseRenameRetries;
        Path path=output.resolve("delta-"+type+"-"+pattern+"-"+(sync?"sync":"async"));
        var latest=new LinkedHashMap<Column,Map<Integer,String>>();var dirty=new LinkedHashSet<Column>();
        var latencies=new ArrayList<Double>();var wallLatencies=new ArrayList<Double>();var snapshots=new ArrayList<Double>();var writes=new ArrayList<Double>();var flushes=new ArrayList<Double>();
        var pending=new ArrayDeque<Future<?>>();int[] writeCount={0};double[] backpressure={0};long begun=System.nanoTime();
        // Resource close order joins the writer before closing its store, even
        // when JUnit interrupts the caller or a queued write fails.
        try(var store=open(type,path,true);var executor=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"RF-mca-probe-writer");t.setDaemon(true);return t;})){
            for(int i=0;i<256;i++){
                long caller=System.nanoTime(),waitNanos=0;var key=pattern.equals("hot")?new Column(0,0,0):new Column(0,i%32-16,i/32-4);
                latest.computeIfAbsent(key,k->new LinkedHashMap<>()).put(i,"minecraft:stone");dirty.add(key);
                // 8 editing inputs per autosave batch. No compression/IO on caller.
                if(sync||i%8==7){
                    long snap=System.nanoTime();var batch=new LinkedHashMap<Column,Map<Integer,String>>();
                    for(var col:dirty)batch.put(col,Map.copyOf(latest.get(col)));dirty.clear();snapshots.add(ms(snap));
                    Runnable write=()->{try{
                        for(var entry:batch.entrySet()){long w=System.nanoTime();store.put(entry.getKey(),delta(entry.getValue()));writes.add(ms(w));writeCount[0]++;}
                        long f=System.nanoTime();store.flush();flushes.add(ms(f));
                    }catch(Exception e){throw new CompletionException(e);}};
                    if(sync)write.run();else{
                        // This harness waits outside the measured caller section
                        // when four batches are in flight. Report the wait separately;
                        // a production scheduler must defer/retry, never silently drop.
                        if(pending.size()==4){long wait=System.nanoTime();pending.removeFirst().get();waitNanos=System.nanoTime()-wait;backpressure[0]+=waitNanos/1e6;}
                        pending.addLast(executor.submit(write));
                    }
                }
                long callerNanos=System.nanoTime()-caller;
                latencies.add((callerNanos-waitNanos)/1e6);wallLatencies.add(callerNanos/1e6);
            }
            while(!pending.isEmpty())pending.removeFirst().get();
        }
        assertEquals(256,latencies.size());
        double elapsed=ms(begun);long reopen=System.nanoTime();
        try(var store=open(type,path,false)){for(var e:latest.entrySet())verify(delta(e.getValue()),store.get(e.getKey()));}
        return row("format",type,"pattern",pattern,"mode",sync?"syncEveryInput":"asyncEvery8Inputs","inputs",256,"columnWrites",writeCount[0],"callerExcludingBackpressure",stats(latencies),"callerIncludingBackpressure",stats(wallLatencies),"snapshot",stats(snapshots),"workerWrite",stats(writes),"flush",stats(flushes),"explicitBackpressureWaitMs",backpressure[0],"totalIncludingDrainMs",elapsed,"reopenVerifyMs",ms(reopen),"looseAtomicRenameRetries",looseRenameRetries-retriesBefore,"files",size(path));
    }
    private static byte[] delta(Map<Integer,String> cells)throws IOException{
        var buffer=new ByteArrayOutputStream();try(var out=new DataOutputStream(buffer)){
            out.writeInt(0x52464431);out.writeInt(cells.size());
            // Deterministic serialization makes byte-for-byte reopen checks meaningful.
            for(var entry:new TreeMap<>(cells).entrySet()){out.writeInt(entry.getKey());out.writeUTF(entry.getValue());}
        }return buffer.toByteArray();
    }
    private Map<String,Object> bulkRun(String type,Fixture fixture)throws Exception{
        long retriesBefore=looseRenameRetries;
        Path path=output.resolve("bulk-"+type);var timings=new ArrayList<Double>();long begun=System.nanoTime();
        try(var store=open(type,path,true)){
            for(var e:fixture.columns.entrySet()){long t=System.nanoTime();store.put(e.getKey(),e.getValue());timings.add(ms(t));}store.flush();
        }
        double writeMs=ms(begun);var before=size(path);
        try(var store=open(type,path,false)){for(var e:fixture.columns.entrySet())verify(e.getValue(),store.get(e.getKey()));}
        var replacements=new ArrayList<Double>();long overwrite=System.nanoTime();
        // Same bytes still exercise every native region replacement. This is a
        // worst-case storage write, not RF's production unchanged-data skipping.
        try(var store=open(type,path,false)){
            for(var e:fixture.columns.entrySet()){long t=System.nanoTime();store.put(e.getKey(),e.getValue());replacements.add(ms(t));}store.flush();
        }
        double overwriteMs=ms(overwrite);
        try(var store=open(type,path,false)){for(var e:fixture.columns.entrySet())verify(e.getValue(),store.get(e.getKey()));}
        return row("format",type,"columns",fixture.columns.size(),"initialWriteAndFlushMs",writeMs,"perInitialColumnWrite",stats(timings),"overwriteAndFlushMs",overwriteMs,"perColumnOverwrite",stats(replacements),"filesBeforeOverwrite",before,"filesAfterOverwrite",size(path),"looseAtomicRenameRetries",looseRenameRetries-retriesBefore);
    }
    private static void verify(byte[] expected,byte[] actual){assertArrayEquals(expected,actual);var crc=new CRC32();crc.update(actual);consumed^=crc.getValue();}
    private static double ms(long since){return (System.nanoTime()-since)/1e6;}
    private static Map<String,Object> stats(List<Double> samples){
        var values=samples.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        if(values.length==0)return Map.of("count",0);
        return row("count",values.length,"meanMs",Arrays.stream(values).average().orElse(0),"p95Ms",percentile(values,.95),"p99Ms",percentile(values,.99),"maxMs",values[values.length-1]);
    }
    private static double percentile(double[] values,double q){double i=(values.length-1)*q;int low=(int)i;return values[low]+(values[Math.min(low+1,values.length-1)]-values[low])*(i-low);}
    private static Map<String,Object> row(Object...pairs){var map=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)map.put((String)pairs[i],pairs[i+1]);return map;}
    private static Map<String,Object> size(Path path)throws IOException{
        try(var files=Files.walk(path)){var list=files.filter(Files::isRegularFile).toList();long bytes=0;for(var file:list)bytes+=Files.size(file);return row("count",list.size(),"bytes",bytes,"MiB",bytes/1048576d);}
    }
    private void save()throws IOException{Files.writeString(output.resolve("results.json"),JSON.toJson(report));}

    interface Store extends AutoCloseable {
        byte[] get(Column column)throws Exception;void put(Column column,byte[] value)throws Exception;
        void flush()throws Exception;void close()throws Exception;
    }
    static Store open(String type,Path root,boolean create)throws Exception{
        if(create)Files.createDirectories(root);SafePathAncestors.validateRealAncestors(root);
        return switch(type){case "pak"->new Pak(root,create);case "mca-deflate"->new Mca(root,RegionFileVersion.VERSION_DEFLATE);case "mca-lz4"->new Mca(root,RegionFileVersion.VERSION_LZ4);case "loose"->new Loose(root);default->throw new IllegalArgumentException(type);};
    }
    private static final class Pak implements Store {
        private final ZipFile reader;private final ZipOutputStream writer;private final Path file;
        Pak(Path root,boolean create)throws IOException{
            file=root.resolve("building.pak");SafePathAncestors.validateRealAncestors(file);
            reader=create?null:new ZipFile(file.toFile());writer=create?new ZipOutputStream(Files.newOutputStream(file,StandardOpenOption.CREATE_NEW)):null;
            if(writer!=null)writer.setLevel(6);
        }
        public byte[] get(Column col)throws IOException{var entry=reader.getEntry(col.name());if(entry==null)throw new EOFException(col.name());try(var in=reader.getInputStream(entry)){return in.readAllBytes();}}
        public void put(Column col,byte[] bytes)throws IOException{writer.putNextEntry(new ZipEntry(col.name()));writer.write(bytes);writer.closeEntry();}
        public void flush()throws IOException{if(writer!=null)writer.flush();}
        public void close()throws IOException{if(reader!=null)reader.close();if(writer!=null){writer.close();try(var channel=java.nio.channels.FileChannel.open(file,StandardOpenOption.WRITE)){channel.force(true);}}}
    }
    private static final class Loose implements Store {
        private final Path root;private final Set<Path> dirty=new LinkedHashSet<>();Loose(Path root){this.root=root;}
        private Path file(Column col){return root.resolve(col.name()+".bin");}
        public byte[] get(Column col)throws IOException{var file=file(col);SafePathAncestors.validateRealAncestors(file);return Files.readAllBytes(file);}
        public void put(Column col,byte[] bytes)throws IOException{
            var file=file(col);SafePathAncestors.validateRealAncestors(file);Files.createDirectories(file.getParent());
            var temp=Files.createTempFile(file.getParent(),"delta-",".tmp");
            try{Files.write(temp,bytes);replace(temp,file);dirty.add(file);}
            finally{Files.deleteIfExists(temp);}
        }
        private static void replace(Path temp,Path file)throws IOException{
            // Windows can transiently deny a replacement. Do not delete the old
            // destination or silently downgrade atomicity. Include bounded retry
            // waits in the measured cost and disclose every retry in the report.
            for(int attempt=0;;attempt++)try{
                Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);return;
            }catch(AccessDeniedException failure){
                if(attempt==8)throw failure;looseRenameRetries++;
                try{Thread.sleep(5);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();var ex=new InterruptedIOException("Interrupted during experiment file replacement");ex.initCause(interrupted);throw ex;}
            }
        }
        public void flush()throws IOException{for(var file:dirty)try(var ch=java.nio.channels.FileChannel.open(file,StandardOpenOption.WRITE)){ch.force(true);}dirty.clear();}
        public void close()throws IOException{flush();}
    }
    private static final class Mca implements Store {
        private static final RegionStorageInfo INFO=new RegionStorageInfo("rf-storage-probe",ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse("minecraft:overworld")),"building-delta-probe");
        private final Path root;private final RegionFileVersion version;private final Map<String,RegionFile> regions=new LinkedHashMap<>();
        private final Set<RegionFile> dirty=new LinkedHashSet<>();
        Mca(Path root,RegionFileVersion version){this.root=root;this.version=version;}
        private RegionFile region(Column col)throws IOException{
            var present=regions.get(col.region());if(present!=null)return present;
            var path=root.resolve(col.region());SafePathAncestors.validateRealAncestors(path);Files.createDirectories(path.getParent());
            var opened=new RegionFile(INFO,path,path.getParent(),version,false);regions.put(col.region(),opened);return opened;
        }
        public byte[] get(Column col)throws IOException{try(var in=region(col).getChunkDataInputStream(col.pos())){if(in==null)throw new EOFException(col.name());return in.readAllBytes();}}
        public void put(Column col,byte[] bytes)throws IOException{var region=region(col);try(var out=region.getChunkDataOutputStream(col.pos())){out.write(bytes);}dirty.add(region);}
        public void flush()throws IOException{for(var file:dirty)file.flush();dirty.clear();}
        public void close()throws IOException{IOException failure=null;for(var file:regions.values())try{file.close();}catch(IOException e){if(failure==null)failure=e;else failure.addSuppressed(e);}if(failure!=null)throw failure;}
    }
}
