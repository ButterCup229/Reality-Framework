package com.reality.common.creator.rule;

import com.reality.core.creator.rule.ExternalRule;
import java.util.*;

/** Only online players are scheduled. Offline waits remain in their world-private files.
 * Loading a player/reindexing a rule is bounded work, never a per-tick directory scan. */
public final class ExternalRuleWaitSchedule {
    public record Key(UUID player,UUID rule){}
    public record Pending(Key key,ExternalRuleProgressStore.Entry progress,boolean watchRange){}
    private record Scheduled(Pending pending,long wake){}
    private final Map<Key,Scheduled> entries=new HashMap<>();
    private final Map<UUID,Set<Key>> byPlayer=new HashMap<>();
    private final TreeMap<Long,LinkedHashSet<Key>> wakeups=new TreeMap<>();
    public void clear(){entries.clear();wakeups.clear();byPlayer.clear();}
    public void forget(UUID player){for(var key:List.copyOf(byPlayer.getOrDefault(player,Set.of())))remove(key);}
    public void sync(ExternalRuleProgressStore.Catalog player,Map<UUID,ExternalRule> rules,long now){
        var keep=new HashSet<Key>();
        for(var state:player.entries()){
            var rule=rules.get(state.rule());
            if(rule==null||!rule.enabled()||rule.generation()!=state.generation()||!state.status().equals("WAITING"))continue;
            if(rule.combination()==null||rule.mounts()==null||!rule.mounts().delayed())continue;
            var key=new Key(player.player(),rule.id());keep.add(key);
            var range=rule.mounts().range();boolean watch=range!=null&&range.enabled()&&rule.mounts().timer().exit().equals("cancel");
            var pending=new Pending(key,state,watch);var old=entries.get(key);
            if(old!=null&&old.pending().equals(pending))continue;
            remove(key);put(new Scheduled(pending,watch?now:state.pending().due()));
        }
        for(var key:List.copyOf(byPlayer.getOrDefault(player.player(),Set.of())))if(!keep.contains(key))remove(key);
    }
    public long nextWake(){return wakeups.isEmpty()?Long.MAX_VALUE:wakeups.firstKey();}
    public List<Pending> poll(long now,int limit){
        if(limit<1)throw new IllegalArgumentException("positive budget required");
        var result=new ArrayList<Pending>();
        while(result.size()<limit&&!wakeups.isEmpty()&&wakeups.firstKey()<=now){
            var old=remove(wakeups.firstEntry().getValue().iterator().next());result.add(old.pending());
            put(new Scheduled(old.pending(),Math.addExact(now,1)));
        }
        return List.copyOf(result);
    }
    public void retry(Key key,long when){var old=remove(key);if(old!=null)put(new Scheduled(old.pending(),when));}
    public void discard(Key key){remove(key);}
    private void put(Scheduled value){var key=value.pending().key();entries.put(key,value);byPlayer.computeIfAbsent(key.player(),unused->new HashSet<>()).add(key);wakeups.computeIfAbsent(value.wake(),unused->new LinkedHashSet<>()).add(key);}
    private Scheduled remove(Key key){var old=entries.remove(key);if(old!=null){var bucket=wakeups.get(old.wake());bucket.remove(key);if(bucket.isEmpty())wakeups.remove(old.wake());var owned=byPlayer.get(key.player());owned.remove(key);if(owned.isEmpty())byPlayer.remove(key.player());}return old;}
}
