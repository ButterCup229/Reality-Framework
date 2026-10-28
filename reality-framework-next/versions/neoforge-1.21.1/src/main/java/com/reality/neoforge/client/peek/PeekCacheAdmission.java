package com.reality.neoforge.client.peek;

import java.util.*;

/** Plans admission without evicting displayed sections or mutating the cache on a failed admission. */
public final class PeekCacheAdmission {
    private PeekCacheAdmission() {}
    public record Plan<K>(boolean accepted,List<K> evictions) {}
    public static <K> Plan<K> plan(Map<K,Long> costs,Set<K> visible,K incoming,long incomingBytes,
                                   long limit,int maxEntries){
        return plan(costs,visible,incoming,incomingBytes,limit,maxEntries,Map.of());
    }
    public static <K> Plan<K> plan(Map<K,Long> costs,Set<K> visible,K incoming,long incomingBytes,
                                   long limit,int maxEntries,Map<K,Long> lastViewed){
        long total=costs.values().stream().mapToLong(Long::longValue).sum()
                -costs.getOrDefault(incoming,0L)+incomingBytes;
        int count=costs.size()+(costs.containsKey(incoming)?0:1);
        if(total<=limit&&count<=maxEntries)return new Plan<>(true,List.of());
        var evictions=new ArrayList<K>();
        // Unseen speculative sections first, then least recently viewed hidden sections.
        // Sort only under pressure; never reorder or mutate the caller's resident cache.
        var candidates=new ArrayList<>(costs.entrySet());
        candidates.removeIf(e->e.getKey().equals(incoming)||visible.contains(e.getKey()));
        candidates.sort(Comparator.comparingLong(e->lastViewed.getOrDefault(e.getKey(),0L)));
        for(var entry:candidates){
            if(total<=limit&&count<=maxEntries)break;
            total-=entry.getValue();count--;evictions.add(entry.getKey());
        }
        if(total>limit||count>maxEntries)return new Plan<>(false,List.of());
        return new Plan<>(true,List.copyOf(evictions));
    }
}
