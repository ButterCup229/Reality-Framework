package com.reality.common.creator.building;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.reality.common.creator.building.storage.*;
import com.reality.common.path.SafePathAncestors;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Prepared immutable PAK base + spatial MCA generations. The JSON manifest is
 * the sole commit point. New generations never overwrite bytes reachable from
 * an older manifest, including interrupted multi-column edits. IO-owner only. */
public final class BuildingHybridStorage implements BuildingSceneStorage {
    private static final Gson JSON=new Gson();
    private static final java.util.regex.Pattern HASH=java.util.regex.Pattern.compile("[0-9a-f]{64}");
    private record Ref(String hash,String generation,BuildingDeltaFiles.Column column) {
        Ref {if(hash==null||!HASH.matcher(hash).matches()||(generation==null)!=(column==null))throw new IllegalArgumentException("Invalid prepared reference");if(generation!=null)uuid(generation);}
    }
    private record Snapshot(BuildingScene.Config config,Map<String,Ref> original,Map<String,Ref> base,Map<String,Map<String,Ref>> states,Map<String,BuildingScene.Box> initialized){}
    private record Manifest(int storageFormat,long revision,String pak,Snapshot draft,Snapshot published,boolean enabled,String lastCopyId,Snapshot playing,int extrasVersion,Map<String,String> extras){}
    private record Cache(String pak,IdentityHashMap<BuildingCellMap.Slice,Ref> refs){}
    @FunctionalInterface interface CommitHook {void run()throws IOException;}
    private final Path root;
    private final BuildingSceneDisk legacy;
    private final BuildingDeltaFiles.Factory deltas;
    private final CommitHook hook;
    private final Map<String,Cache> caches=new HashMap<>();
    private final Map<String,Manifest> committed=new LinkedHashMap<>();
    private final Set<String> preparation=new LinkedHashSet<>();
    private final Set<String> invalidExtras=new HashSet<>();
    private final Map<String,BuildingSceneStore.Entry> savedEntries=new HashMap<>();
    private final BuildingPreparedExtras extras;
    // One recent immutable MCA transaction, bounded across the entire store. Consume these same
    // encoded frames when building the PAK, avoiding thousands of immediate spatial reopens.
    private Map<Ref,byte[]> recentFrames=Map.of();
    private String recentBoard;
    private void rememberFrames(String id,Map<Ref,byte[]> frames){
        recentBoard=id;
        long bytes=0;for(byte[] value:frames.values())bytes+=value.length+192L;
        recentFrames=bytes<=16L*1024*1024?frames:Map.of();
    }
    private final Set<String> migrate=new HashSet<>();
    public BuildingHybridStorage(Path root,BuildingDeltaFiles.Factory deltas){this(root,deltas,BuildingPreparedExtras.NONE);}
    public BuildingHybridStorage(Path root,BuildingDeltaFiles.Factory deltas,BuildingPreparedExtras extras){this(root,deltas,()->{},extras);}
    BuildingHybridStorage(Path root,BuildingDeltaFiles.Factory deltas,CommitHook hook){this(root,deltas,hook,BuildingPreparedExtras.NONE);}
    private BuildingHybridStorage(Path root,BuildingDeltaFiles.Factory deltas,CommitHook hook,BuildingPreparedExtras extras){this.root=root;legacy=new BuildingSceneDisk(root);this.deltas=deltas;this.hook=hook;this.extras=extras;}
    @Override public boolean needsMigration(String id){return migrate.contains(id);}
    @Override public BuildingSceneStore.Entry read(Path path)throws IOException{
        BuildingFileReader.safe(path);
        int format=0;
        try(var reader=new JsonReader(Files.newBufferedReader(path))){reader.beginObject();while(reader.hasNext()){if(reader.nextName().equals("storageFormat")){format=reader.nextInt();break;}reader.skipValue();}}
        if(format!=4){var entry=legacy.read(path);migrate.add(entry.draft().config().id());return entry;}
        Manifest manifest;
        try(var reader=Files.newBufferedReader(path)){manifest=JSON.fromJson(reader,Manifest.class);}
        if(manifest==null||manifest.draft()==null||manifest.storageFormat()!=4)throw new IOException("Invalid hybrid manifest");
        String id=manifest.draft.config().id();uuid(id);uuid(manifest.pak);
        if(!path.getFileName().toString().equals(id+".json"))throw new IOException("Hybrid scene identity mismatch");
        var refs=new HashSet<Ref>();collect(manifest.draft,refs);if(manifest.published!=null)collect(manifest.published,refs);
        if(manifest.playing!=null)collect(manifest.playing,refs);
        var bytes=new HashMap<Ref,byte[]>();var needed=new HashSet<String>();
        for(var ref:refs)if(ref.generation==null)needed.add(ref.hash);
        try(var pak=new BuildingPreparedPak(owned(id,manifest.pak+".pak"))){
            var packed=pak.read(needed);for(var ref:refs)if(ref.generation==null)bytes.put(ref,packed.get(ref.hash));
        }
        var generations=new HashMap<String,Set<BuildingDeltaFiles.Column>>();
        for(var ref:refs)if(ref.generation!=null)generations.computeIfAbsent(ref.generation,k->new HashSet<>()).add(ref.column);
        for(var generation:generations.entrySet()){
            BuildingSceneStore.checkLoadingInterrupted();
            try(var files=deltas.open(owned(id,generation.getKey()),false)){
                for(var column:generation.getValue()){
                    var contents=files.read(column);
                    for(var content:contents.entrySet()){
                        var ref=new Ref(content.getKey(),generation.getKey(),column);if(!refs.contains(ref))continue;
                        if(!BuildingPreparedPak.hash(content.getValue()).equals(ref.hash))throw new IOException("MCA content hash mismatch");bytes.put(ref,content.getValue());
                    }
                }
            }
        }
        var cache=new IdentityHashMap<BuildingCellMap.Slice,Ref>();var decoded=new HashMap<String,BuildingCellMap.Slice>();
        var draft=restore(manifest.draft,bytes,cache,decoded);
        var published=manifest.published==null?null:manifest.draft.equals(manifest.published)?draft:restore(manifest.published,bytes,cache,decoded);
        var playing=manifest.playing==null?null:restore(manifest.playing,bytes,cache,decoded);
        var entry=new BuildingSceneStore.Entry(manifest.revision,draft,published,manifest.enabled,manifest.lastCopyId,playing);
        caches.put(id,new Cache(manifest.pak,cache));savedEntries.put(id,entry);remember(id,manifest);
        if(extras.version()>0&&manifest.extrasVersion==extras.version()&&manifest.extras!=null){
            try(var pak=new BuildingPreparedPak(owned(id,manifest.pak+".pak"))){
                if(manifest.extras.size()>262144)throw new IOException("Too many prepared extras");
                long budget=0;for(String hash:manifest.extras.values())if((budget+=pak.size(hash))>128L*1024*1024)throw new IOException("Prepared extras exceed budget");
                var frames=pak.read(manifest.extras.values());var named=new LinkedHashMap<String,byte[]>();long total=0;
                for(var row:manifest.extras.entrySet()){byte[] frame=frames.get(row.getValue());if((total+=frame.length)>128L*1024*1024)throw new IOException("Prepared extras exceed budget");named.put(row.getKey(),frame);}
                extras.loaded(entry,named);
            }catch(IOException|RuntimeException invalid){
                System.getLogger(BuildingHybridStorage.class.getName()).log(System.Logger.Level.WARNING,"Derived building data unavailable; structural source retained and preparation scheduled",invalid);invalidExtras.add(id);preparation.add(id);
            }
        }
        return entry;
    }
    private static void collect(Snapshot snapshot,Set<Ref> refs)throws IOException{
        if(snapshot.config==null||snapshot.original==null||snapshot.base==null||snapshot.states==null||snapshot.initialized==null)throw new IOException("Incomplete hybrid snapshot");
        refs.addAll(snapshot.original.values());refs.addAll(snapshot.base.values());for(var state:snapshot.states.values())refs.addAll(state.values());
        if(refs.contains(null)||refs.size()>2_000_000)throw new IOException("Invalid hybrid references");
    }
    private static BuildingScene.Recording restore(Snapshot s,Map<Ref,byte[]> bytes,IdentityHashMap<BuildingCellMap.Slice,Ref> cache,Map<String,BuildingCellMap.Slice> decoded)throws IOException{
        var original=restoreCells(s.original,bytes,cache,decoded);var base=restoreCells(s.base,bytes,cache,decoded);var states=new LinkedHashMap<String,Map<String,BuildingScene.Cell>>();
        coverage(original,base);
        for(var state:s.states.entrySet()){var cells=restoreCells(state.getValue(),bytes,cache,decoded);coverage(original,cells);states.put(state.getKey(),cells);}
        return new BuildingScene.Recording(s.config,original,base,states,s.initialized);
    }
    private static BuildingCellMap restoreCells(Map<String,Ref> refs,Map<Ref,byte[]> bytes,IdentityHashMap<BuildingCellMap.Slice,Ref> cache,Map<String,BuildingCellMap.Slice> decoded)throws IOException{
        var slices=new HashMap<String,BuildingCellMap.Slice>();
        for(var row:refs.entrySet()){
            BuildingSceneStore.checkLoadingInterrupted();String key=row.getKey()+":"+row.getValue().hash;var slice=decoded.get(key);
            if(slice==null){var data=bytes.get(row.getValue());if(data==null)throw new IOException("Missing hybrid slice");slice=BuildingPreparedSlice.decode(row.getKey(),data);decoded.put(key,slice);}
            slices.put(row.getKey(),slice);cache.put(slice,row.getValue());
        }
        return BuildingCellMap.fromSlices(slices);
    }
    private static void coverage(BuildingCellMap original,BuildingCellMap cells)throws IOException{
        for(var row:cells.storageSlices().entrySet()){
            var source=original.storageSlices().get(row.getKey());if(source==null)throw new IOException("Prepared slice missing original coverage");
            if(source==row.getValue()||source.size()==4096)continue;
            var extra=row.getValue().positionMask();extra.andNot(source.positionMask());if(!extra.isEmpty())throw new IOException("Prepared slice exceeds original coverage");
        }
    }
    @Override public void write(BuildingSceneStore.Entry entry)throws IOException{write(entry,false);}
    @Override public void writeBaseline(BuildingSceneStore.Entry entry)throws IOException{
        if(entry.published()==null)throw new IllegalArgumentException("Prepared publication requires a published baseline");
        write(entry,true);
    }
    private void write(BuildingSceneStore.Entry entry,boolean publication)throws IOException{
        String id=entry.draft().config().id();uuid(id);var before=caches.get(id);
        String generation=UUID.randomUUID().toString(),pak=before==null?generation:before.pak;
        // Even the first nonempty save goes through MCA. The empty container keeps
        // format 4 readable by existing readers until automatic preparation commits.
        if(before==null){BuildingPreparedPak.write(owned(id,pak+".pak"),Map.of());before=new Cache(pak,new IdentityHashMap<>());}
        var current=new IdentityHashMap<BuildingCellMap.Slice,Ref>();var byHash=new HashMap<String,Ref>();
        if(before!=null)for(var ref:before.refs.values())byHash.putIfAbsent(ref.hash,ref);
        var pending=new LinkedHashMap<Ref,byte[]>();
        var uniforms=new HashMap<BuildingScene.Cell,Uniform>();
        var draft=snapshot(entry.draft(),before,current,byHash,pending,uniforms,generation);
        var published=entry.published()==null?null:entry.published()==entry.draft()?draft:snapshot(entry.published(),before,current,byHash,pending,uniforms,generation);
        // Gameplay never becomes the authoring baseline, including a re-publication:
        // only its differences from the freshly prepared pack enter the MCA layer.
        var playing=entry.playing()==null?null:snapshot(entry.playing(),before,current,byHash,pending,uniforms,generation);
        if(!pending.isEmpty()){
            var columns=new LinkedHashMap<BuildingDeltaFiles.Column,Map<String,byte[]>>();
            pending.forEach((ref,bytes)->columns.computeIfAbsent(ref.column,k->new LinkedHashMap<>()).put(ref.hash,bytes));
            try(var files=deltas.open(owned(id,generation),true)){for(var column:columns.entrySet())files.write(column.getKey(),column.getValue());}
        }
        var old=committed.get(id);boolean same=old!=null&&Objects.equals(old.draft,draft)&&Objects.equals(old.published==null?old.draft:old.published,published==null?draft:published);
        var manifest=new Manifest(4,entry.revision(),pak,draft,published,entry.enabled(),entry.lastCopyId(),playing,same?old.extrasVersion:0,same?old.extras:null);
        if(migrate.contains(id))backupLegacy(root.resolve(id+".json"),root.resolve(id+".legacy"));
        hook.run();atomic(root.resolve(id+".json"),JSON.toJson(manifest).getBytes(StandardCharsets.UTF_8));
        caches.put(id,new Cache(pak,current));migrate.remove(id);savedEntries.put(id,entry);remember(id,manifest);
        if(preparation.contains(id))rememberFrames(id,pending);else if(id.equals(recentBoard))rememberFrames(id,Map.of());
        // Keep old generations and legacy slices for explicit recovery/cleanup.
        // Never recursively delete unknown data on the save or startup path.
    }
    private void remember(String id,Manifest manifest)throws IOException{
        committed.put(id,manifest);
        var refs=new HashSet<Ref>();collect(manifest.draft,refs);if(manifest.published!=null)collect(manifest.published,refs);
        // Physical consolidation never promotes unique gameplay data into the
        // authoring baseline. Shared baseline hashes can still be reused by play.
        if(invalidExtras.contains(id)||refs.stream().anyMatch(ref->ref.generation!=null)||extras.version()>0&&manifest.extrasVersion!=extras.version())preparation.add(id);else preparation.remove(id);
    }
    @Override public boolean preparePending()throws IOException{
        if(preparation.isEmpty())return false;
        String id=preparation.iterator().next();preparation.remove(id);preparation.add(id);var manifest=committed.get(id);
        Path path=root.resolve(id+".json");BuildingFileReader.safe(path);byte[] original=Files.readAllBytes(path);
        if(!JSON.fromJson(new String(original,StandardCharsets.UTF_8),Manifest.class).equals(manifest))throw new IOException("Building manifest changed outside its IO owner");
        var refs=new HashSet<Ref>();collect(manifest.draft,refs);if(manifest.published!=null)collect(manifest.published,refs);
        var contents=new LinkedHashMap<String,byte[]>();var packed=new HashSet<String>();
        var generations=new LinkedHashMap<String,Set<BuildingDeltaFiles.Column>>();
        for(var ref:refs){
            byte[] recent=id.equals(recentBoard)?recentFrames.get(ref):null;
            if(recent!=null)contents.put(ref.hash,recent);
            else if(ref.generation==null)packed.add(ref.hash);
            else generations.computeIfAbsent(ref.generation,k->new LinkedHashSet<>()).add(ref.column);
        }
        try(var old=new BuildingPreparedPak(owned(id,manifest.pak+".pak"))){contents.putAll(old.read(packed));}
        for(var generation:generations.entrySet()){
            BuildingSceneStore.checkLoadingInterrupted();
            try(var files=deltas.open(owned(id,generation.getKey()),false)){
                for(var column:generation.getValue())for(var row:files.read(column).entrySet()){
                    if(!refs.contains(new Ref(row.getKey(),generation.getKey(),column)))continue;
                    if(!BuildingPreparedPak.hash(row.getValue()).equals(row.getKey()))throw new IOException("MCA preparation checksum mismatch");contents.put(row.getKey(),row.getValue());
                }
            }
        }
        for(var ref:refs)if(!contents.containsKey(ref.hash))throw new IOException("Missing MCA preparation content");
        Map<String,byte[]> named;
        if(!invalidExtras.contains(id)&&manifest.extrasVersion==extras.version()&&manifest.extras!=null&&!manifest.extras.isEmpty()){
            try(var old=new BuildingPreparedPak(owned(id,manifest.pak+".pak"))){
                var frames=old.read(manifest.extras.values());named=new LinkedHashMap<>();for(var row:manifest.extras.entrySet())named.put(row.getKey(),frames.get(row.getValue()));
            }
        }else named=extras.prepare(savedEntries.get(id));
        var extraRefs=new LinkedHashMap<String,String>();long extraBytes=0;
        if(named.size()>262144)throw new IOException("Too many prepared extras");
        for(var row:named.entrySet()){
            byte[] frame=row.getValue();if(row.getKey().length()>512||(extraBytes+=frame.length)>128L*1024*1024)throw new IOException("Prepared extras exceed budget");
            String hash=BuildingPreparedPak.hash(frame);contents.put(hash,frame);extraRefs.put(row.getKey(),hash);
        }
        String pak=UUID.randomUUID().toString();Path target=owned(id,pak+".pak");BuildingPreparedPak.write(target,contents);
        // Verify the bytes just written, not the pre-write buffers. Batches bound
        // verification memory without weakening the hash/length/directory checks.
        try(var check=new BuildingPreparedPak(target)){
            if(!check.hashes().equals(contents.keySet()))throw new IOException("Prepared PAK directory mismatch");
            var hashes=new ArrayList<>(check.hashes());for(int i=0;i<hashes.size();i+=64){BuildingSceneStore.checkLoadingInterrupted();check.read(hashes.subList(i,Math.min(i+64,hashes.size())));}
        }
        var next=new Manifest(4,manifest.revision,pak,repack(manifest.draft,contents.keySet()),repack(manifest.published,contents.keySet()),manifest.enabled,manifest.lastCopyId,repack(manifest.playing,contents.keySet()),extras.version(),extraRefs);
        hook.run();BuildingSceneStore.checkLoadingInterrupted();BuildingFileReader.safe(path);
        if(!Arrays.equals(original,Files.readAllBytes(path)))throw new IOException("Building manifest changed during preparation");
        atomic(path,JSON.toJson(next).getBytes(StandardCharsets.UTF_8));
        var updated=new IdentityHashMap<BuildingCellMap.Slice,Ref>();caches.get(id).refs.forEach((slice,ref)->updated.put(slice,contents.containsKey(ref.hash)?new Ref(ref.hash,null,null):ref));
        if(id.equals(recentBoard))rememberFrames(id,Map.of());
        caches.put(id,new Cache(pak,updated));invalidExtras.remove(id);remember(id,next);
        try{extras.loaded(savedEntries.get(id),named);}
        catch(IOException|RuntimeException unavailable){invalidExtras.add(id);preparation.add(id);throw new IOException("Prepared PAK committed, but derived data could not be published; source remains available",unavailable);}
        return true;
    }
    private static Snapshot repack(Snapshot source,Set<String> packed){
        if(source==null)return null;var states=new TreeMap<String,Map<String,Ref>>();source.states.forEach((key,value)->states.put(key,repack(value,packed)));
        return new Snapshot(source.config,repack(source.original,packed),repack(source.base,packed),states,source.initialized);
    }
    private static Map<String,Ref> repack(Map<String,Ref> source,Set<String> packed){
        var result=new TreeMap<String,Ref>();source.forEach((key,ref)->result.put(key,packed.contains(ref.hash)?new Ref(ref.hash,null,null):ref));return result;
    }
    /** The legacy manifest is recovery data, not an existence marker. A failed
     * copy/force/verification must leave the old manifest as the only commit. */
    private static void backupLegacy(Path source,Path backup)throws IOException{
        BuildingFileReader.safe(source);SafePathAncestors.validateRealAncestors(backup);
        if(Files.exists(backup,LinkOption.NOFOLLOW_LINKS)){
            verifyLegacyBackup(source,backup);
            try(var out=FileChannel.open(backup,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){out.force(true);}
            return;
        }
        Path temp=Files.createTempFile(backup.getParent(),"legacy-",".tmp");
        try{
            try(var in=FileChannel.open(source,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS);
                var out=FileChannel.open(temp,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
                var buffer=ByteBuffer.allocate(64*1024);
                while(true){
                    BuildingSceneStore.checkLoadingInterrupted();int count=in.read(buffer);if(count<0)break;
                    if(count==0)throw new IOException("Legacy backup read made no progress");
                    buffer.flip();while(buffer.hasRemaining())if(out.write(buffer)==0)throw new IOException("Legacy backup write made no progress");buffer.clear();
                }
                out.force(true);
            }
            verifyLegacyBackup(source,temp);
            BuildingSceneStore.checkLoadingInterrupted();SafePathAncestors.validateRealAncestors(backup);
            // The storage has one IO owner. Do not replace an existing recovery
            // file, even if a prior interrupted attempt created it meanwhile.
            if(Files.exists(backup,LinkOption.NOFOLLOW_LINKS)){
                verifyLegacyBackup(source,backup);
                try(var out=FileChannel.open(backup,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){out.force(true);}
            }else Files.move(temp,backup,StandardCopyOption.ATOMIC_MOVE);
        }finally{Files.deleteIfExists(temp);}
    }
    private static void verifyLegacyBackup(Path source,Path backup)throws IOException{
        BuildingFileReader.safe(source);BuildingFileReader.safe(backup);
        if(Files.mismatch(source,backup)!=-1)throw new IOException("Legacy backup differs from source; refusing to replace recovery data");
    }
    private record Uniform(Ref ref, com.reality.common.creator.building.cache.BuildingLayerCompiler.Compiled compiled){}
    private static Snapshot snapshot(BuildingScene.Recording recording,Cache before,IdentityHashMap<BuildingCellMap.Slice,Ref> current,Map<String,Ref> byHash,Map<Ref,byte[]> pending,Map<BuildingScene.Cell,Uniform> uniforms,String generation)throws IOException{
        var states=new LinkedHashMap<String,Map<String,Ref>>();for(var state:recording.states().entrySet())states.put(state.getKey(),snapshotCells(state.getValue(),before,current,byHash,pending,uniforms,generation));
        return new Snapshot(recording.config(),snapshotCells(recording.original(),before,current,byHash,pending,uniforms,generation),snapshotCells(recording.base(),before,current,byHash,pending,uniforms,generation),states,recording.initialized());
    }
    private static Map<String,Ref> snapshotCells(Map<String,BuildingScene.Cell> cells,Cache before,IdentityHashMap<BuildingCellMap.Slice,Ref> current,Map<String,Ref> byHash,Map<Ref,byte[]> pending,Map<BuildingScene.Cell,Uniform> uniforms,String generation)throws IOException{
        var result=new TreeMap<String,Ref>();
        for(var row:BuildingCellMap.copyOf(cells).storageSlices().entrySet()){
            BuildingSceneStore.checkLoadingInterrupted();var slice=row.getValue();var ref=current.get(slice);if(ref==null&&before!=null)ref=before.refs.get(slice);
            if(ref==null){
                var value=slice.size()==4096 && slice.kinds().size()==1 ? slice.kinds().iterator().next() : null;
                var shared=value==null ? null : uniforms.get(value);
                if(shared!=null){
                    ref=shared.ref();
                    slice.prepared=shared.compiled();
                    slice.preparedSource();
                }else{
                    var bytes=BuildingPreparedSlice.encode(slice);
                    String hash=BuildingPreparedPak.hash(bytes);
                    ref=byHash.get(hash);
                    if(ref==null){
                        var section=BuildingScene.Pos.parse(row.getKey());
                        ref=new Ref(hash,generation,new BuildingDeltaFiles.Column(section.x(),section.z()));
                        byHash.put(hash,ref);
                        pending.put(ref,bytes);
                    }
                    if(value!=null)uniforms.put(value,new Uniform(ref,slice.prepared));
                }
            }
            result.put(row.getKey(),ref);current.put(slice,ref);
        }
        return result;
    }
    private Path owned(String id,String child)throws IOException{
        uuid(id);if(child.endsWith(".pak"))uuid(child.substring(0,child.length()-4));else uuid(child);
        Path path=root.resolve(id+".hybrid").resolve(child);SafePathAncestors.validateRealAncestors(path);if(Files.isSymbolicLink(path))throw new IOException("Hybrid path must not be a link");return path;
    }
    private static void uuid(String value){if(!UUID.fromString(value).toString().equals(value))throw new IllegalArgumentException("Noncanonical storage identity");}
    private static void atomic(Path path,byte[] bytes)throws IOException{
        SafePathAncestors.validateRealAncestors(path);if(Files.isSymbolicLink(path))throw new IOException("Manifest must not be a link");Files.createDirectories(path.getParent());
        Path temp=Files.createTempFile(path.getParent(),"hybrid-",".tmp");
        try{
            try(var out=FileChannel.open(temp,StandardOpenOption.WRITE)){var buffer=ByteBuffer.wrap(bytes);while(buffer.hasRemaining())out.write(buffer);out.force(true);}
            Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(temp);}
    }
    @Override public void removeManifest(String id)throws IOException{legacy.removeManifest(id);if(id.equals(recentBoard))rememberFrames(id,Map.of());caches.remove(id);migrate.remove(id);committed.remove(id);preparation.remove(id);invalidExtras.remove(id);savedEntries.remove(id);}
    @Override public void removeUnusedSlices(String id){legacy.removeUnusedSlices(id);}
}
