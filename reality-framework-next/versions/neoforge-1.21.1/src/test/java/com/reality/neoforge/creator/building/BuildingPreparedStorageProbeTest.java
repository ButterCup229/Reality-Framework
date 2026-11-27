package com.reality.neoforge.creator.building;

import com.google.gson.*;
import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.cache.*;
import com.reality.common.path.SafePathAncestors;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.io.*;
import java.lang.invoke.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;
import static com.reality.neoforge.creator.building.BuildingStorageLayoutProbeTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Compare the actual RF snapshot expansion / compiler / blob decoder pipeline,
 * moving compilation to package creation on the prepared path. No world writes.
 * MCA holds editable binary NBT snapshots, NOT JSON and not a vanilla full chunk.
 * Native inventories, active multi-card composition and rendering remain outside
 * this isolated benchmark. All final section hashes must match the same oracle. */
class BuildingPreparedStorageProbeTest {
    private static final Gson JSON=new GsonBuilder().setPrettyPrinting().create();
    private static final MethodHandle PART,EXPAND;
    private static volatile long consumed;
    static {
        try{
            var disk=Class.forName("com.reality.common.creator.building.BuildingSceneDisk");
            var part=Class.forName("com.reality.common.creator.building.BuildingSceneDisk$Part");
            var lookup=MethodHandles.privateLookupIn(disk,MethodHandles.lookup());
            PART=lookup.findConstructor(part,MethodType.methodType(void.class,int.class,List.class,int[].class,int[].class,int[].class))
                    .asType(MethodType.methodType(Object.class,int.class,List.class,int[].class,int[].class,int[].class));
            EXPAND=lookup.findStatic(disk,"expand",MethodType.methodType(Map.class,String.class,part))
                    .asType(MethodType.methodType(Map.class,String.class,Object.class));
        }catch(ReflectiveOperationException error){throw new ExceptionInInitializerError(error);}
    }
    private record Ready(String hash,byte[] bytes){}
    private final Map<String,Object> report=new LinkedHashMap<>();
    private Path output;

