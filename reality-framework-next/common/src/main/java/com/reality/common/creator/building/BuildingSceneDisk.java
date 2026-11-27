package com.reality.common.creator.building;


import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** IO-worker-owned spatial storage. The small manifest is the commit point; immutable
 * 16x16x16 slices are written only when changed and reused by draft/published snapshots. */
final class BuildingSceneDisk implements BuildingSceneStorage {
    private static final Gson JSON=new Gson();
    private static final java.lang.reflect.Type CELLS=new TypeToken<Map<String,BuildingScene.Cell>>(){}.getType();
    private record Snapshot(BuildingScene.Config config,Map<String,String> original,Map<String,String> base,Map<String,Map<String,String>> states,Map<String,BuildingScene.Box> initialized){}
    private record Manifest(int storageFormat,long revision,Snapshot draft,Snapshot published,boolean enabled,String lastCopyId){}
    private record Part(int sliceFormat,List<String> palette,int[] positions,int[] values,int[] runs){}
    private static final class Cache {final IdentityHashMap<BuildingCellMap.Slice,String> refs=new IdentityHashMap<>();Set<String> files(){return new HashSet<>(refs.values());}}
    record Stats(long slices,long cells,long bytes){}
    @FunctionalInterface interface CommitHook {void run()throws IOException;}
    private final Path root;
    private final CommitHook beforeCommit;
    private final Map<String,Cache> cached=new HashMap<>();
    private volatile Stats lastWrite=new Stats(0,0,0);
    BuildingSceneDisk(Path root){this(root,()->{});}
    BuildingSceneDisk(Path root,CommitHook beforeCommit){this.root=root;this.beforeCommit=beforeCommit;}
    Stats lastWrite(){return lastWrite;}
    public BuildingSceneStore.Entry read(Path file)throws IOException{
        boolean manifest=isManifest(file);
        try(var reader=new JsonReader(Files.newBufferedReader(file,StandardCharsets.UTF_8))){
            // Existing worlds are read as-is and converted once, on their next actual save.
            if(!manifest)return new BuildingSceneLegacyReader().read(reader);
            var m=JSON.getAdapter(Manifest.class).read(reader);if(reader.peek()!=JsonToken.END_DOCUMENT)throw new IOException("建筑记录末尾有多余内容");if((m.storageFormat()!=2&&m.storageFormat()!=3)||m.draft()==null)throw new IOException("不支持的建筑分片格式");
            String id=m.draft().config().id();if(!file.getFileName().toString().equals(id+".json"))throw new IOException("建筑分片身份不符");
            var cache=new Cache();var loaded=new HashMap<String,BuildingCellMap.Slice>();
            var draft=readSnapshot(id,m.draft(),cache,loaded);
            // Equal manifests reference the exact same immutable slices/config.
            // Validate once instead of walking millions of coordinates twice.
            var published=m.published()==null?null:m.draft().equals(m.published())?draft:readSnapshot(id,m.published(),cache,loaded);
            var result=new BuildingSceneStore.Entry(m.revision(),draft,published,m.enabled(),m.lastCopyId());cached.put(id,cache);return result;
        }
    }
    private static boolean isManifest(Path file)throws IOException{
        // Probe without allocating a JSON tree; accept storageFormat in any field order.
        try(var reader=new JsonReader(Files.newBufferedReader(file,StandardCharsets.UTF_8))){
            reader.beginObject();while(reader.hasNext()){if(reader.nextName().equals("storageFormat"))return true;reader.skipValue();}reader.endObject();return false;
        }
    }
    private BuildingScene.Recording readSnapshot(String id,Snapshot s,Cache cache,Map<String,BuildingCellMap.Slice> loaded)throws IOException{
        var original=readCells(id,s.original(),cache,loaded);var base=readCells(id,s.base(),cache,loaded);var states=new LinkedHashMap<String,Map<String,BuildingScene.Cell>>();
        for(var e:s.states().entrySet())states.put(e.getKey(),readCells(id,e.getValue(),cache,loaded));
        requireOriginalCoordinates(original,base);
        for(var cells:states.values())requireOriginalCoordinates(original,(BuildingCellMap)cells);
        return new BuildingScene.Recording(s.config(),original,base,states,s.initialized());
    }
    /** All slices have already passed readCells' canonical-coordinate and section
     * checks. A full 4096-key original slice proves coverage; sparse slices compare
     * exact position masks in the validated common section. Missing and explicit
     * air stay distinct, without constructing world-coordinate strings again. */
    private static void requireOriginalCoordinates(BuildingCellMap original,BuildingCellMap cells)throws IOException{
        for(var entry:cells.storageSlices().entrySet()){
            var source=original.storageSlices().get(entry.getKey());var target=entry.getValue();
            if(source==target)continue;
            if(source==null)throw new IOException("建筑分片缺少原始坐标");
            if(source.size()!=4096){
                var missing=target.positionMask();missing.andNot(source.positionMask());
                if(!missing.isEmpty())throw new IOException("建筑分片缺少原始坐标");
            }
        }
    }
    private BuildingCellMap readCells(String id,Map<String,String> refs,Cache cache,Map<String,BuildingCellMap.Slice> loaded)throws IOException{
        var slices=new HashMap<String,BuildingCellMap.Slice>();
        try(var ahead=new BuildingSliceReadAhead(refs.values(),loaded.keySet(),ref->{
            BuildingSceneStore.checkLoadingInterrupted();
            try(var reader=Files.newBufferedReader(part(id,ref),StandardCharsets.UTF_8)){
                var text=new StringBuilder(1024);char[] buffer=new char[2048];int count;
                while((count=reader.read(buffer))!=-1){
                    BuildingSceneStore.checkLoadingInterrupted();
                    if(text.length()+count>BuildingSliceReadAhead.MAX_CHARS)return null;
                    text.append(buffer,0,count);
                }
                return text.toString();
            }
        })){
        for(var e:refs.entrySet()){
            BuildingSceneStore.checkLoadingInterrupted();
            var slice=loaded.get(e.getValue());
            if(slice==null){var text=ahead.take(e.getValue());try(java.io.Reader reader=text==null?Files.newBufferedReader(part(id,e.getValue()),StandardCharsets.UTF_8):new java.io.StringReader(text)){
                var json=JsonParser.parseReader(reader).getAsJsonObject();Map<String,BuildingScene.Cell> cells=json.has("sliceFormat")?expand(e.getKey(),JSON.fromJson(json,Part.class)):JSON.fromJson(json,CELLS);if(cells==null||cells.isEmpty()||cells.size()>4096)throw new IOException("建筑分片大小无效");
                var grouped=BuildingCellMap.copyOf(cells).storageSlices();if(grouped.size()!=1||!grouped.containsKey(e.getKey()))throw new IOException("建筑分片坐标不符");slice=grouped.get(e.getKey());loaded.put(e.getValue(),slice);
            }}
            if(!BuildingCellMap.section(slice.keySet().iterator().next()).equals(e.getKey()))throw new IOException("建筑分片引用坐标不符");
            slices.put(e.getKey(),slice);cache.refs.put(slice,e.getValue());
        }
        }
        return BuildingCellMap.fromSlices(slices);
    }
    public void write(BuildingSceneStore.Entry entry)throws IOException{
        if(entry.playing()!=null)throw new IOException("游玩增量需要 PAK/MCA 建筑存储，旧格式不能丢弃增量后保存");
        String id=entry.draft().config().id();var before=cached.getOrDefault(id,new Cache());var next=new Cache();var created=new ArrayList<Path>();long[] stats={0,0,0};boolean committed=false;
        try{
            var draft=snapshot(id,entry.draft(),before,next,created,stats);var published=entry.published()==null?null:snapshot(id,entry.published(),before,next,created,stats);
            var manifest=new Manifest(3,entry.revision(),draft,published,entry.enabled(),entry.lastCopyId());
            beforeCommit.run();atomic(root.resolve(id+".json"),manifest,true);committed=true;cached.put(id,next);lastWrite=new Stats(stats[0],stats[1],stats[2]);
        }finally{if(!committed)for(var path:created)try{Files.deleteIfExists(path);}catch(IOException ignored){/* An unreferenced slice cannot change the last committed manifest. */}}
        var obsolete=before.files();obsolete.removeAll(next.files());for(String ref:obsolete)try{Files.deleteIfExists(part(id,ref));}catch(IOException e){System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,"Unused building slice retained after save",e);}
    }
    private Snapshot snapshot(String id,BuildingScene.Recording r,Cache before,Cache next,List<Path> created,long[] stats)throws IOException{
        var states=new LinkedHashMap<String,Map<String,String>>();for(var e:r.states().entrySet())states.put(e.getKey(),writeCells(id,e.getValue(),before,next,created,stats));
        return new Snapshot(r.config(),writeCells(id,r.original(),before,next,created,stats),writeCells(id,r.base(),before,next,created,stats),states,r.initialized());
    }
    private Map<String,String> writeCells(String id,Map<String,BuildingScene.Cell> cells,Cache before,Cache next,List<Path> created,long[] stats)throws IOException{
        var refs=new TreeMap<String,String>();
        for(var e:BuildingCellMap.copyOf(cells).storageSlices().entrySet()){
            var slice=e.getValue();String ref=next.refs.get(slice);if(ref==null)ref=before.refs.get(slice);
            if(ref==null){ref=UUID.randomUUID().toString();var path=part(id,ref);atomic(path,compact(slice),false);created.add(path);stats[0]++;stats[1]+=slice.size();stats[2]+=Files.size(path);}
            next.refs.put(slice,ref);refs.put(e.getKey(),ref);
        }
        return refs;
    }
    private static Part compact(BuildingCellMap.Slice cells){
        var palette=new LinkedHashMap<String,Integer>();var indices=new int[4096];Arrays.fill(indices,-1);
        cells.forEach((key,cell)->{var p=BuildingScene.Pos.parse(key);int pos=(p.x()&15)<<8|(p.y()&15)<<4|(p.z()&15);indices[pos]=palette.computeIfAbsent(cell.block(),k->palette.size());});
        int[] positions=cells.size()==4096?null:new int[cells.size()],values=new int[cells.size()];int count=0;
        for(int i=0;i<4096;i++)if(indices[i]>=0){if(positions!=null)positions[count]=i;values[count++]=indices[i];}
        if(palette.size()==1)return new Part(1,List.copyOf(palette.keySet()),positions,null,null);
        int[] runBuffer=new int[values.length*2];int runCount=0;
        for(int start=0;start<values.length;){
            int end=start+1;while(end<values.length&&values[end]==values[start])end++;
            runBuffer[runCount++]=end-start;
            runBuffer[runCount++]=values[start];
            start=end;
        }
        return runCount<values.length?new Part(1,List.copyOf(palette.keySet()),positions,null,Arrays.copyOf(runBuffer,runCount)):new Part(1,List.copyOf(palette.keySet()),positions,values,null);
    }
    private static Map<String,BuildingScene.Cell> expand(String section,Part part)throws IOException{
        if(part.sliceFormat()!=1||part.palette()==null||part.palette().isEmpty()||part.palette().size()>4096)throw new IOException("建筑分片调色板无效");
        var components=section.split(",",-1);if(components.length!=3)throw new IOException("建筑分片坐标无效");int x=Integer.parseInt(components[0]),y=Integer.parseInt(components[1]),z=Integer.parseInt(components[2]);
        // Validate section coordinates before shifting, including negative sections.
        if(x<(-30_000_000>>4)||x>(30_000_000>>4)||z<(-30_000_000>>4)||z>(30_000_000>>4)||y<(-2048>>4)||y>(2047>>4))throw new IOException("建筑分片坐标超出范围");
        int count=part.positions()==null?4096:part.positions().length;if(count<1||count>4096)throw new IOException("建筑分片位置数无效");
        var palette=part.palette().stream().map(BuildingScene.Cell::new).toList();int[] values=part.values();
        if(part.runs()!=null){if(values!=null||part.runs().length%2!=0||part.runs().length>8192)throw new IOException("建筑分片游程无效");values=new int[count];int offset=0;for(int i=0;i<part.runs().length;i+=2){int length=part.runs()[i],value=part.runs()[i+1];if(length<=0||length>count-offset||value<0||value>=palette.size())throw new IOException("建筑分片游程越界");Arrays.fill(values,offset,offset+length,value);offset+=length;}if(offset!=count)throw new IOException("建筑分片游程缺失");}
        if(values==null&&palette.size()!=1||values!=null&&values.length!=count)throw new IOException("建筑分片索引数无效");
        if(part.positions()==null&&part.values()==null&&part.runs()==null&&palette.size()==1)
            return BuildingCellMap.uniformSection(x,y,z,palette.getFirst());
        if(part.positions()==null){
            for(int value:values)if(value<0||value>=palette.size())throw new IOException("建筑分片索引无效");
            return BuildingCellMap.paletteSection(x,y,z,palette,values);
        }
        // Tiny sparse maps keep the smaller bucket representation. Large sparse
        // maps avoid allocating/reparsing the same world-coordinate keys twice.
        if(count>=128){
            var seen=new BitSet(4096);
            for(int i=0;i<count;i++){int local=part.positions()[i],value=values==null?0:values[i];if(local<0||local>=4096||seen.get(local)||value<0||value>=palette.size())throw new IOException("建筑分片索引无效");seen.set(local);}
            return BuildingCellMap.sparseSection(x,y,z,palette,part.positions(),values);
        }
        var cells=new HashMap<String,BuildingScene.Cell>();var seen=new BitSet(4096);
        for(int i=0;i<count;i++){int local=part.positions()==null?i:part.positions()[i],value=values==null?0:values[i];if(local<0||local>=4096||seen.get(local)||value<0||value>=palette.size())throw new IOException("建筑分片索引无效");seen.set(local);var pos=new BuildingScene.Pos((x<<4)+(local>>8),(y<<4)+(local>>4&15),(z<<4)+(local&15));cells.put(pos.key(),palette.get(value));}
        return cells;
    }
    public void removeManifest(String id)throws IOException{
        UUID.fromString(id);var file=root.resolve(id+".json");com.reality.common.path.SafePathAncestors.validateRealAncestors(file);if(Files.isSymbolicLink(file))throw new IOException("建筑文件不能为链接");Files.deleteIfExists(file);cached.remove(id);
    }
    public void removeUnusedSlices(String id){
        // Only this scene's owned, UUID-named slice files are eligible; never recurse into other data.
        try{UUID.fromString(id);if(Files.exists(root.resolve(id+".json")))return;var dir=root.resolve(id+".slices");com.reality.common.path.SafePathAncestors.validateRealAncestors(dir);if(!Files.isDirectory(dir))return;
            try(var files=Files.newDirectoryStream(dir,"*.json")){for(var path:files){String name=path.getFileName().toString();try{String ref=name.substring(0,name.length()-5);if(name.equals(UUID.fromString(ref)+".json")&&!Files.isSymbolicLink(path)&&Files.isRegularFile(path))Files.deleteIfExists(path);}catch(IllegalArgumentException ignored){}}}
            try{Files.delete(dir);}catch(DirectoryNotEmptyException ignored){}
        }catch(IOException e){System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,"Building deleted; unused slice files retained after cleanup failure",e);}
    }
    private Path part(String id,String ref)throws IOException{
        if(!UUID.fromString(id).toString().equals(id)||!UUID.fromString(ref).toString().equals(ref))throw new IOException("建筑分片文件名无效");
        var path=root.resolve(id+".slices").resolve(ref+".json");com.reality.common.path.SafePathAncestors.validateRealAncestors(path);if(Files.isSymbolicLink(path))throw new IOException("建筑分片不能为链接");return path;
    }
    private void atomic(Path target,Object value,boolean replace)throws IOException{
        com.reality.common.path.SafePathAncestors.validateRealAncestors(target);if(Files.isSymbolicLink(target))throw new IOException("建筑文件不能为链接");Files.createDirectories(target.getParent());var temp=Files.createTempFile(target.getParent(),"slice-",".tmp");
        try{try(var writer=Files.newBufferedWriter(temp,StandardCharsets.UTF_8)){JSON.toJson(value,writer);}if(replace)Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);else Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE);}finally{Files.deleteIfExists(temp);}
    }
}
