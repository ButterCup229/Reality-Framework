package com.reality.neoforge.creator.building;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.BiConsumer;

/** Per-session repair history. Pending sections keep their repair identity even if a
 * newer transfer has already been received. Only completed/ordinary entries can age out. */
final class BuildingUseHistory<T> {
    private final int limit;
    private final BiConsumer<Long,T> onEviction;
    private final Map<Long,T> entries=new HashMap<>();
    private final TreeSet<Long> eligible=new TreeSet<>();

    BuildingUseHistory(int limit,BiConsumer<Long,T> onEviction){
        this.limit=limit;
        this.onEviction=onEviction;
    }
    T get(long id){return entries.get(id);}
    void remove(long id){entries.remove(id);eligible.remove(id);}

    void put(long id,T entry,boolean pending){
        entries.put(id,entry);
        if(!pending)eligible.add(id);
        trim();
    }
    void completed(Collection<Long> released){
        for(var id:released)if(entries.containsKey(id))eligible.add(id);
        trim();
    }
    private void trim(){
        while(entries.size()>limit && !eligible.isEmpty()){
            long oldest=eligible.pollFirst();
            onEviction.accept(oldest,entries.remove(oldest));
        }
    }
}
