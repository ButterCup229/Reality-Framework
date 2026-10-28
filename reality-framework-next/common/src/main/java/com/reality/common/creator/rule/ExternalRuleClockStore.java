package com.reality.common.creator.rule;

import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventSource;

import com.reality.common.path.DefaultRealityPathService;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Source clocks, not recipient progress. A pulse occurs even when its later
 * condition fails. Finite/once/daily progress is persisted before delivery;
 * unbounded interval counters are checkpointed instead of writing every tick. */
public final class ExternalRuleClockStore {
    public record Entry(UUID rule,long generation,UUID source,long start,long count,Long last,Long day){
        public Entry{Objects.requireNonNull(rule);Objects.requireNonNull(source);if(generation<0||start<0||count<0||last!=null&&last<0)throw new IllegalArgumentException("全局定时来源记录无效");}
    }
    public record Catalog(int format,List<Entry> entries){public Catalog{entries=List.copyOf(entries);if(format!=1||entries.size()>4096)throw new IllegalArgumentException("全局定时来源版本或容量无效");var unique=new HashSet<String>();for(var e:entries)if(!unique.add(e.rule()+":"+e.source()))throw new IllegalArgumentException("重复全局定时来源");}}
    private record Key(UUID rule,UUID source){}
    private final Path data,root,file;
    private Map<Key,Entry> values=new LinkedHashMap<>();private boolean dirty;
    public ExternalRuleClockStore(Path data)throws IOException{
        this.data=data.toAbsolutePath().normalize();root=this.data.resolve("rule-progress");file=root.resolve("function-clocks.json");safe();
        if(Files.exists(file)){if(Files.size(file)>1_000_000)throw new IOException("全局定时记录过大，保留原件");try{for(var e:Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(file),Catalog.class)).entries())values.put(new Key(e.rule(),e.source()),e);}catch(RuntimeException error){throw new IOException("全局定时记录损坏，保留原件",error);}}
    }
    public void retain(Map<UUID,ExternalRule> rules)throws IOException{
        var next=new LinkedHashMap<>(values);next.entrySet().removeIf(e->{var r=rules.get(e.getKey().rule());return r==null||!r.enabled()||r.generation()!=e.getValue().generation()||r.flow()==null||!r.flow().functionClocks().contains(e.getKey().source());});
        if(!next.equals(values))replace(next,true);
    }
    public void register(ExternalRule rule,long now)throws IOException{
        var next=new LinkedHashMap<>(values);for(var source:rule.flow().functionClocks()){
            var key=new Key(rule.id(),source);var old=next.get(key);if(old==null||old.generation()!=rule.generation())next.put(key,new Entry(rule.id(),rule.generation(),source,now,0,null,null));
        }if(!next.equals(values))replace(next,true);
    }
    public Set<UUID> sample(ExternalRule rule,List<CanvasEventSource> sources,long now,long dayTime)throws IOException{
        var fired=new LinkedHashSet<UUID>();Map<Key,Entry> next=null;boolean durable=false;
        for(var source:sources)if(source.clock()!=null&&rule.flow().functionClocks().contains(source.id())){
            var key=new Key(rule.id(),source.id());var old=values.get(key);if(old==null||old.generation()!=rule.generation())throw new IllegalStateException("定时来源尚未登记");
            if(now<old.start())throw new IllegalStateException("游戏时钟早于定时来源，未重放；请核对存档后重新发布规则");
            long elapsed=now-old.start();var timer=source.clock();if(!timer.due(elapsed,dayTime,old.count(),old.last(),old.day()))continue;
            fired.add(source.id());if(next==null)next=new LinkedHashMap<>(values);next.put(key,new Entry(rule.id(),rule.generation(),source.id(),old.start(),Math.addExact(old.count(),1),elapsed,timer.timerMode().equals("daily")?Long.valueOf(Math.floorDiv(dayTime,24000)):old.day()));
            durable|=timer.repeat()>0||timer.timerMode().equals("once")||timer.timerMode().equals("daily");
        }
        if(!fired.isEmpty())replace(next,durable);return Set.copyOf(fired);
    }
    public List<Entry> entries(){return List.copyOf(values.values());}
    public void checkpoint()throws IOException{if(dirty)replace(new LinkedHashMap<>(values),true);}
    private void replace(Map<Key,Entry> next,boolean persist)throws IOException{
        var checked=new Catalog(1,List.copyOf(next.values()));if(!persist){values=next;dirty=true;return;}
        String json=com.reality.common.creator.schema.CreatorJson.JSON.toJson(checked);if(json.getBytes(StandardCharsets.UTF_8).length>1_000_000)throw new IOException("全局定时记录超过容量");safe();Files.createDirectories(root);var temporary=Files.createTempFile(root,"function-clocks-",".tmp");IOException failure=null;
        try{Files.writeString(temporary,json,StandardCharsets.UTF_8);try{move(temporary,true);}catch(AtomicMoveNotSupportedException unsupported){move(temporary,false);}values=next;dirty=false;}
        catch(IOException error){failure=error;throw error;}finally{try{Files.deleteIfExists(temporary);}catch(IOException cleanup){if(failure!=null)failure.addSuppressed(cleanup);else throw cleanup;}}
    }
    private void move(Path temporary,boolean atomic)throws IOException{
        CopyOption[] options=atomic?new CopyOption[]{StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE}:new CopyOption[]{StandardCopyOption.REPLACE_EXISTING};
        for(int attempt=0;;attempt++)try{Files.move(temporary,file,options);return;}catch(AccessDeniedException denied){if(attempt>=3)throw denied;if(!Thread.currentThread().isInterrupted())java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(2L<<attempt));if(Thread.currentThread().isInterrupted()){var error=new InterruptedIOException("定时来源保存中断");error.initCause(denied);throw error;}}
    }
    private void safe()throws IOException{new DefaultRealityPathService().validatePathSafety(file,data,null);if(Files.exists(file,LinkOption.NOFOLLOW_LINKS)&&(Files.isSymbolicLink(file)||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)))throw new IOException("全局定时记录不是普通文件，保留原件");}
}
