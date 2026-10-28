package com.reality.common.creator.trigger;


import com.google.gson.*;
import com.reality.common.path.DefaultRealityPathService;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** One private record per source/program generation. The format-3 marker prevents an
 * older aggregate-file reader from silently ignoring newer credits. Legacy bytes are retained;
 * only the first real mutation upgrades, and a failed record write keeps the previous index. */
final class CanvasTimeBudgetRecordStore {
    static final int FORMAT=3;
    private final String directoryName,fileStem;
    private final Path root,manifest,directory;
    private final CanvasTimeBudgetStore.Replacement replacement;
    private final Map<CanvasTimeBudgetStore.Key,CanvasTimeBudgetRuntime.Snapshot> index=new LinkedHashMap<>();
    private final Map<CanvasTimeBudgetStore.Key,Integer> lengths=new HashMap<>();
    private final Set<CanvasTimeBudgetStore.Key> standalone=new HashSet<>();
    private long total;
    private boolean upgraded;
    private byte[] original,marker;
    private int legacyFormat;
    CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind kind,Path data,CanvasTimeBudgetStore.Replacement replacement)throws IOException{
        fileStem=Objects.requireNonNull(kind).fileStem();directoryName=fileStem.replaceFirst("s$","")+"-records";
        root=data.toAbsolutePath().normalize();manifest=root.resolve(fileStem+".json");directory=root.resolve(directoryName);this.replacement=Objects.requireNonNull(replacement);
        safe(manifest,false);safe(directory,true);
        if(Files.exists(manifest)){
            original=read(manifest);JsonObject header=object(original);int format=integer(header,"format");
            if(format==FORMAT&&header.has("records")){
                if(!Set.of("format","records","legacyBackup").containsAll(header.keySet())||!directoryName.equals(string(header,"records")))throw new IOException("计时储量索引路径或格式无效，原件保留");
                if(header.has("legacyBackup")){
                    String backup=string(header,"legacyBackup");
                    if(!Set.of(fileStem+".format-1.backup.json",fileStem+".format-2.backup.json",fileStem+".format-3.backup.json").contains(backup))throw new IOException("计时储量旧文件引用无效");
                    byte[] baseline=read(root.resolve(backup));
                    if(!backup.equals(fileStem+".format-"+integer(object(baseline),"format")+".backup.json"))throw new IOException("计时储量旧文件版本与备份名不符");
                    loadLegacy(baseline);
                }
                if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))throw new IOException("计时储量独立记录目录丢失，未重新赠送初始量");
                upgraded=true;marker=original;original=null;
            }else{legacyFormat=format;loadLegacy(original);}
        }
        if(Files.exists(directory))try(var files=Files.newDirectoryStream(directory,"*.json")){
            for(var file:files){
                if(!upgraded)throw new IOException("计时储量记录缺少版本索引，未猜测或覆盖旧余额");
                byte[] bytes=read(file);CanvasTimeBudgetRuntime.Snapshot row;
                try{row=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(decode(bytes),CanvasTimeBudgetRuntime.Snapshot.class));}
                catch(RuntimeException error){throw new IOException("计时储量独立记录损坏，原件保留："+file.getFileName(),error);}
                var key=key(row);if(!file.getFileName().toString().equals(name(key))||!standalone.add(key))throw new IOException("计时储量文件名与来源不一致");
                try{validatePrevious(index.get(key),row);}
                catch(IllegalArgumentException error){throw new IOException("独立记录改变了旧来源的起算点或计时配置",error);}
                install(row,bytes.length);
            }
        }
    }
    private void loadLegacy(byte[] bytes)throws IOException{
        try{
            var catalog=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(decode(bytes),CanvasTimeBudgetStore.Catalog.class));
            for(var row:catalog.entries())install(row,serialize(row).length);
        }catch(RuntimeException error){throw new IOException("旧计时储量数据损坏，未重新赠送初始量",error);}
    }
    CanvasTimeBudgetStore.Catalog catalog(){return new CanvasTimeBudgetStore.Catalog(CanvasTimeBudgetStore.FORMAT,List.copyOf(index.values()));}
    CanvasTimeBudgetRuntime.Snapshot find(UUID source,String generation){return index.get(new CanvasTimeBudgetStore.Key(source,generation));}
    void save(CanvasTimeBudgetRuntime.Snapshot row)throws IOException{
        var key=key(row);var previous=index.get(key);if(row.equals(previous))return;
        validatePrevious(previous,row);byte[] bytes=serialize(row);capacity(key,bytes.length);
        var target=directory.resolve(name(key));safe(target,false);
        if(standalone.contains(key)){
            if(!Files.exists(target))throw new IOException("已有计时储量记录丢失，未猜测重建");
            CanvasTimeBudgetRuntime.Snapshot actual;
            try{actual=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(decode(read(target)),CanvasTimeBudgetRuntime.Snapshot.class);}
            catch(RuntimeException error){throw new IOException("已有计时储量记录被修改，原件保留",error);}
            if(!Objects.equals(actual,previous))throw new IOException("计时储量记录已被外部修改，请重新加载，未覆盖新值");
        }else if(Files.exists(target,LinkOption.NOFOLLOW_LINKS))throw new IOException("存在未索引的计时储量文件，未覆盖");
        ensureManifest();safe(directory,true);Files.createDirectories(directory);safe(directory,true);
        write(target,bytes);install(row,bytes.length);standalone.add(key);
    }
    private void ensureManifest()throws IOException{
        if(upgraded){
            if(!Arrays.equals(read(manifest),marker))throw new IOException("计时储量版本索引被外部修改，未继续保存");
            safe(directory,true);
            if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))throw new IOException("计时储量独立记录目录丢失，未重建");
            return;
        }
        safe(manifest,false);Files.createDirectories(root);safe(manifest,false);
        if(original!=null){
            if(!Files.exists(manifest)||!Arrays.equals(read(manifest),original))throw new IOException("旧计时储量文件已变化，未覆盖");
        }else if(Files.exists(manifest,LinkOption.NOFOLLOW_LINKS))throw new IOException("计时储量版本索引被外部创建，未覆盖");
        safe(directory,true);Files.createDirectories(directory);safe(directory,true);
        var header=new JsonObject();header.addProperty("format",FORMAT);header.addProperty("records",directoryName);
        if(original!=null){
            String filename=fileStem+".format-"+legacyFormat+".backup.json";var backup=root.resolve(filename);safe(backup,false);
            if(Files.exists(backup)){
                if(!Arrays.equals(read(backup),original))throw new IOException("已有计时储量升级备份与当前旧文件不一致，全部保留");
            }else{
                // Prepare and force complete bytes before installing the backup. Never open an
                // existing backup for writing, and retain the original manifest until it succeeds.
                write(backup,original,true);
            }
            header.addProperty("legacyBackup",filename);
        }
        byte[] next=com.reality.common.creator.schema.CreatorJson.JSON.toJson(header).getBytes(StandardCharsets.UTF_8);
        write(manifest,next);marker=next;upgraded=true;original=null;
    }
    private void write(Path target,byte[] bytes)throws IOException{
        write(target,bytes,false);
    }
    private void write(Path target,byte[] bytes,boolean newBackup)throws IOException{
        safe(target,false);var temporary=Files.createTempFile(target.getParent(),"time-budget-",".tmp");IOException failure=null;boolean committed=false;
        try{
            try(var output=FileChannel.open(temporary,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){var buffer=ByteBuffer.wrap(bytes);while(buffer.hasRemaining())output.write(buffer);output.force(true);}
            safe(temporary,false);safe(target,false);
            for(int attempt=0;;attempt++)try{
                // Same-directory rename with no REPLACE_EXISTING for a backup. ATOMIC_MOVE
                // alone does not guarantee no-clobber when another file already exists.
                if(newBackup)Files.move(temporary,target);else replacement.move(temporary,target);
                committed=true;break;
            }
            catch(AccessDeniedException error){
                if(attempt>=3||!Files.isRegularFile(temporary,LinkOption.NOFOLLOW_LINKS))throw error;
                if(Thread.currentThread().isInterrupted())throw interrupted(error);
                java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(2L<<attempt));
                if(Thread.currentThread().isInterrupted())throw interrupted(error);
            }
        }catch(IOException error){failure=error;throw error;}
        finally{
            // Successful rename consumed the temporary path. No fallible cleanup after the
            // commit point: a caller must not roll back memory after disk already advanced.
            if(!committed)try{Files.deleteIfExists(temporary);}catch(IOException error){if(failure!=null)failure.addSuppressed(error);else throw error;}
        }
    }
    private static InterruptedIOException interrupted(Exception cause){var error=new InterruptedIOException("计时储量保存中断");error.initCause(cause);return error;}
    private static void validatePrevious(CanvasTimeBudgetRuntime.Snapshot before,CanvasTimeBudgetRuntime.Snapshot after){
        if(before!=null&&(!before.budget().equals(after.budget())||!before.actions().equals(after.actions())||before.activation()!=after.activation()))throw new IllegalArgumentException("同代来源不能替换计时配置或初始时刻");
    }
    private void capacity(CanvasTimeBudgetStore.Key key,int bytes)throws IOException{
        if(bytes>CanvasTimeBudgetStore.MAX_BYTES||index.size()+(index.containsKey(key)?0:1)>CanvasTimeBudgetStore.MAX_ENTRIES||total-lengths.getOrDefault(key,0)+bytes>CanvasTimeBudgetStore.MAX_BYTES)throw new IOException("计时储量独立记录超过容量，原数据保留");
    }
    private void install(CanvasTimeBudgetRuntime.Snapshot row,int bytes)throws IOException{
        var key=key(row);capacity(key,bytes);total+=bytes-lengths.getOrDefault(key,0);lengths.put(key,bytes);index.put(key,row);
    }
    private static CanvasTimeBudgetStore.Key key(CanvasTimeBudgetRuntime.Snapshot row){return new CanvasTimeBudgetStore.Key(row.source(),row.generation());}
    private static String name(CanvasTimeBudgetStore.Key key){
        try{return key.source()+"-"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.generation().getBytes(StandardCharsets.UTF_8)))+".json";}
        catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private static byte[] serialize(CanvasTimeBudgetRuntime.Snapshot row){return com.reality.common.creator.schema.CreatorJson.JSON.toJson(row).getBytes(StandardCharsets.UTF_8);}
    private byte[] read(Path path)throws IOException{
        safe(path,false);try(var input=Files.newInputStream(path,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){var bytes=input.readNBytes(CanvasTimeBudgetStore.MAX_BYTES+1);if(bytes.length>CanvasTimeBudgetStore.MAX_BYTES)throw new IOException("计时储量文件过大，原件保留");return bytes;}
    }
    private static String decode(byte[] bytes)throws IOException{return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();}
    private static JsonObject object(byte[] bytes)throws IOException{
        try{return JsonParser.parseString(decode(bytes)).getAsJsonObject();}catch(RuntimeException error){throw new IOException("计时储量版本索引损坏",error);}
    }
    private static int integer(JsonObject object,String field)throws IOException{try{return object.get(field).getAsBigDecimal().intValueExact();}catch(RuntimeException error){throw new IOException("计时储量索引缺少整数版本",error);}}
    private static String string(JsonObject object,String field)throws IOException{try{return object.get(field).getAsString();}catch(RuntimeException error){throw new IOException("计时储量索引参数无效",error);}}
    private void safe(Path path,boolean folder)throws IOException{
        com.reality.common.path.SafePathAncestors.validateRealAncestors(path);new DefaultRealityPathService().validatePathSafety(path,root,null);
        if(Files.exists(root,LinkOption.NOFOLLOW_LINKS)&&!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw new IOException("计时储量根目录不安全");
        if(Files.exists(path,LinkOption.NOFOLLOW_LINKS)&&(folder?!Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS):!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)))throw new IOException("计时储量路径类型无效："+path.getFileName());
    }
}
