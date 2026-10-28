package com.reality.common.resource.manifest;

import com.reality.core.resource.ResourceId;
import java.util.*;

/** Owner-thread, bounded per-manifest transfer retry state. No I/O or callbacks.
 * A failed initial/manual attempt may be followed by two automatic attempts, after 2 and 10 seconds.
 * Duplicate failure notices never postpone a deadline or replenish an exhausted budget. */
public final class ResourceRetryState {
    private static final long[] DELAYS_MILLIS={2_000,10_000};
    private record Entry(int automaticAttempts,long retryAt,boolean inFlight,boolean available){}
    private final Map<ResourceId,Entry> entries=new LinkedHashMap<>();
    private long nextRetryAt=Long.MAX_VALUE;

    public void reset(){entries.clear();nextRetryAt=Long.MAX_VALUE;}
    public void succeeded(ResourceId id){
        var previous=entries.get(id);
        if(previous==null||previous.available())return;
        // Keep attempts consumed by this manifest. Cache eviction during another batch must not
        // turn alternating successes/failures into an unlimited download loop.
        entries.put(id,new Entry(previous.automaticAttempts(),Long.MAX_VALUE,false,true));refreshDeadline();
    }
    public void failed(ResourceId id,long nowMillis){
        Objects.requireNonNull(id);
        var previous=entries.get(id);
        if(previous!=null&&!previous.inFlight()&&!previous.available())return;
        int used=previous==null?0:previous.automaticAttempts();
        long due=used<DELAYS_MILLIS.length?safeAdd(nowMillis,DELAYS_MILLIS[used]):Long.MAX_VALUE;
        entries.put(id,new Entry(used,due,false,false));refreshDeadline();
    }
    /** Called only when the owner can start a new transfer batch immediately. */
    public Set<ResourceId> claimDue(long nowMillis){
        if(nowMillis<nextRetryAt||nextRetryAt==Long.MAX_VALUE)return Set.of();
        var result=new LinkedHashSet<ResourceId>();
        for(var entry:entries.entrySet()){
            var previous=entry.getValue();
            if(previous.inFlight()||previous.available()||previous.retryAt()>nowMillis||previous.automaticAttempts()>=DELAYS_MILLIS.length)continue;
            result.add(entry.getKey());entry.setValue(new Entry(previous.automaticAttempts()+1,Long.MAX_VALUE,true,false));
        }
        refreshDeadline();return Set.copyOf(result);
    }
    /** A genuine user-requested attempt starts fresh; it is not an automatic retry itself. */
    public void manualAttempt(Collection<ResourceId> fallbackIds){
        for(var id:fallbackIds)entries.put(Objects.requireNonNull(id),new Entry(0,Long.MAX_VALUE,true,false));
        refreshDeadline();
    }
    /** Includes waiting, in-flight and exhausted failures; successful entries retain only budget. */
    public Set<ResourceId> unavailableIds(){
        var result=new LinkedHashSet<ResourceId>();
        for(var entry:entries.entrySet())if(!entry.getValue().available())result.add(entry.getKey());
        return Set.copyOf(result);
    }
    /** Constant-time tick gate; waiting for a deadline never scans or re-verifies resources. */
    public boolean scheduled(){return nextRetryAt!=Long.MAX_VALUE;}
    private void refreshDeadline(){
        nextRetryAt=Long.MAX_VALUE;
        for(var entry:entries.values())if(!entry.inFlight()&&!entry.available())nextRetryAt=Math.min(nextRetryAt,entry.retryAt());
    }
    private static long safeAdd(long time,long delay){return time>Long.MAX_VALUE-delay?Long.MAX_VALUE:time+delay;}
}
