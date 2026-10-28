package com.reality.common.script.javascript;

import com.google.gson.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.lang.ref.ReferenceQueue;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Private monotonic ledger: NBT from an unloaded sibling can never erase newer visited nodes. */
public final class JavaScriptOriginLedger {
    public static final int MAX_ORIGINS=4096,MAX_BYTES=262144;
    public static final int MAX_DISK_RECORDS=65536;
    public static final long MAX_DISK_BYTES=128L*1024*1024,UPDATE_RESERVE_BYTES=16L*1024*1024;
    private final Path root;
    private final Object ioLock=new Object();
    private final int maxDiskRecords;private final long maxDiskBytes,updateReserveBytes;
    private int diskRecords;private long diskBytes;private boolean accountingIncomplete;
    private final ReferenceQueue<JavaScriptOrigin> collected=new ReferenceQueue<>();
    private final Map<UUID,OriginReference> live=new HashMap<>();
    private static final class OriginReference extends WeakReference<JavaScriptOrigin>{
        final UUID id;
        OriginReference(JavaScriptOrigin origin,ReferenceQueue<JavaScriptOrigin> queue){super(origin,queue);id=origin.snapshot().id();}
    }
    public JavaScriptOriginLedger(Path directory)throws IOException{this(directory,MAX_DISK_RECORDS,MAX_DISK_BYTES,UPDATE_RESERVE_BYTES);}
    JavaScriptOriginLedger(Path directory,int maxDiskRecords,long maxDiskBytes,long updateReserveBytes)throws IOException{
        if(maxDiskRecords<=0||maxDiskBytes<=0||updateReserveBytes<0||updateReserveBytes>=maxDiskBytes)throw new IllegalArgumentException("INVALID_ORIGIN_STORAGE_BUDGET");
        this.maxDiskRecords=maxDiskRecords;this.maxDiskBytes=maxDiskBytes;this.updateReserveBytes=updateReserveBytes;
        root=privateDirectory(directory);
        // History may outlive an unloaded entity. Load by ID instead of retaining every historic
        // ID in memory or imposing a permanent 4,096-event lifetime limit on the world.
        int scanned=0;
        try(var files=Files.newDirectoryStream(root)){
            for(Path file:files){
                if(++scanned>maxDiskRecords+1024L){accountingIncomplete=true;break;}
                verifyFile(file);diskBytes=Math.addExact(diskBytes,Files.size(file));
                if(file.getFileName().toString().endsWith(".json"))diskRecords++;
            }
        }catch(ArithmeticException overflow){throw new IOException("ORIGIN_LEDGER_DISK_ACCOUNTING_OVERFLOW",overflow);}
    }
    public record StorageUsage(int records,long bytes,int recordLimit,long byteLimit,long updateReserve,boolean complete){}
    public StorageUsage storageUsage(){synchronized(ioLock){return new StorageUsage(diskRecords,diskBytes,maxDiskRecords,maxDiskBytes,updateReserveBytes,!accountingIncomplete);}}
    /** Called before attaching an authoritative, currently live cascade to a native effect. */
    public synchronized JavaScriptOrigin track(JavaScriptOrigin origin)throws IOException{
        var snapshot=origin.snapshot();var existing=existing(snapshot.id());
        if(existing!=null){if(existing!=origin)existing.merge(snapshot);return existing;}
        boolean stored=Files.exists(root.resolve(snapshot.id()+".json"),LinkOption.NOFOLLOW_LINKS);
        if(origin.durable()){
            if(!stored)throw new IOException("原生状态代码来源属于另一世界或缺少原账本；派生代码事件已停止");
            origin=new JavaScriptOrigin(snapshot);
        }
        if(stored){
            origin.merge(read(snapshot.id()));
        }
        bind(origin);return origin;
    }
    /** An effect restored from NBT must find its authoritative world ledger; missing data is not a new root. */
    public synchronized JavaScriptOrigin restore(JavaScriptOrigin.Snapshot snapshot)throws IOException{
        var existing=existing(snapshot.id());if(existing!=null){existing.merge(snapshot);return existing;}
        if(!Files.exists(root.resolve(snapshot.id()+".json"),LinkOption.NOFOLLOW_LINKS))throw new IOException("原生状态代码来源账本缺失；派生代码事件已停止");
        var origin=new JavaScriptOrigin(read(snapshot.id()).merge(snapshot));bind(origin);return origin;
    }
    private JavaScriptOrigin existing(UUID id){
        OriginReference expired;while((expired=(OriginReference)collected.poll())!=null)live.remove(expired.id,expired);
        var reference=live.get(id);var origin=reference==null?null:reference.get();if(reference!=null&&origin==null)live.remove(id,reference);return origin;
    }
    private void bind(JavaScriptOrigin origin)throws IOException{
        var id=origin.snapshot().id();
        if(live.size()>=MAX_ORIGINS)throw new IOException("原生状态同时活跃的代码来源超过 4096；不会删除历史或假造新事件");
        try{origin.makeDurable(snapshot->{try{write(snapshot);}catch(IOException failure){throw new UncheckedIOException("原生状态代码来源无法持久化；派生代码事件已停止",failure);}});}
        catch(UncheckedIOException failure){throw failure.getCause();}
        live.put(id,new OriginReference(origin,collected));
    }
    private JavaScriptOrigin.Snapshot read(UUID id)throws IOException{
        Path file=root.resolve(id+".json");verifyRoot();verifyFile(file);
        if(Files.size(file)>MAX_BYTES)throw new IOException("ORIGIN_LEDGER_SIZE");
        try{var snapshot=decode(JsonParser.parseString(Files.readString(file,StandardCharsets.UTF_8)).getAsJsonObject());if(!snapshot.id().equals(id))throw new IllegalArgumentException("ORIGIN_LEDGER_ID");return snapshot;}
        catch(RuntimeException corrupt){throw new IOException("原生状态代码来源账本损坏；派生代码事件已停止",corrupt);}
    }
    private void write(JavaScriptOrigin.Snapshot snapshot)throws IOException{
        // A failed worker may persist cancellation while the game thread claims another origin.
        // This lock never acquires the ledger cache or any origin lock, avoiding lock inversion.
        synchronized(ioLock){
        verifyRoot();Path file=root.resolve(snapshot.id()+".json");boolean existing=Files.exists(file,LinkOption.NOFOLLOW_LINKS);if(existing)verifyFile(file);
        byte[] bytes=encode(snapshot).toString().getBytes(StandardCharsets.UTF_8);if(bytes.length>MAX_BYTES)throw new IOException("ORIGIN_LEDGER_SIZE");
        long previous=existing?Files.size(file):0,nextBytes=diskBytes-previous+bytes.length;
        if(accountingIncomplete||!existing&&(diskRecords>=maxDiskRecords||nextBytes>maxDiskBytes-updateReserveBytes)||existing&&nextBytes>maxDiskBytes)
            throw new IOException("原生状态来源历史达到磁盘预算（"+maxDiskRecords+" 条 / "+maxDiskBytes+" 字节，"+updateReserveBytes+" 字节留给旧来源更新）；保留已有历史，停止无法记账的派生代码，原生状态仍继续");
        Path temporary=Files.createTempFile(root,".origin-",".tmp");
        try{Files.write(temporary,bytes,StandardOpenOption.TRUNCATE_EXISTING);try{Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);diskBytes=nextBytes;if(!existing)diskRecords++;}catch(AtomicMoveNotSupportedException noAtomic){throw new IOException("原生状态代码来源账本需要原子替换；当前文件系统不支持",noAtomic);}}
        finally{Files.deleteIfExists(temporary);}
        }
    }
    public static JsonObject encode(JavaScriptOrigin.Snapshot state){
        var out=new JsonObject();out.addProperty("format",1);out.addProperty("id",state.id().toString());out.addProperty("failed",state.failed());out.add("rules",visits(state.rules()));out.add("scripts",visits(state.scripts()));return out;
    }
    public static JavaScriptOrigin.Snapshot decode(JsonObject input){
        if(!input.keySet().equals(Set.of("format","id","failed","rules","scripts"))||JavaScriptProtocol.integer(input,"format")!=1||!JavaScriptProtocol.bool(input.get("failed")))throw new IllegalArgumentException("INVALID_ORIGIN_FORMAT");
        return new JavaScriptOrigin.Snapshot(UUID.fromString(JavaScriptProtocol.text(input.get("id"),36)),visits(input.getAsJsonArray("rules"),JavaScriptOrigin.MAX_RULES),visits(input.getAsJsonArray("scripts"),JavaScriptOrigin.MAX_SCRIPTS),input.get("failed").getAsBoolean());
    }
    private static JsonArray visits(Set<JavaScriptOrigin.Visit> visits){
        var out=new JsonArray();for(var visit:visits.stream().sorted(Comparator.comparing(v->v.actor()+":"+v.node())).toList()){var entry=new JsonObject();entry.addProperty("actor",visit.actor().toString());entry.addProperty("node",visit.node().toString());out.add(entry);}return out;
    }
    private static Set<JavaScriptOrigin.Visit> visits(JsonArray input,int limit){
        if(input==null||input.size()>limit)throw new IllegalArgumentException("ORIGIN_VISIT_LIMIT");var result=new HashSet<JavaScriptOrigin.Visit>();
        for(var raw:input){var entry=raw.getAsJsonObject();if(!entry.keySet().equals(Set.of("actor","node"))||!result.add(new JavaScriptOrigin.Visit(UUID.fromString(JavaScriptProtocol.text(entry.get("actor"),36)),UUID.fromString(JavaScriptProtocol.text(entry.get("node"),36)))))throw new IllegalArgumentException("INVALID_OR_DUPLICATE_ORIGIN_VISIT");}return Set.copyOf(result);
    }
    private void verifyRoot()throws IOException{if(Files.isSymbolicLink(root)||!root.toRealPath().equals(root))throw new IOException("ORIGIN_LEDGER_REDIRECTED");}
    private void verifyFile(Path file)throws IOException{if(Files.isSymbolicLink(file)||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||!file.toRealPath().getParent().equals(root))throw new IOException("ORIGIN_LEDGER_FILE_REDIRECTED");}
    private static Path privateDirectory(Path directory)throws IOException{
        Path target=directory.toAbsolutePath().normalize(),cursor=target.getRoot();if(cursor==null)throw new IOException("ORIGIN_LEDGER_ROOT_REQUIRED");
        if(!cursor.toRealPath().equals(cursor))throw new IOException("ORIGIN_LEDGER_ROOT_REDIRECTED");
        for(Path part:target){cursor=cursor.resolve(part);if(!Files.exists(cursor,LinkOption.NOFOLLOW_LINKS))Files.createDirectory(cursor);if(Files.isSymbolicLink(cursor)||!Files.isDirectory(cursor,LinkOption.NOFOLLOW_LINKS)||!cursor.toRealPath().equals(cursor))throw new IOException("ORIGIN_LEDGER_ROOT_REDIRECTED");}return target;
    }
}
