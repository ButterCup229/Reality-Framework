package com.reality.common.creator.media;

import com.reality.core.creator.media.CanvasMediaAction;
import java.util.*;

/** Bounded single-owner scheduler. Explicit groups replace/queue atomically; legacy tracks stay FIFO. */
public final class MediaPlaybackQueue {
    public record Entry(UUID id,String source,CanvasMediaAction action,UUID batch){
        public Entry(UUID id,String source,CanvasMediaAction action){this(id,source,action,id);}
        public Entry{Objects.requireNonNull(id);Objects.requireNonNull(batch);Objects.requireNonNull(source);Objects.requireNonNull(action);}
        public String channel(){return source+"/"+action.channel();}
    }
    public interface Listener{
        void start(Entry entry);void stop(UUID id);
        default void stop(UUID id,double fadeSeconds){stop(id);}
        default void pause(UUID id){}default void resume(UUID id){}
        default void control(Entry command){}
    }
    private record Unit(List<Entry> entries){
        Entry head(){return entries.getFirst();}String channel(){return head().channel();}
        boolean sameMedia(Unit other){return channel().equals(other.channel())&&head().action().group().equals(other.head().action().group())&&
                entries.stream().map(e->e.action().kind()+":"+e.action().hash()).sorted().toList().equals(other.entries.stream().map(e->e.action().kind()+":"+e.action().hash()).sorted().toList());}
    }
    private final Listener listener;
    private final LinkedHashMap<UUID,Entry> active=new LinkedHashMap<>();
    private final List<Unit> activeUnits=new ArrayList<>(),waiting=new ArrayList<>();
    private final LinkedHashSet<UUID> seen=new LinkedHashSet<>();
    public MediaPlaybackQueue(Listener listener){this.listener=Objects.requireNonNull(listener);}
    public boolean submitBatch(List<Entry> entries){
        if(entries.isEmpty())return true;
        var check=new MediaPlaybackQueue(new Listener(){public void start(Entry e){}public void stop(UUID id){}});
        check.active.putAll(active);check.activeUnits.addAll(activeUnits);check.waiting.addAll(waiting);check.seen.addAll(seen);
        var units=units(entries);
        for(var unit:units)if(!check.submit(unit))return false;
        for(var unit:units)submit(unit);return true;
    }
    public boolean submit(Entry entry){return submitBatch(List.of(entry));}
    private static List<Unit> units(List<Entry> entries){
        var grouped=new LinkedHashMap<String,List<Entry>>();
        for(var entry:entries){var a=entry.action();String key=a.group().isEmpty()||a.control()?entry.id().toString():entry.batch()+"/"+entry.channel()+"/"+a.group()+"/"+a.mode()+"/"+a.repeat();grouped.computeIfAbsent(key,k->new ArrayList<>()).add(entry);}
        return grouped.values().stream().map(e->new Unit(List.copyOf(e))).toList();
    }
    private boolean submit(Unit unit){
        if(unit.entries().stream().allMatch(e->seen.contains(e.id())))return true;
        if(unit.entries().stream().anyMatch(e->seen.contains(e.id())))return false;
        var a=unit.head().action();String key=unit.channel(),mode=a.mode();
        if(a.control()){
            remember(unit);listener.control(unit.head());
            if(mode.equals("stop")){remove(key,false,a.fadeOut());pump();}
            else for(var e:List.copyOf(active.values()))if(e.channel().equals(key)){if(mode.equals("pause"))listener.pause(e.id());else listener.resume(e.id());}
            return true;
        }
        boolean repeated=activeUnits.stream().anyMatch(unit::sameMedia)||waiting.stream().anyMatch(unit::sameMedia);
        if(repeated&&a.repeat().equals("ignore")){remember(unit);return true;}
        if(repeated&&a.repeat().equals("queue"))mode="queue";
        boolean queued=mode.equals("queue")&&(busy(key)||waiting.stream().anyMatch(u->u.channel().equals(key)));
        int removed=mode.equals("replace")?(int)active.values().stream().filter(e->e.channel().equals(key)).count():0;
        if(unit.entries().size()>8||(queued?queued()+unit.entries().size()>32:active.size()-removed+unit.entries().size()>8))return false;
        remember(unit);
        if(mode.equals("replace"))remove(key,false,-1);
        if(queued)waiting.add(unit);else start(unit);
        return true;
    }
    private void remember(Unit unit){for(var e:unit.entries()){seen.add(e.id());if(seen.size()>1024)seen.remove(seen.iterator().next());}}
    private void start(Unit unit){activeUnits.add(unit);for(var e:unit.entries()){active.put(e.id(),e);listener.start(e);}}
    private boolean busy(String key){return active.values().stream().anyMatch(e->e.channel().equals(key));}
    public void complete(UUID id){
        if(active.remove(id)!=null)listener.stop(id,0);
        activeUnits.removeIf(u->u.entries().stream().noneMatch(e->active.containsKey(e.id())));pump();
    }
    private void pump(){var blocked=new HashSet<String>();for(var unit:List.copyOf(waiting))if(!busy(unit.channel())&&!blocked.contains(unit.channel())){if(active.size()+unit.entries().size()>8){blocked.add(unit.channel());continue;}waiting.remove(unit);start(unit);}}
    private void remove(String key,boolean source,double fadeSeconds){
        java.util.function.Predicate<Entry> matches=e->source?e.source().equals(key):e.channel().equals(key);
        waiting.removeIf(u->matches.test(u.head()));activeUnits.removeIf(u->matches.test(u.head()));
        for(var e:List.copyOf(active.values()))if(matches.test(e)){active.remove(e.id());listener.stop(e.id(),fadeSeconds<0?e.action().fadeOut():fadeSeconds);}
    }
    public void stopSource(String source){remove(source,true,0);pump();}
    public void clear(){waiting.clear();activeUnits.clear();for(var id:List.copyOf(active.keySet()))listener.stop(id,0);active.clear();seen.clear();}
    public List<Entry> active(){return List.copyOf(active.values());}
    public int queued(){return waiting.stream().mapToInt(u->u.entries().size()).sum();}
}
