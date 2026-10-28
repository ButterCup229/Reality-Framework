package com.reality.common.creator.rule;

import com.reality.common.creator.trigger.CanvasChangeOrigins;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.creator.rule.ExternalRule;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** World-private waits for the legacy single-event rule path. This stores no event accumulator
 * and never changes a rule into ANY. Null player explicitly denotes its one world-scope wait.
 * Range samples remain transient; only wait creation, cancellation and settlement write. */
public final class ExternalRuleDelayStore {
    public static final int FORMAT=2,MAX_ENTRIES=4096,MAX_BYTES=4_000_000;
    public record Key(UUID rule,UUID player){public Key{Objects.requireNonNull(rule);}}
    private record Generation(UUID rule,long generation){}
    public record Entry(UUID rule,long generation,UUID player,long created,long due,String status,Integer priority,CanvasChangeOrigins.Trace changeTrace){
        public Entry(UUID rule,long generation,UUID player,long created,long due,String status){this(rule,generation,player,created,due,status,null,null);}
        public Entry{
            Objects.requireNonNull(rule);
            if(generation<0||created<0||due<=created||!Set.of("WAITING","EXECUTING").contains(status)||priority!=null&&priority==Integer.MIN_VALUE)
                throw new IllegalArgumentException("单事件规则等待记录无效");
        }
        public Key key(){return new Key(rule,player);}
        public Entry executing(){return new Entry(rule,generation,player,created,due,"EXECUTING",priority,changeTrace);}
    }
    public record Catalog(int format,List<Entry> entries){
        public Catalog{
            entries=List.copyOf(entries);
            if(format<1||format>FORMAT||entries.size()>MAX_ENTRIES)throw new IllegalArgumentException("单事件规则等待版本或容量无效");
            var keys=new HashSet<Key>();for(var entry:entries)if(!keys.add(entry.key())||format<2&&(entry.priority()!=null||entry.changeTrace()!=null))throw new IllegalArgumentException("重复的单事件规则等待身份或旧版本夹带新来源");
        }
    }
    @FunctionalInterface interface FileReplacement{void move(Path temporary,Path target)throws IOException;}
    private final Path root,file;
    private final FileReplacement replacement;
    private Catalog catalog=new Catalog(FORMAT,List.of());
    private Map<Key,Entry> index=Map.of();
    private Set<Generation> activeGenerations=Set.of();

