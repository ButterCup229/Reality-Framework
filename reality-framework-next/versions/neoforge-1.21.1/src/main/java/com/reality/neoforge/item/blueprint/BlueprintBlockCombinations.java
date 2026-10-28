package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBlockEvent;
import com.reality.core.creator.trigger.CanvasBudgetReferences;
import com.reality.core.creator.trigger.CanvasBudgetSources;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.event.EventType;
import net.minecraft.nbt.CompoundTag;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.reality.neoforge.creator.trigger.BlueprintCausality;
import com.reality.neoforge.creator.trigger.CanvasProgressNbt;

/** Chunk-owned progress, keyed by trigger and actual user. A read/preview never advances it. */
final class BlueprintBlockCombinations {
    static String signature(CanvasBlockEvent event){if(event.program().delay()!=null&&event.budget()!=null)event=new CanvasBlockEvent(event.program(),event.players(),event.budget().privateDefinition());return UUID.nameUUIDFromBytes(event.toString().getBytes(StandardCharsets.UTF_8)).toString();}
    static String delaySignature(CanvasBlockEvent event,com.reality.core.creator.content.BlockBlueprint definition){var suffix=com.reality.core.creator.trigger.CanvasBudgetReferences.delayDependencies(event.program(),CanvasBudgetSources.bindings(definition.events().stream().map(CanvasBlockEvent::program).toList(),definition.events().stream().map(CanvasBlockEvent::budget).filter(Objects::nonNull).toList()));var base=signature(event);return suffix.isEmpty()?base:UUID.nameUUIDFromBytes((base+suffix).getBytes(StandardCharsets.UTF_8)).toString();}
    static final class Pending {
        final Set<UUID> ready=new HashSet<>();final Map<String,CompoundTag> updates=new LinkedHashMap<>();
        final BlueprintDeferredRuntime.SequenceChanges waits=new BlueprintDeferredRuntime.SequenceChanges();
        final BlueprintCausality causality=new BlueprintCausality();
        boolean accepted;
        final Set<UUID> funded=new HashSet<>();final Map<UUID,Integer> priorities=new HashMap<>();
        final Map<String,CompoundTag> before=new LinkedHashMap<>();
        boolean current(BlueprintBlockEntity block){return before.entrySet().stream().allMatch(e->e.getValue().equals(block.combination(e.getKey())));}
        boolean allows(CanvasEventProgram program){return funded.contains(program.id())?ready.contains(program.id()):program.combination()==null||!program.combination().persistent()||ready.contains(program.id());}
        void commit(BlueprintBlockEntity block){if(!updates.isEmpty())waits.commit(()->block.commitCombinations(updates));}
    }
    static Pending prepare(BlueprintBlockEntity block,List<CanvasBlockEvent> events,Map<UUID,String> signatures,
                           UUID owner,UUID user,UUID target,UUID actor,EventType actual,StudioDataInput.Context context,
                           com.reality.neoforge.creator.trigger.BlueprintTimeBudgets budgets,com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner funding){
        var result=new Pending();if(actual==null)return result;
        for(var event:events){var program=event.program();var combination=program.combination();
            boolean funded=budgets.sequential(program);if(funded)result.funded.add(program.id());
            if(!funded&&(combination==null||!combination.persistent())||!program.owner().equals(owner)||!program.accepts(actual))continue;
            if(user==null&&combination!=null&&combination.requiresParticipant())continue;
            if(program.delay()!=null&&BlueprintDeferredRuntime.waitingBlock(block,program.id(),target,user)){result.accepted=true;continue;}
            String legacy=program.id()+":"+user+(event.players().mode().equals("user")?"":":"+(target==null?"self":target)),signature=signatures.get(program.id()),key=legacy+":"+signature;
            result.before.put(key,block.combination(key).copy());result.before.put(legacy,block.combination(legacy).copy());
            var row=block.combination(key);if(row.isEmpty())row=block.combination(legacy);var previous=signature.equals(row.getString("configuration"))?new CanvasEventCombination.State(row.getLong("mask"),row.getInt("cursor"),row.contains("start")?row.getLong("start"):null,row.getLong("time"),row.contains("token")?row.getString("token"):null,row.contains("ready")?row.getLong("ready"):null):CanvasEventCombination.State.empty();
            if(signature.equals(row.getString("configuration")))previous=CanvasProgressNbt.read(row,previous);
            var source=program.sequence()!=null&&program.sequence().stages().stream().anyMatch(s->s.cancellation()!=null)?new BlueprintDeferredRuntime.SequenceSource(block.itemId(),UUID.fromString(block.holderId()),actor,block.getLevel().dimension().location().toString(),context.position("self"),new com.reality.common.creator.trigger.CanvasDeferredStore.BlockSource(block.flowId(),target,block.getBlockPos().asLong()),null,new com.reality.common.creator.trigger.CanvasDeferredStore.Participant(user),BlueprintItemOverrides.reference(block.source()),delaySignature(event,block.definition().orElseThrow()),key):null;
            var gate=source==null?new BlueprintDeferredRuntime.SequenceGate(false,previous):BlueprintDeferredRuntime.sequenceGate(source,program,previous);if(gate.blocked())continue;
            var causalKey=BlueprintCausality.key(program,block.holderId()+":"+(target==null?"self":target),user);
            if(result.causality.blocked(program,block.gameTime(),gate.state(),causalKey))continue;
            var paid=funded?(program.sequence()!=null?funding.advance(program,actual,block.getLevel().getDayTime(),actual+":"+block.gameTime(),gate.state(),context,user):funding.single(program,budgets.binding(program),actual,block.getLevel().getDayTime(),actual+":"+block.gameTime(),gate.state(),context,user)):null;
            boolean accepted=paid!=null?paid.accepted():program.combinationInputPriority(actual,block.gameTime(),block.getLevel().getDayTime(),gate.state(),context)!=null;
            result.accepted|=accepted;
            // Native main/offhand fallback for one click is not a second ordered action.
            var step=paid!=null?paid.step():accepted?program.advanceAcceptedCombination(actual,block.gameTime(),actual+":"+block.gameTime(),gate.state(),context):new CanvasEventCombination.Step(false,gate.state());
            step=result.causality.advance(program,actual,block.gameTime(),gate.state(),step,context,causalKey);
            if(step.fire()){result.ready.add(program.id());if(paid!=null)result.priorities.put(program.id(),paid.priority());}
            if(!step.next().equals(previous)){if(source!=null)result.waits.advance(source,program,previous,step.next(),context);var state=step.next();var next=new CompoundTag();next.putString("configuration",signature);next.putLong("mask",state.mask());next.putInt("cursor",state.cursor());next.putLong("time",state.time());
                if(state.started()!=null)next.putLong("start",state.started());if(state.lastToken()!=null)next.putString("token",state.lastToken());if(state.readyAt()!=null)next.putLong("ready",state.readyAt());CanvasProgressNbt.write(next,state);result.updates.put(key,next);}
        }
        block.checkCombinationCapacity(result.updates.keySet());return result;
    }
    private BlueprintBlockCombinations(){}
}
