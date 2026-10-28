package com.reality.common.creator.trigger;


import com.reality.common.path.DefaultRealityPathService;
import java.io.*;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Authoritative lineage for delayed variable-change work. Saved waits/progress carry IDs,
 * not stale copies of visited sets. Ordinary immediate changes never write this ledger. */
public final class CanvasChangeOrigins {
    public static final int MAX_ROOTS=64,MAX_VISITED=65_536,MAX_RECORDS=65_536;
    private static final int MAX_RECORD_BYTES=8*1024*1024;
    private static final long MAX_BYTES=128L*1024*1024,UPDATE_RESERVE=16L*1024*1024;
    public record Trace(Set<UUID> roots){
        public Trace{roots=Set.copyOf(roots);if(roots.isEmpty()||roots.size()>MAX_ROOTS)throw new IllegalArgumentException("数值连锁来源数量无效");}
    }
    private record Record(int format,UUID id,Set<CanvasChangeQueue.Key> visited){
        Record{Objects.requireNonNull(id);visited=Set.copyOf(visited);if(format!=1||visited.size()>MAX_VISITED)throw new IllegalArgumentException("数值连锁记录版本或容量无效");}
    }
    static final class Origin {
        final UUID id;final Set<CanvasChangeQueue.Key> visited=new HashSet<>();boolean durable,failed;
        Origin(UUID id){this.id=id;}
    }
    static final class Context {
        final List<Origin> roots;
        Context(Collection<Origin> roots){this.roots=List.copyOf(roots);if(this.roots.isEmpty()||this.roots.size()>MAX_ROOTS)throw new IllegalArgumentException("数值组合关联的独立来源超过安全容量");}
    }
    private final Path root;
    private final Map<UUID,WeakReference<Origin>> live=new HashMap<>();
    private int records;private long bytes;
    public CanvasChangeOrigins(){root=null;}
    public CanvasChangeOrigins(Path data)throws IOException{
        root=data.toAbsolutePath().normalize().resolve("change-origins");safe(root);
        if(!Files.exists(root))return;
        try(var paths=Files.newDirectoryStream(root)){
            int scanned=0;for(var file:paths){
                if(++scanned>MAX_RECORDS+1024)throw new IOException("数值连锁历史文件过多，未自动删除");
                safeFile(file);bytes=Math.addExact(bytes,Files.size(file));if(file.getFileName().toString().endsWith(".json"))records++;
            }
        }catch(ArithmeticException invalid){throw new IOException("数值连锁历史大小无效",invalid);}
    }
    Context fresh(){return new Context(List.of(new Origin(UUID.randomUUID())));}
    boolean contains(Context context,CanvasChangeQueue.Key key){return context.roots.stream().anyMatch(o->o.visited.contains(key));}
    void mark(Context context,Collection<CanvasChangeQueue.Key> keys){
        for(var origin:context.roots){require(origin);long extra=keys.stream().distinct().filter(k->!origin.visited.contains(k)).count();if(extra>MAX_VISITED-origin.visited.size())throw new IllegalStateException("数值连锁规模超过安全预算，已停止监听");}
        for(var origin:context.roots){var next=new HashSet<>(origin.visited);if(next.addAll(keys))replace(origin,next);}
    }
    /** False guards did not execute. Undo only the provisional current key, never previous
     * successful visits. A crash before this removal is intentionally fail-closed. */
    void unmark(Context context,CanvasChangeQueue.Key key){for(var origin:context.roots)if(origin.visited.contains(key)){var next=new HashSet<>(origin.visited);next.remove(key);replace(origin,next);}}
    void unmark(Origin origin,Set<CanvasChangeQueue.Key> added){if(added.isEmpty())return;var next=new HashSet<>(origin.visited);if(next.removeAll(added))replace(origin,next);}
    Trace capture(Context context){
        if(context==null)return null;
        if(root==null)throw new IllegalStateException("数值连锁持久存储不可用，未接受等待或组合进度");
        var ids=new HashSet<UUID>();for(var origin:context.roots){require(origin);if(!origin.durable){write(origin,origin.visited);origin.durable=true;remember(origin);}ids.add(origin.id);}return new Trace(ids);
    }
    Context join(Context current,Trace trace){
        if(trace==null)return current;
        var joined=new LinkedHashMap<UUID,Origin>();if(current!=null)current.roots.forEach(o->joined.put(o.id,o));
        for(var id:trace.roots())joined.computeIfAbsent(id,this::restore);
        joined.values().forEach(CanvasChangeOrigins::require);return new Context(joined.values());
    }
    private Origin restore(UUID id){
        if(root==null)throw new IllegalStateException("数值连锁账本不可用，未将旧流程当作新事件");
        var reference=live.get(id);var found=reference==null?null:reference.get();if(found!=null){require(found);return found;}
        Path file=root.resolve(id+".json");
        try{
            safeFile(file);if(Files.size(file)>MAX_RECORD_BYTES)throw new IOException("数值连锁记录过大");
            var record=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(file),Record.class));if(!id.equals(record.id()))throw new IOException("数值连锁身份不一致");
            var origin=new Origin(id);origin.visited.addAll(record.visited());origin.durable=true;remember(origin);return origin;
        }catch(IOException|RuntimeException invalid){throw new IllegalStateException("数值连锁账本缺失或损坏，原等待保留，禁止另建来源绕过限制",invalid);}
    }
    private void remember(Origin origin){live.entrySet().removeIf(e->e.getValue().get()==null);if(live.size()>=4096&&!live.containsKey(origin.id))throw new IllegalStateException("同时活动的持久数值连锁超过 4096");live.put(origin.id,new WeakReference<>(origin));}
    private static void require(Origin origin){if(origin.failed)throw new IllegalStateException("本次数值连锁记录失败，停止派生流程");}
    private void replace(Origin origin,Set<CanvasChangeQueue.Key> next){require(origin);if(origin.durable)write(origin,next);origin.visited.clear();origin.visited.addAll(next);}
    private void write(Origin origin,Set<CanvasChangeQueue.Key> visited){
        try{
            safe(root);Files.createDirectories(root);var file=root.resolve(origin.id+".json");boolean exists=Files.exists(file,LinkOption.NOFOLLOW_LINKS);if(exists)safeFile(file);
            byte[] encoded=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new Record(1,origin.id,visited)).getBytes(StandardCharsets.UTF_8);
            long previous=exists?Files.size(file):0,nextBytes=bytes-previous+encoded.length;
            if(encoded.length>MAX_RECORD_BYTES||!exists&&(records>=MAX_RECORDS||nextBytes>MAX_BYTES-UPDATE_RESERVE)||nextBytes>MAX_BYTES)throw new IOException("数值连锁历史达到磁盘安全预算；已有记录保留，不自动清理可能仍被卸载对象引用的来源");
            var temporary=Files.createTempFile(root,".change-",".tmp");
            try{Files.write(temporary,encoded);Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);bytes=nextBytes;if(!exists)records++;}
            finally{Files.deleteIfExists(temporary);}
        }catch(IOException|RuntimeException invalid){origin.failed=true;throw new IllegalStateException("数值连锁无法持久化，未执行派生输出",invalid);}
    }
    private void safe(Path path)throws IOException{new DefaultRealityPathService().validatePathSafety(path,root.getParent(),null);}
    private void safeFile(Path file)throws IOException{safe(file);if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(file))throw new IOException("数值连锁记录不是普通文件");}
}
