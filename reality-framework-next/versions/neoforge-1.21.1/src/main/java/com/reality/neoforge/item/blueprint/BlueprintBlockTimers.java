package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.trigger.CanvasBlockEvent;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasConditionalClocks;

import net.minecraft.nbt.CompoundTag;
import java.util.*;

/** Per-physical-block clocks. Unconditional inputs skip idle deadlines; conditional
 * inputs sample prerequisites in the runtime's actual recipient context each tick. */
final class BlueprintBlockTimers {
    private record Clock(String key,CanvasBlockEvent event,CanvasEventSource source,CompoundTag state){}
    private final BlueprintBlockEntity block;
    private final List<Clock> clocks=new ArrayList<>();
    final CanvasConditionalClocks conditional;
    private final Set<UUID> dueSources=new HashSet<>();
    Set<UUID> dueSources(){return Set.copyOf(dueSources);}
    private long next=Long.MAX_VALUE,lastObservation=Long.MIN_VALUE;
    static String key(CanvasBlockEvent event){return event.program().clockIdentity()+":"+UUID.nameUUIDFromBytes(event.program().schedule().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    static String key(CanvasEventSource source){return source.id()+":"+UUID.nameUUIDFromBytes(source.clock().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    BlueprintBlockTimers(BlueprintBlockEntity block,BlockBlueprint definition){
        this.block=block;conditional=new CanvasConditionalClocks(definition.events().stream().map(e->e.program()).toList());var saved=block.timerData();boolean changed=false;long now=block.gameTime();
        var shared=new HashMap<String,CompoundTag>();
        for(var e:definition.events())for(var source:e.program().eventSources())if(source.clock()!=null){String legacy=source.id().toString(),signature=source.clock().toString(),key=key(source);var row=shared.getOrDefault(key,saved.getCompound(key));if(row.isEmpty()&&signature.equals(saved.getCompound(legacy).getString("configuration")))row=saved.getCompound(legacy).copy();
            if(!signature.equals(row.getString("configuration"))||!row.contains("start")||row.getLong("start")>now){long start=row.contains("configuration")?now:block.eventStart();row=new CompoundTag();row.putString("configuration",signature);row.putLong("start",start);row.putLong("count",0);saved.put(key,row);changed=true;}
            if(row.getLong("count")<0)throw new IllegalArgumentException("方块定时次数无效");shared.put(key,row);clocks.add(new Clock(key,e,source,row));
        }
        if(changed)block.timerData(saved);if(!clocks.isEmpty())next=now;
    }
    List<CanvasBlockEvent> ready(){
        // Null means this caller did not acquire the observation; it must not advance the clock.
        long now=block.gameTime();if(!conditional.active()&&now<next||now==lastObservation)return null;lastObservation=now;conditional.begin(now);var ready=new LinkedHashSet<CanvasBlockEvent>();dueSources.clear();
        for(var clock:clocks){var row=clock.state();if(conditional.contains(clock.event().program().id())||clock.event().program().clockInputDue(clock.source(),now-row.getLong("start"),block.getLevel().getDayTime(),row.getLong("count"),row.contains("last")?row.getLong("last"):null,row.contains("day")?row.getLong("day"):null)){ready.add(clock.event());dueSources.add(clock.source().id());}}
        return List.copyOf(ready);
    }
    void observed(Set<UUID> fired){
        long now=block.gameTime();conditional.finish();if(!conditional.active()&&now<next)return;boolean changed=false;next=Long.MAX_VALUE;
        var counted=new HashSet<String>();
        for(var clock:clocks){if(conditional.contains(clock.event().program().id()))continue;var row=clock.state();long start=row.getLong("start"),elapsed=now-start;
            if(dueSources.contains(clock.source().id())&&fired.contains(clock.event().program().id())&&counted.add(clock.key())){row.putLong("count",Math.addExact(row.getLong("count"),1));row.putLong("last",elapsed);if(clock.source().clock().timerMode().equals("daily"))row.putLong("day",Math.floorDiv(block.getLevel().getDayTime(),24000));changed=true;}
            long future=clock.source().clock().nextCheck(elapsed,row.getLong("count"));next=Math.min(next,future>Long.MAX_VALUE-start?Long.MAX_VALUE:start+future);
        }
        if(changed){var data=block.timerData();for(var clock:clocks)data.put(clock.key(),clock.state());block.timerData(data);}
    }
}
