package com.reality.neoforge.client.peek;

import java.util.*;

/** Actual viewing, not creation or speculative preparation, refreshes retention priority. */
final class PeekCacheRecency<K> {
    private final Map<K,Long> viewed=new HashMap<>();
    private long revision;
    void viewed(Collection<K> selected,Set<K> resident) {
        long stamp=++revision;
        for(var key:selected)if(resident.contains(key))viewed.put(key,stamp);
    }
    void viewed(K key){viewed.put(key,++revision);}
    Map<K,Long> priorities(){return viewed;}
    void remove(K key){viewed.remove(key);}
    void clear(){viewed.clear();revision=0;}
}