    @Test @Timeout(value=12,unit=TimeUnit.MINUTES)
    void comparePreparedBaseAndEditableMcaThroughRealCompiler()throws Throwable{
        String sourcePath=System.getenv("RF_STORAGE_HYBRID_SOURCE"),reportPath=System.getenv("RF_STORAGE_PROBE_REPORT");
        assumeTrue(sourcePath!=null&&reportPath!=null,"Opt-in prepared building pipeline benchmark");
        Path source=Path.of(sourcePath).toAbsolutePath().normalize();output=Path.of(reportPath).toAbsolutePath().normalize();
        assertFalse(Files.exists(output));assertFalse(output.startsWith(source));SafePathAncestors.validateRealAncestors(source);
        var prior=JsonParser.parseString(Files.readString(source.resolve("results.json"))).getAsJsonObject();assertTrue(prior.get("passed").getAsBoolean());
        Files.createDirectories(output);report.put("started",java.time.Instant.now().toString());report.put("source",source.toString());
        report.put("sourceManifestSha256",prior.get("manifestSha256").getAsString());
        report.put("scope","Real RF expand, BuildingLayerCompiler, hash verification and BuildingCacheBlob decode. Warm OS cache, empty compiled-object cache per measured pass. MCA input is binary NBT. No game startup, world registry resolution, active overlapping-card composition, network transfer, light or rendering timing.");
        var results=new ArrayList<Map<String,Object>>();report.put("prepared",results);
        try{
            long prep=System.nanoTime();var nativeBase=new LinkedHashMap<Column,byte[]>();var cookedBase=new LinkedHashMap<Column,byte[]>();
            var baseHashes=new LinkedHashMap<Column,Map<Integer,String>>();long sections=0;
            try(var zip=new ZipFile(source.resolve("pak/building.pak").toFile())){
                for(var entry:zip.stream().toList()){
                    String[] key=entry.getName().split("[/,]");var col=new Column(Integer.parseInt(key[0]),Integer.parseInt(key[1]),Integer.parseInt(key[2]));
                    CompoundTag nativeColumn=new CompoundTag();var list=new ListTag();
                    try(var in=new DataInputStream(zip.getInputStream(entry))){
                        int count=in.readInt();for(int i=0;i<count;i++){
                            int y=in.readInt();String ref=in.readUTF();int size=in.readInt();byte[] bytes=in.readNBytes(size);assertEquals(size,bytes.length);
                            var part=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
                            var tag=toNbt(part);tag.putInt("y",y);tag.putString("sourceRef",ref);list.add(tag);
                        }assertEquals(-1,in.read());
                    }
                    nativeColumn.put("sections",list);byte[] editable=nbtBytes(nativeColumn);nativeBase.put(col,editable);
                    // Round-trip NBT before cooking; the exact same decoder is used
                    // by the raw MCA runtime path. Every section is compiled by RF.
                    var ready=compileColumn(col,readNbt(editable));sections+=ready.size();
                    cookedBase.put(col,readyBytes(ready));baseHashes.put(col,hashes(ready));
                }
            }
            report.put("sourceToPreparedMs",ms(prep));report.put("columns",nativeBase.size());report.put("sections",sections);save();
            assertEquals(prior.get("columns").getAsInt(),nativeBase.size());assertEquals(prior.get("slices").getAsInt(),sections);
            Path pak=output.resolve("prepared-pak"),preparedMca=output.resolve("prepared-mca"),rawBase=output.resolve("native-mca-base");
            long write=System.nanoTime();IndexedPak.write(pak,cookedBase);report.put("pakWriteMs",ms(write));
            writeMca(preparedMca,cookedBase);writeMca(rawBase,nativeBase);
            report.put("pakFiles",fileSize(pak));report.put("preparedMcaFiles",fileSize(preparedMca));report.put("nativeMcaFiles",fileSize(rawBase));
            var keys=new ArrayList<>(nativeBase.keySet());var shuffled=new ArrayList<>(keys);Collections.shuffle(shuffled,new Random(20261114));
            var nearby=keys.stream().sorted(Comparator.comparingLong(c->{long x=c.x()-12,z=c.z()-8;return x*x+z*z;})).limit(32).toList();
            // Warm the actual compiler/decoder before measuring; this also checks
            // the preprocessed files against the same expected hashes.
            var warm=keys.subList(0,Math.min(64,keys.size()));
            for(int percent:List.of(0,1,10,25,50)){
                int count=(keys.size()*percent+99)/100;var expected=new LinkedHashMap<>(baseHashes);
                var nativeCurrent=new LinkedHashMap<>(nativeBase);var deltaColumns=new LinkedHashMap<Column,byte[]>();
                long edits=System.nanoTime();
                for(var col:shuffled.subList(0,count)){
                    var current=readNbt(nativeBase.get(col));var list=current.getList("sections",Tag.TAG_COMPOUND);
                    var modified=list.getCompound(0);var palette=modified.getList("palette",Tag.TAG_STRING);
                    palette.set(0,StringTag.valueOf(palette.getString(0).equals("minecraft:air")?"minecraft:stone":"minecraft:air"));
                    nativeCurrent.put(col,nbtBytes(current));
                    var delta=new CompoundTag();var only=new ListTag();only.add(modified.copy());delta.put("sections",only);deltaColumns.put(col,nbtBytes(delta));
                    var nextHashes=new TreeMap<>(baseHashes.get(col));nextHashes.putAll(hashes(compileColumn(col,delta)));expected.put(col,Map.copyOf(nextHashes));
                }
                Path raw=percent==0?rawBase:output.resolve("native-current-"+percent),delta=output.resolve("delta-"+percent);
                if(percent!=0)writeMca(raw,nativeCurrent);writeMca(delta,deltaColumns);writeIndex(delta,deltaColumns.keySet());
                report.put("editFixtureAndSaveMs"+percent,ms(edits));report.put("deltaFiles"+percent,fileSize(delta));
                var layouts=new ArrayList<>(List.of("prepared-pak+mca","native-mca","prepared-mca+mca"));
                for(String layout:layouts)measure(layout,pak,preparedMca,raw,delta,warm,expected,false);
                // One full heavy compiler pass per requested density. Rotate the
                // order, disclose single samples, retain hashes for every section.
                Collections.rotate(layouts,List.of(0,1,10,25,50).indexOf(percent)%3);
                for(String layout:layouts){
                    var local=measure(layout,pak,preparedMca,raw,delta,nearby,expected,true);
                    var full=measure(layout,pak,preparedMca,raw,delta,keys,expected,true);
                    results.add(row("layout",layout,"modifiedColumnPercent",percent,"modifiedColumns",count,"nearby32",local,"all",full));save();
                }
            }
            report.put("passed",true);report.put("consumed",consumed);
        }finally{report.put("finished",java.time.Instant.now().toString());save();}
    }

