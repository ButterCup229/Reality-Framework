package com.reality.common.creator.trigger;

import com.reality.core.holder.HolderType;
import com.reality.core.holder.VariableChangeJournal;
import com.reality.core.id.VariableId;
import java.util.*;

/** Reverse index: a write looks up four buckets, never scans every loaded object or card graph. */
public final class CanvasChangeSubscriptions<T> {
    public record Key(HolderType type,String holder,VariableId variable){public Key{Objects.requireNonNull(type);}}
    private final Map<Key,Set<T>> index=new HashMap<>();
    private final Map<T,Set<Key>> reverse=new HashMap<>();
    public void put(T subscriber,Collection<Key> keys){
        var next=Set.copyOf(keys);if(next.equals(reverse.get(subscriber)))return;
        remove(subscriber);if(next.isEmpty())return;reverse.put(subscriber,next);
        for(var key:next)index.computeIfAbsent(key,k->new LinkedHashSet<>()).add(subscriber);
    }
    public void remove(T subscriber){
        var keys=reverse.remove(subscriber);if(keys==null)return;
        for(var key:keys){var group=index.get(key);group.remove(subscriber);if(group.isEmpty())index.remove(key);}
    }
    public Set<T> matching(List<VariableChangeJournal.Change> batch){
        var result=new LinkedHashSet<T>();
        for(var change:batch){var k=change.key();
            for(var key:List.of(new Key(k.type(),k.holder(),k.variable()),new Key(k.type(),k.holder(),null),
                    new Key(k.type(),null,k.variable()),new Key(k.type(),null,null)))result.addAll(index.getOrDefault(key,Set.of()));
        }
        return result;
    }
    public boolean isEmpty(){return reverse.isEmpty();}
    public int size(){return reverse.size();}
    public Set<T> subscribers(){return Set.copyOf(reverse.keySet());}
    public void clear(){index.clear();reverse.clear();}
}
