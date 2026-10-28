package com.reality.common.creator.trigger;

import java.util.*;

/** One indexed wake per source. Updating/removing a source eagerly removes its old deadline;
 * no stale heap entries, active-rule sweep, player lookup, persistence or execution occurs here. */
public final class CanvasBudgetWakeSchedule<T> {
    private record Entry<T>(T value,long when){}
    private final Map<UUID,Entry<T>> entries=new HashMap<>();
    private final TreeMap<Long,LinkedHashSet<UUID>> wakeups=new TreeMap<>();
    public void clear(){entries.clear();wakeups.clear();}
    public int size(){return entries.size();}
    public long nextWake(){return wakeups.isEmpty()?Long.MAX_VALUE:wakeups.firstKey();}
    public void schedule(UUID source,T value,long when){
        Objects.requireNonNull(source);Objects.requireNonNull(value);
        if(when<0)throw new IllegalArgumentException("储量唤醒时间不能为负数");
        var previous=entries.get(source);
        if(previous!=null&&previous.value()==value&&previous.when()==when)return;
        remove(source);if(when==Long.MAX_VALUE)return;
        entries.put(source,new Entry<>(value,when));wakeups.computeIfAbsent(when,key->new LinkedHashSet<>()).add(source);
    }
    public void remove(UUID source){
        var old=entries.remove(source);if(old==null)return;
        var bucket=wakeups.get(old.when());bucket.remove(source);if(bucket.isEmpty())wakeups.remove(old.when());
    }
    /** Consume only the initial ready batch. The caller reschedules actual remaining work;
     * retries scheduled during callbacks cannot monopolize this same batch. */
    public List<T> poll(long now,int limit){
        if(now<0||limit<1)throw new IllegalArgumentException("储量唤醒需要有效时间及正数批次容量");
        var result=new ArrayList<T>();
        while(result.size()<limit&&!wakeups.isEmpty()&&wakeups.firstKey()<=now){
            UUID source=wakeups.firstEntry().getValue().iterator().next();var entry=entries.get(source);
            remove(source);result.add(entry.value());
        }
        return List.copyOf(result);
    }
}