    private static Map<String,Object> measure(String layout,Path pak,Path cookedMca,Path raw,Path delta,List<Column> keys,
                                             Map<Column,Map<Integer,String>> expected,boolean timed)throws Throwable{
        long total=System.nanoTime(),io=0,compile=0,decode=0;long sections=0,compiled=0;
        boolean editable=layout.equals("native-mca");Set<Column> dirty=editable?Set.of():readIndex(delta);
        try(Store base=editable?open("mca-lz4",raw,false):layout.equals("prepared-pak+mca")?new IndexedPak(pak):open("mca-lz4",cookedMca,false);
            Store overlay=open("mca-lz4",delta,false)){
            for(var col:keys){
                long t=System.nanoTime();byte[] bytes=base.get(col);byte[] changes=dirty.contains(col)?overlay.get(col):null;io+=System.nanoTime()-t;
                t=System.nanoTime();Map<Integer,Ready> ready;
                if(editable){ready=compileColumn(col,readNbt(bytes));compiled+=ready.size();}
                else{ready=readReady(bytes);if(changes!=null){var replacement=compileColumn(col,readNbt(changes));compiled+=replacement.size();ready.putAll(replacement);}}
                compile+=System.nanoTime()-t;t=System.nanoTime();
                assertEquals(expected.get(col).keySet(),ready.keySet());
                for(var entry:ready.entrySet()){
                    var value=entry.getValue();assertEquals(expected.get(col).get(entry.getKey()),value.hash);
                    BuildingCacheBlob.verify(value.hash,value.bytes);var blob=BuildingCacheBlob.decode(value.bytes);
                    consumed+=blob.cellCount();consumed+=blob.palette().size();sections++;
                }decode+=System.nanoTime()-t;
            }
        }
        return row("totalMs",ms(total),"ioMs",io/1e6,"snapshotExpansionCompileMergeMs",compile/1e6,"verifyAndClientBlobDecodeMs",decode/1e6,"sections",sections,"runtimeCompiledSections",compiled);
    }

