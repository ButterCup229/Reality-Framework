package com.reality.neoforge.entity;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.script.CanvasPhysicalScripts;
import com.reality.core.creator.trigger.CanvasEntityEvent;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.common.creator.trigger.CanvasSustainedState;
import com.reality.core.event.EventType;
import java.util.*;

/** Loaded-body renewal state, not a second status store. Expiry belongs to the native holders. */
final class BlueprintEntitySustained {
    private static final String HALTED="reality:entity_sustain_halted";
    final List<CanvasEntityEvent> events;
    final com.reality.neoforge.creator.script.BlueprintSustainedScripts scripts=new com.reality.neoforge.creator.script.BlueprintSustainedScripts();
    boolean scripted(){return events.stream().anyMatch(e->CanvasPhysicalScripts.scripted(e.program()));}
    List<CanvasEventProgram> active(List<CanvasEntityEvent> programs){return programs.stream().map(CanvasEntityEvent::program).filter(p->!halted.contains(p.id())).toList();}
    private final net.minecraft.world.entity.LivingEntity entity;
    private final Set<UUID> halted=new HashSet<>();
    private final Map<UUID,String> signatures=new HashMap<>();
    private record Key(UUID program,UUID target){}
    private final Map<Key,CanvasSustainedState> states=new HashMap<>();
    private final Set<Key> sampled=new HashSet<>();
    private long lastTick=Long.MIN_VALUE;
    BlueprintEntitySustained(net.minecraft.world.entity.LivingEntity entity,EntityBlueprint definition){
        this.entity=entity;events=definition.events().stream().filter(e->e.program().event()==EventType.CONDITION_SUSTAINED).toList();
        var root=entity.getPersistentData();if(root.contains(HALTED)&&!root.contains(HALTED,net.minecraft.nbt.Tag.TAG_COMPOUND))throw new IllegalArgumentException("持续状态停用记录损坏，原数据保留");
        var saved=root.getCompound(HALTED);for(var e:events){String signature=com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.entitySignature(e);signatures.put(e.program().id(),signature);if(signature.equals(saved.getString(e.program().id().toString())))halted.add(e.program().id());}
    }
    boolean begin(long now){if(events.isEmpty()||halted.size()==events.size()||lastTick==now)return false;lastTick=now;sampled.clear();scripts.begin();return true;}
    List<CanvasEventProgram.Effect> sample(BlueprintEntityEvents.Invocation invocation,long now){
        var outputs=new ArrayList<CanvasEventProgram.Effect>();var input=invocation.input();
        for(var e:invocation.events()){
            if(halted.contains(e.program().id()))continue;
            var key=new Key(e.program().id(),input.target()==null?null:input.target().getUUID());sampled.add(key);
            var state=states.get(key);if(state==null){if(states.size()>=4096)throw new IllegalStateException("实体持续状态的参与记录超过安全容量");state=new CanvasSustainedState(e.program());states.put(key,state);}
            outputs.addAll(state.sample(input.context(),e.program().owner().equals(input.owner()),now,entity.level().getDayTime()));
        }
        return outputs;
    }
    void retry(BlueprintEntityEvents.Invocation invocation,long now){for(var e:invocation.events()){var state=states.get(new Key(e.program().id(),invocation.input().target()==null?null:invocation.input().target().getUUID()));if(state!=null)state.retry(now);}}
    void halt(BlueprintEntityEvents.Invocation invocation){var saved=entity.getPersistentData().getCompound(HALTED).copy();for(var e:invocation.events()){halted.add(e.program().id());saved.putString(e.program().id().toString(),signatures.get(e.program().id()));}entity.getPersistentData().put(HALTED,saved);}
    // Leaving, disconnecting or losing an eligible audience stops renewal; never clear remaining effects.
    void finish(){states.keySet().retainAll(sampled);scripts.finish();}
}