    public ExternalRuleDelayStore(Path data)throws IOException{
        this(data,(temporary,target)->Files.move(temporary,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING));
    }
    ExternalRuleDelayStore(Path data,FileReplacement replacement)throws IOException{
        this.replacement=Objects.requireNonNull(replacement);root=data.toAbsolutePath().normalize();file=root.resolve("creator-rule-delays.json");safe(file);
        if(!Files.exists(file))return;
        if(Files.size(file)>MAX_BYTES)throw new IOException("单事件规则等待文件过大，原件保留");
        try(var input=Files.newInputStream(file,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){
            byte[] encoded=input.readNBytes(MAX_BYTES+1);if(encoded.length>MAX_BYTES)throw new IOException("单事件规则等待文件过大，原件保留");
            try{install(Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(encoded)).toString(),Catalog.class)));}
            catch(RuntimeException invalid){throw new IOException("单事件规则等待损坏，原文件保留；未自动重建",invalid);}
        }
    }
    public synchronized Catalog catalog(){return catalog;}
    /** In-memory index: idle periodic rules need not walk online players or read files. */
    public synchronized boolean hasPending(UUID rule,long generation){return activeGenerations.contains(new Generation(rule,generation));}
    public synchronized Optional<Entry> find(UUID rule,long generation,UUID player){
        if(generation<0)throw new IllegalArgumentException("规则代次无效");
        var entry=index.get(new Key(rule,player));return entry!=null&&entry.generation()==generation?Optional.of(entry):Optional.empty();
    }
    /** One wait per exact rule/participant. Repeated input neither resets its due time nor writes.
     * Calling code owns rule authorization/generation and must use null only for world scope. */
    public synchronized Entry schedule(UUID rule,long generation,UUID player,long created,long due)throws IOException{
        return schedule(rule,generation,player,created,due,null,null);
    }
    public synchronized Entry schedule(UUID rule,long generation,UUID player,long created,long due,Integer priority,CanvasChangeOrigins.Trace trace)throws IOException{
        var next=new Entry(rule,generation,player,created,due,"WAITING",priority,trace);var previous=index.get(next.key());
        if(previous!=null&&previous.generation()>generation)throw new IllegalStateException("旧规则不能覆盖新版已经接受的等待");
        if(previous!=null&&previous.generation()==generation){
            if(previous.status().equals("EXECUTING"))throw new IllegalStateException("该规则的延迟结算不确定，未自动重放；请核对后重新发布规则");
            return previous;
        }
        var entries=new ArrayList<>(catalog.entries());entries.removeIf(e->e.key().equals(next.key()));entries.add(next);write(entries);return next;
    }
    public synchronized boolean cancel(Entry expected)throws IOException{
        Objects.requireNonNull(expected);
        if(!expected.status().equals("WAITING")||!expected.equals(index.get(expected.key())))return false;
        var entries=new ArrayList<>(catalog.entries());entries.remove(expected);write(entries);return true;
    }
    /** The adapter decides maturity and gathers exactly the old executeMany cohort. One atomic
     * EXECUTING write precedes its single shared effect transaction. No per-player re-planning
     * or splitting is performed here, so legacy world-output merging is preserved. */
    public synchronized boolean finish(List<Entry> expected,Runnable complete)throws IOException{
        expected=List.copyOf(expected);Objects.requireNonNull(complete);if(expected.isEmpty())return false;
        var first=expected.getFirst();var keys=new HashSet<Key>();
        for(var entry:expected){
            if(!keys.add(entry.key())||!first.rule().equals(entry.rule())||first.generation()!=entry.generation())
                throw new IllegalArgumentException("单次延迟结算必须是同一规则代次的不同参与者");
            if(!entry.status().equals("WAITING")||!entry.equals(index.get(entry.key())))return false;
        }
        var executing=new LinkedHashMap<Key,Entry>();for(var entry:expected)executing.put(entry.key(),entry.executing());
        var marked=new ArrayList<Entry>();for(var entry:catalog.entries())marked.add(executing.getOrDefault(entry.key(),entry));
        write(marked); // A failed rename must not run the effect or change the in-memory catalog.
        try{complete.run();}
        catch(RuntimeException failure){
            // Legacy single-event delay consumes a clearly rejected/rolled-back attempt; it
            // does not acquire the combination path's automatic retry semantics.
            if(failure.getSuppressed().length==0)try{consume(executing);}catch(IOException|RuntimeException save){failure.addSuppressed(save);}
            throw failure;
        }
        // If this save fails after application, EXECUTING remains on disk and is not replayed.
        consume(executing);return true;
    }
    private void consume(Map<Key,Entry> executing)throws IOException{
        // Native callbacks can publish another rule or queue another participant. Merge into
        // the CURRENT catalog; never restore/overwrite the pre-callback whole-file snapshot.
        var remaining=catalog.entries().stream().filter(e->!e.equals(executing.get(e.key()))).toList();write(remaining);
    }
    /** Called on an actual publication/enable-state change, not merely when opening a world.
     * Repeated calls without a change do no I/O. Unrelated rule generations retain waits. */
    public synchronized void retainRules(Map<UUID,ExternalRule> rules)throws IOException{
        Objects.requireNonNull(rules);
        var retained=catalog.entries().stream().filter(e->{
            var rule=rules.get(e.rule());return rule!=null&&rule.enabled()&&rule.generation()==e.generation()
                    &&rule.combination()==null&&rule.mounts()!=null&&rule.mounts().delayed()
                    &&(e.player()==null)==rule.scope().equals("world");
        }).toList();write(retained);
    }
    private void install(Catalog next){
        var fresh=new HashMap<Key,Entry>();var generations=new HashSet<Generation>();
        for(var entry:next.entries()){fresh.put(entry.key(),entry);generations.add(new Generation(entry.rule(),entry.generation()));}
        catalog=next;index=Map.copyOf(fresh);activeGenerations=Set.copyOf(generations);
    }
    private void write(List<Entry> entries)throws IOException{
        var next=new Catalog(FORMAT,entries);if(catalog.equals(next))return;
        byte[] encoded=com.reality.common.creator.schema.CreatorJson.JSON.toJson(next).getBytes(StandardCharsets.UTF_8);
        if(encoded.length>MAX_BYTES)throw new IOException("单事件规则等待超过保存容量，已有等待保留");
        safe(file);Files.createDirectories(root);safe(file);
        if(catalog.format()<FORMAT&&Files.exists(file)){var backup=root.resolve("creator-rule-delays.v"+catalog.format()+"."+UUID.randomUUID()+".backup");safe(backup);Files.copy(file,backup);}
        var temporary=Files.createTempFile(root,"rule-delay-",".tmp");IOException failure=null;
        try{
            try(var output=FileChannel.open(temporary,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
                var buffer=ByteBuffer.wrap(encoded);while(buffer.hasRemaining())output.write(buffer);output.force(true);
            }
            safe(temporary);safe(file);replace(temporary);install(next);
        }catch(IOException error){failure=error;throw error;}
        finally{try{Files.deleteIfExists(temporary);}catch(IOException cleanup){if(failure!=null)failure.addSuppressed(cleanup);else throw cleanup;}}
    }
    private void replace(Path temporary)throws IOException{
        for(int attempt=0;;attempt++)try{replacement.move(temporary,file);return;}
        catch(AccessDeniedException denied){
            if(attempt>=3||!Files.isRegularFile(temporary,LinkOption.NOFOLLOW_LINKS))throw denied;
            if(Thread.currentThread().isInterrupted())throw interrupted(denied);
            java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(2L<<attempt));
            if(Thread.currentThread().isInterrupted())throw interrupted(denied);
        }
    }
    private static java.io.InterruptedIOException interrupted(AccessDeniedException cause){var error=new java.io.InterruptedIOException("单事件延迟保存重试已中断");error.initCause(cause);return error;}
    private void safe(Path target)throws IOException{
        com.reality.common.path.SafePathAncestors.validateRealAncestors(target);new DefaultRealityPathService().validatePathSafety(target,root,null);
        if(Files.exists(root,LinkOption.NOFOLLOW_LINKS)&&!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw new IOException("单事件规则等待目录不安全");
        if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)&&!Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS))throw new IOException("单事件规则等待路径不是普通文件，原件保留");
    }
}
