package com.reality.common.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRegion;

import java.util.*;

/** Per rule/player, server-thread only. Samples dependencies; walks the graph only on actual change.
 * Losing a condition forgets renewals, never writes an inverse or clears somebody else's status. */
public final class CanvasSustainedState {
    private final CanvasEventProgram program;
    private final List<StudioDataInput> references;
    private final List<CanvasRegion> regions;
    private Object[] lastInputs;
    private Map<String,List<CanvasEventProgram.Effect>> selected=Map.of();
    private final Map<String,Long> due=new HashMap<>();
    private long lastTime=-1,evaluations;
    public CanvasSustainedState(CanvasEventProgram program){this.program=program;references=program.references();regions=program.nodes().stream().map(CanvasEventProgram.Node::region).filter(Objects::nonNull).toList();}
    public List<StudioDataInput> references(){return references;}
    public long evaluations(){return evaluations;}
    /** Current selected statuses let sibling sustained paths resolve priority together,
     * even when only one path is due for renewal this tick. */
    public List<CanvasEventProgram.Effect> current(){return selected.values().stream().flatMap(List::stream).toList();}
    public List<CanvasEventProgram.Effect> sample(StudioDataInput.Context input,boolean allowed,long now){
        if(program.timeWindow()!=null)throw new IllegalArgumentException("持续时间窗需要实际日内时钟");
        return sampleAccepted(input,allowed,now);
    }
    public List<CanvasEventProgram.Effect> sample(StudioDataInput.Context input,boolean allowed,long now,long worldDayTime){
        return sampleAccepted(input,allowed&&program.acceptsTime(worldDayTime),now);
    }
    private List<CanvasEventProgram.Effect> sampleAccepted(StudioDataInput.Context input,boolean allowed,long now){
        if(now<0)throw new IllegalArgumentException("游戏时间无效");
        // A closed gate stops renewal without capturing values or touching existing effects.
        var key=new Object[allowed?1+references.size()*2+regions.size():1];key[0]=allowed;int index=1;
        if(allowed){
            for(var ref:references){key[index++]=input.available(ref.subject());key[index++]=ref.read(input);}
            for(var region:regions)key[index++]=region.contains(input);
        }
        boolean rewind=now<lastTime;lastTime=now;
        if(rewind||!Arrays.equals(lastInputs,key)){
            lastInputs=key;evaluations++;var next=new LinkedHashMap<String,List<CanvasEventProgram.Effect>>();
            if(allowed)for(var e:program.evaluate(input)){
                String id=e.sustainedMedia()?e.mediaAction().channel():e.nativeStatus()!=null?e.nativeStatus().id():e.status().id();String channel=e.subject()+":"+e.operation()+":"+id;
                next.computeIfAbsent(channel,k->new ArrayList<>()).add(e);
            }
            due.keySet().retainAll(next.keySet());for(var entry:next.entrySet())if(rewind||!entry.getValue().equals(selected.get(entry.getKey())))due.put(entry.getKey(),now);
            selected=next;
        }
        var outputs=new ArrayList<CanvasEventProgram.Effect>();
        for(var entry:selected.entrySet())if(now>=due.getOrDefault(entry.getKey(),now)){
            var group=entry.getValue();int priority=group.stream().mapToInt(CanvasEventProgram.Effect::priority).max().orElseThrow();
            long shortest=group.stream().filter(e->e.priority()==priority).mapToLong(e->e.sustainedMedia()?20:e.nativeStatus()!=null?e.nativeStatus().duration():e.status().duration()).min().orElseThrow();
            due.put(entry.getKey(),Math.addExact(now,Math.max(1,shortest/2)));outputs.addAll(group);
        }
        return List.copyOf(outputs);
    }
    /** A rejected output may be repaired later; do not spin expensive registry/storage validation every tick. */
    public void retry(long now){due.replaceAll((key,value)->Math.addExact(now,20));}
}
