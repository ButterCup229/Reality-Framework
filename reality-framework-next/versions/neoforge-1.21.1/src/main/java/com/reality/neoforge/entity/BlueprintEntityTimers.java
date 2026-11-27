package com.reality.neoforge.entity;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.trigger.CanvasEntityEvent;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasConditionalClocks;

import net.minecraft.nbt.*;
import net.minecraft.world.entity.LivingEntity;
import java.util.*;

/** Sparse, durable per-entity clocks. An idle tick does not evaluate graphs or rewrite NBT. */
final class BlueprintEntityTimers{
    private static final String KEY="reality:entity_timers";
    private record Clock(CanvasEntityEvent event,CanvasEventSource source,CompoundTag state){}
    private final LivingEntity entity;
    private final List<Clock> clocks=new ArrayList<>();
    final CanvasConditionalClocks conditional;
    private final Set<UUID> dueSources=new HashSet<>();
    Set<UUID> dueSources(){return Set.copyOf(dueSources);}
    private long next=Long.MAX_VALUE,last=Long.MIN_VALUE;
    BlueprintEntityTimers(LivingEntity entity,EntityBlueprint definition){
        this.entity=entity;conditional=new CanvasConditionalClocks(definition.events().stream().map(e->e.program()).toList());var root=entity.getPersistentData();long now=entity.level().getGameTime();
        if(root.contains(KEY)&&!root.contains(KEY,Tag.TAG_COMPOUND))throw new IllegalArgumentException("生物定时数据损坏，原数据保留");
        var data=root.getCompound(KEY).copy();var retained=new HashSet<String>();
        for(var event:definition.events())for(var source:event.program().eventSources())if(source.clock()!=null){String key=source.id().toString();retained.add(key);var row=data.getCompound(key);String signature=source.clock().toString();
            if(!data.contains(key)||!signature.equals(row.getString("configuration"))){row=new CompoundTag();row.putString("configuration",signature);row.putLong("start",now);row.putLong("count",0);data.put(key,row);}
            if(!row.contains("start",Tag.TAG_LONG)||!row.contains("count",Tag.TAG_LONG)||row.getLong("count")<0)throw new IllegalArgumentException("生物定时数据无效");
            if(row.getLong("start")>now){row.putLong("start",now);row.remove("last");row.remove("day");}
            clocks.add(new Clock(event,source,row));
        }
        for(String key:new HashSet<>(data.getAllKeys()))if(!retained.contains(key))data.remove(key);
        if(!data.equals(root.getCompound(KEY))){if(data.isEmpty())root.remove(KEY);else root.put(KEY,data);}
        if(!clocks.isEmpty())next=now;
    }
    List<CanvasEntityEvent> ready(){
        long now=entity.level().getGameTime();if(!conditional.active()&&now<next||now==last)return null;last=now;conditional.begin(now);var result=new LinkedHashSet<CanvasEntityEvent>();dueSources.clear();
        for(var c:clocks){var s=c.state();if(conditional.contains(c.event().program().id())||c.event().program().clockInputDue(c.source(),now-s.getLong("start"),entity.level().getDayTime(),s.getLong("count"),s.contains("last")?s.getLong("last"):null,s.contains("day")?s.getLong("day"):null)){result.add(c.event());dueSources.add(c.source().id());}}
        return List.copyOf(result);
    }
    void observed(Set<UUID> fired){
        long now=entity.level().getGameTime();conditional.finish();if(!conditional.active()&&now<next)return;next=Long.MAX_VALUE;boolean changed=false;
        var counted=new HashSet<UUID>();
        for(var c:clocks){if(conditional.contains(c.event().program().id()))continue;var s=c.state();long start=s.getLong("start"),elapsed=now-start;
            if(dueSources.contains(c.source().id())&&fired.contains(c.event().program().id())&&counted.add(c.source().id())){s.putLong("count",Math.addExact(s.getLong("count"),1));s.putLong("last",elapsed);if(c.source().clock().timerMode().equals("daily"))s.putLong("day",Math.floorDiv(entity.level().getDayTime(),24000));changed=true;}
            long future=c.source().clock().nextCheck(elapsed,s.getLong("count"));next=Math.min(next,future>Long.MAX_VALUE-start?Long.MAX_VALUE:start+future);
        }
        if(changed){var data=new CompoundTag();for(var c:clocks)data.put(c.source().id().toString(),c.state().copy());entity.getPersistentData().put(KEY,data);}
    }
}
