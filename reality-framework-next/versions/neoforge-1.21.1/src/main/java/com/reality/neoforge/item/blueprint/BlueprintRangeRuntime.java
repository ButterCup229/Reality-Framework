package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasRangeTransition;

import com.reality.core.event.EventType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Runtime-only spatial baselines. A newly loaded/transferred stack must first be observed;
 * unknown intervals do not fabricate movement. No component copy or disk write every tick. */
final class BlueprintRangeRuntime {
    record Range(CanvasEventProgram program,CanvasEventSource source){}
    record Inputs(Set<UUID> programs,Set<UUID> sources){Inputs{programs=Set.copyOf(programs);sources=Set.copyOf(sources);}}
    private record Sample(ItemBlueprint definition,long tick,Map<UUID,CanvasRangeTransition.State> states) {}
    private record Lane(UUID target) {}
    private static final Lane UNTARGETED=new Lane(null);
    private static final Map<ItemStack,Map<Lane,Sample>> SAMPLES=new WeakHashMap<>();
    static void clear(){SAMPLES.clear();}
    static boolean needsSample(ItemStack stack,ItemBlueprint item,long tick){var s=SAMPLES.getOrDefault(stack,Map.of()).get(UNTARGETED);return s==null||s.definition()!=item||s.tick()!=tick;}
    static Map<EventType,Inputs> poll(ItemStack stack,ItemBlueprint item,List<Range> programs,
            UUID owner,Entity carrier,BlueprintContext input,long now){
        var lanes=SAMPLES.computeIfAbsent(stack,ignored->new HashMap<>());var lane=input.runtimePotionTarget()==null?UNTARGETED:new Lane(input.runtimePotionTarget().getUUID());var sample=lanes.get(lane);
        if(sample==null&&lanes.size()>=4096)throw new IllegalStateException("药剂范围目标超过安全容量，未覆盖其它目标进度");
        if(sample!=null&&sample.definition()==item&&sample.tick()==now)return Map.of();
        if(sample==null)sample=new Sample(item,now,new HashMap<>());
        else if(sample.definition()!=item){
            var unchanged=new HashMap<UUID,CanvasRangeTransition.State>();
            var current=item.events().stream().flatMap(p->p.eventSources().stream()).collect(java.util.stream.Collectors.toSet());
            for(var old:sample.definition().events())for(var source:old.eventSources())if(current.contains(source)&&sample.states().containsKey(source.id()))unchanged.put(source.id(),sample.states().get(source.id()));
            sample=new Sample(item,now,unchanged);
        }
        else sample=new Sample(item,now,sample.states());
        lanes.put(lane,sample);
        var result=new EnumMap<EventType,Set<UUID>>(EventType.class);var sources=new EnumMap<EventType,Set<UUID>>(EventType.class);var observed=new HashMap<UUID,CanvasRangeTransition.Step>();
        for(var entry:programs){var p=entry.program();var source=entry.source();
            var active=p.owner().equals(owner)?owner:null;
            var step=observed.get(source.id());if(step==null){step=CanvasRangeTransition.sample(active,carrier==null?null:carrier.getUUID(),source.range().region().contains(input),now,sample.states().get(source.id()));observed.put(source.id(),step);sample.states().put(source.id(),step.next());}
            for(var actual:List.of(EventType.ON_ENTER_RANGE,EventType.ON_LEAVE_RANGE))if((actual==EventType.ON_ENTER_RANGE?step.enter():step.leave())&&p.accepts(actual)){result.computeIfAbsent(actual,ignored->new HashSet<>()).add(p.id());sources.computeIfAbsent(actual,ignored->new HashSet<>()).add(source.id());}
        }
        var inputs=new EnumMap<EventType,Inputs>(EventType.class);result.forEach((type,ids)->inputs.put(type,new Inputs(ids,sources.get(type))));return inputs;
    }
    private BlueprintRangeRuntime(){}
}
