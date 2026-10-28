package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.script.CanvasPhysicalScripts;
import com.reality.core.creator.trigger.CanvasBlockEvent;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.common.creator.trigger.CanvasSustainedState;
import com.reality.core.event.EventType;
import java.util.*;

/** Only loaded physical blocks renew; selected target and automatic source are distinct. */
final class BlueprintBlockSustained {
    final List<CanvasBlockEvent> events;
    final com.reality.neoforge.creator.script.BlueprintSustainedScripts scripts=new com.reality.neoforge.creator.script.BlueprintSustainedScripts();
    boolean scripted(){return events.stream().anyMatch(e->CanvasPhysicalScripts.scripted(e.program()));}
    List<CanvasEventProgram> active(List<CanvasBlockEvent> programs){return programs.stream().map(CanvasBlockEvent::program).filter(p->!halted.contains(p.id())).toList();}
    private record Key(UUID program,UUID target){}
    private final BlueprintBlockEntity block;
    private final Map<Key,CanvasSustainedState> states=new HashMap<>();
    private final Set<Key> sampled=new HashSet<>();
    private final Map<UUID,String> signatures=new HashMap<>();
    private final Set<UUID> halted=new HashSet<>();
    private long lastTick=Long.MIN_VALUE;
    BlueprintBlockSustained(BlueprintBlockEntity block,BlockBlueprint definition){
        this.block=block;events=definition.events().stream().filter(e->e.program().event()==EventType.CONDITION_SUSTAINED).toList();
        var saved=block.sustainHalted();for(var e:events){String signature=BlueprintBlockCombinations.signature(e);signatures.put(e.program().id(),signature);if(signature.equals(saved.getString(e.program().id()+":"+signature))||signature.equals(saved.getString(e.program().id().toString())))halted.add(e.program().id());}
    }
    boolean begin(long now){if(events.isEmpty()||halted.size()==events.size()||lastTick==now)return false;lastTick=now;sampled.clear();scripts.begin();return true;}
    List<CanvasEventProgram.Effect> sample(List<CanvasBlockEvent> programs,UUID target,UUID owner,StudioDataInput.Context context,long now){
        var outputs=new ArrayList<CanvasEventProgram.Effect>();
        for(var e:programs){if(halted.contains(e.program().id()))continue;var key=new Key(e.program().id(),target);sampled.add(key);var state=states.get(key);
            if(state==null){if(states.size()>=4096)throw new IllegalStateException("方块持续状态的参与记录超过安全容量");state=new CanvasSustainedState(e.program());states.put(key,state);}
            outputs.addAll(state.sample(context,e.program().owner().equals(owner),now,block.getLevel().getDayTime()));
        }
        return outputs;
    }
    void retry(List<CanvasBlockEvent> programs,UUID target,long now){for(var e:programs){var state=states.get(new Key(e.program().id(),target));if(state!=null)state.retry(now);}}
    void halt(List<CanvasBlockEvent> programs){var saved=block.sustainHalted();for(var e:programs){halted.add(e.program().id());String signature=signatures.get(e.program().id());saved.putString(e.program().id()+":"+signature,signature);}block.sustainHalted(saved);}
    void finish(){states.keySet().retainAll(sampled);scripts.finish();}
}
