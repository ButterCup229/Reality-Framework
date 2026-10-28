package com.reality.neoforge.client.peek;

import java.util.*;
import java.util.function.*;

/** Dirty means a replacement is needed, not that an existing drawable must disappear. */
public final class PeekRegionUpdates<K,V extends AutoCloseable> {
    private final Map<K,V> ready=new HashMap<>();
    private final Map<K,Long> uploadedAt=new HashMap<>();
    private final Set<K> dirty=new LinkedHashSet<>();
    public V get(K key){return ready.get(key);}
    public void mark(K key){dirty.add(key);}
    public void remove(K key){dirty.remove(key);uploadedAt.remove(key);release(ready.remove(key));}
    public int pending(){return dirty.size();}
    public boolean updateOne(Set<K> selected,Function<K,V> build){
        return updateOne(selected,0,0,build);
    }
    /** Coalesce uploads, without postponing them indefinitely during continuous edits. */
    public boolean updateOne(Set<K> selected,long now,long minInterval,Function<K,V> build){
        if(minInterval<0)throw new IllegalArgumentException("Negative upload interval");
        for(var key:dirty)if(selected.contains(key)){
            var last=uploadedAt.get(key);
            if(last!=null&&now-last>=0&&now-last<minInterval)continue;
            V replacement=Objects.requireNonNull(build.apply(key)); // Failure preserves the previous drawable.
            V old=ready.put(key,replacement);
            uploadedAt.put(key,now);
            dirty.remove(key);release(old);
            return true;
        }
        return false;
    }
    public void clear(){ready.values().forEach(PeekRegionUpdates::release);ready.clear();dirty.clear();uploadedAt.clear();}
    private static void release(AutoCloseable value){
        if(value!=null)try{value.close();}catch(Exception failure){throw new IllegalStateException(failure);}
    }
}