    /** Calls the production validated compact-snapshot expansion without making
     * internal production classes public just to support this experiment. */
    @SuppressWarnings("unchecked")
    private static Map<Integer,Ready> compileColumn(Column col,CompoundTag column)throws Throwable{
        var ready=new TreeMap<Integer,Ready>();var list=column.getList("sections",Tag.TAG_COMPOUND);
        for(int n=0;n<list.size();n++){
            var tag=list.getCompound(n);int y=tag.getInt("y");var texts=tag.getList("palette",Tag.TAG_STRING);var palette=new ArrayList<String>();
            for(int i=0;i<texts.size();i++)palette.add(texts.getString(i));
            int[] positions=tag.contains("positions")?tag.getIntArray("positions"):null;
            int[] values=tag.contains("values")?tag.getIntArray("values"):null;
            int[] runs=tag.contains("runs")?tag.getIntArray("runs"):null;
            Object part=(Object)PART.invokeExact(tag.getInt("sliceFormat"),(List)palette,positions,values,runs);
            Map<String,BuildingScene.Cell> cells=(Map<String,BuildingScene.Cell>)EXPAND.invokeExact(col.x()+","+y+","+col.z(),part);
            var min=new BuildingScene.Pos(col.x()<<4,y<<4,col.z()<<4);var max=new BuildingScene.Pos(min.x()+15,min.y()+15,min.z()+15);
            var box=new BuildingScene.Box(min,max);var projection=new BuildingScene.ProjectionSlice(cells,cells,cells,box,box,true,false,false);
            var compiled=BuildingLayerCompiler.compile(List.of(projection));assertEquals(1,compiled.contents().size());
            var content=compiled.contents().getFirst();assertEquals(compiled.manifest().result(),content.hash());
            assertNull(ready.put(y,new Ready(content.hash(),content.bytes())));
        }return ready;
    }
    private static CompoundTag toNbt(JsonObject json)throws Throwable{
        var tag=new CompoundTag();tag.putInt("sliceFormat",json.get("sliceFormat").getAsInt());var palette=new ListTag();
        for(var text:json.getAsJsonArray("palette"))palette.add(StringTag.valueOf(text.getAsString()));tag.put("palette",palette);
        for(String field:List.of("positions","values","runs"))if(json.has(field)&&!json.get(field).isJsonNull()){
            var array=json.getAsJsonArray(field);int[] values=new int[array.size()];for(int i=0;i<values.length;i++)values[i]=array.get(i).getAsInt();tag.putIntArray(field,values);
        }
        // Independent envelope round-trip: retain all original compact snapshot
        // fields before using NBT as the editable source in either measured path.
        var texts=new ArrayList<String>();for(var item:json.getAsJsonArray("palette"))texts.add(item.getAsString());
        int[] positions=tag.contains("positions")?tag.getIntArray("positions"):null,values=tag.contains("values")?tag.getIntArray("values"):null,runs=tag.contains("runs")?tag.getIntArray("runs"):null;
        Object part=(Object)PART.invokeExact(tag.getInt("sliceFormat"),(List)texts,positions,values,runs);
        assertEquals(json,JSON.toJsonTree(part));return tag;
    }
    private static byte[] nbtBytes(CompoundTag tag)throws IOException{var bytes=new ByteArrayOutputStream();try(var out=new DataOutputStream(bytes)){NbtIo.write(tag,out);}return bytes.toByteArray();}
    private static CompoundTag readNbt(byte[] bytes)throws IOException{try(var in=new DataInputStream(new ByteArrayInputStream(bytes))){var tag=NbtIo.read(in,NbtAccounter.create(64L*1024*1024));assertEquals(-1,in.read());return tag;}}
    private static byte[] readyBytes(Map<Integer,Ready> ready)throws IOException{
        var bytes=new ByteArrayOutputStream();try(var out=new DataOutputStream(bytes)){out.writeInt(ready.size());for(var e:ready.entrySet()){out.writeInt(e.getKey());out.writeUTF(e.getValue().hash);out.writeInt(e.getValue().bytes.length);out.write(e.getValue().bytes);}}return bytes.toByteArray();
    }
    private static Map<Integer,Ready> readReady(byte[] bytes)throws IOException{
        var result=new TreeMap<Integer,Ready>();try(var in=new DataInputStream(new ByteArrayInputStream(bytes))){int count=in.readInt();assertTrue(count>=0&&count<=4096);for(int i=0;i<count;i++){int y=in.readInt();String hash=in.readUTF();int size=in.readInt();assertTrue(size>0&&size<=BuildingCacheBlob.MAX_COMPRESSED);byte[] data=in.readNBytes(size);assertEquals(size,data.length);assertNull(result.put(y,new Ready(hash,data)));}assertEquals(-1,in.read());}return result;
    }
    private static Map<Integer,String> hashes(Map<Integer,Ready> ready){var result=new TreeMap<Integer,String>();ready.forEach((y,r)->result.put(y,r.hash));return Map.copyOf(result);}
    private static void writeMca(Path path,Map<Column,byte[]> columns)throws Exception{try(var store=open("mca-lz4",path,true)){for(var e:columns.entrySet())store.put(e.getKey(),e.getValue());store.flush();}}
    private static void writeIndex(Path path,Set<Column> columns)throws IOException{try(var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(path.resolve("dirty.index"),StandardOpenOption.CREATE_NEW)))){out.writeInt(columns.size());for(var c:columns){out.writeInt(c.layer());out.writeInt(c.x());out.writeInt(c.z());}}}
    private static Set<Column> readIndex(Path path)throws IOException{var result=new HashSet<Column>();try(var in=new DataInputStream(new ByteArrayInputStream(Files.readAllBytes(path.resolve("dirty.index"))))){int count=in.readInt();assertTrue(count>=0&&count<=100000);for(int i=0;i<count;i++)assertTrue(result.add(new Column(in.readInt(),in.readInt(),in.readInt())));assertEquals(-1,in.read());}return result;}
    private static Map<String,Object> fileSize(Path root)throws IOException{try(var paths=Files.walk(root)){long bytes=0,count=0;for(var p:paths.filter(Files::isRegularFile).toList()){bytes+=Files.size(p);count++;}return row("bytes",bytes,"files",count,"MiB",bytes/1048576d);}}
    private static double ms(long since){return (System.nanoTime()-since)/1e6;}
    private static Map<String,Object> row(Object...pairs){var r=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)r.put((String)pairs[i],pairs[i+1]);return r;}
    private void save()throws IOException{Files.writeString(output.resolve("results.json"),JSON.toJson(report));}
}
