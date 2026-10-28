package com.reality.neoforge.entity;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.trigger.CanvasEntityEvent;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.event.EventType;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime;
import net.minecraft.nbt.*;
import net.minecraft.world.entity.LivingEntity;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.reality.neoforge.creator.trigger.BlueprintCausality;
import com.reality.neoforge.creator.trigger.CanvasProgressNbt;

/** Private native entity NBT, per actual participant. Copying a body cannot copy progress. */
final class BlueprintEntityCombinations {
    private static final String KEY="reality:entity_combinations";
    private static final int LIMIT=4096;
    private final LivingEntity entity;
    private final EntityBlueprint definition;
    private final Map<UUID,String> signatures=new HashMap<>();
    BlueprintEntityCombinations(LivingEntity entity,EntityBlueprint definition){
        this.entity=entity;this.definition=definition;
        for(var event:definition.events())if(event.budget()!=null||event.program().combination()!=null&&event.program().combination().persistent())
            signatures.put(event.program().id(),UUID.nameUUIDFromBytes(event.toString().getBytes(StandardCharsets.UTF_8)).toString());
    }
    final class Pending {
        final Set<UUID> ready=new HashSet<>();
        final Set<UUID> accepted=new HashSet<>();
        final Map<String,CompoundTag> updates=new LinkedHashMap<>();
        final BlueprintDeferredRuntime.SequenceChanges waits=new BlueprintDeferredRuntime.SequenceChanges();
        final BlueprintCausality causality=new BlueprintCausality();
        final Set<UUID> funded=new HashSet<>();final Map<UUID,Integer> priorities=new HashMap<>();
        final Map<String,CompoundTag> before=new LinkedHashMap<>();
        boolean current(){var rows=read().getCompound("rows");return before.entrySet().stream().allMatch(e->e.getValue().equals(rows.getCompound(e.getKey())));}
        boolean allows(CanvasEventProgram p){return funded.contains(p.id())?ready.contains(p.id()):p.combination()==null||!p.combination().persistent()||ready.contains(p.id());}
        void commit(){if(!updates.isEmpty()){var data=read();var rows=data.getCompound("rows");updates.forEach(rows::put);if(rows.size()>LIMIT)throw new IllegalArgumentException("生物组合记录超过安全容量");waits.commit(()->entity.getPersistentData().put(KEY,data));}}
    }
    private CompoundTag read(){
        var root=entity.getPersistentData();
        if(!root.contains(KEY)){var empty=new CompoundTag();empty.putInt("version",1);empty.putUUID("identity",entity.getUUID());empty.put("rows",new CompoundTag());return empty;}
        if(!root.contains(KEY,Tag.TAG_COMPOUND))throw new IllegalArgumentException("生物组合数据损坏，原数据保留");
        var data=root.getCompound(KEY);
        if(data.getInt("version")!=1||!data.hasUUID("identity")||!data.contains("rows",Tag.TAG_COMPOUND))throw new IllegalArgumentException("生物组合格式未知，原数据保留");
        if(!data.getUUID("identity").equals(entity.getUUID())){var empty=new CompoundTag();empty.putInt("version",1);empty.putUUID("identity",entity.getUUID());empty.put("rows",new CompoundTag());return empty;}
        if(data.getCompound("rows").size()>LIMIT)throw new IllegalArgumentException("生物组合记录超过安全容量");
        return data.copy();
    }
    Pending prepare(List<CanvasEntityEvent> events,BlueprintEntityEvents.Input input,EventType actual,String token,
                    com.reality.neoforge.creator.trigger.BlueprintTimeBudgets budgets,com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner funding){
        var result=new Pending();if(actual==null||signatures.isEmpty())return result;
        CompoundTag data=null;
        for(var event:events){var p=event.program();var combo=p.combination();
            boolean funded=budgets.sequential(p);if(funded)result.funded.add(p.id());
            if(!funded&&(combo==null||!combo.persistent())||!p.owner().equals(input.owner())||!p.accepts(actual))continue;
            var user=input.participant();
            // Environmental damage/death has no personal progress owner, never borrow a recipient.
            if(user==null&&combo!=null&&combo.requiresParticipant())continue;
            if(data==null)data=read();var rows=data.getCompound("rows");String key=p.id()+":"+(user==null?"self":user.getStringUUID())+(Set.of("user","target").contains(event.players().mode())?"":":"+(input.target()==null?"self":input.target().getStringUUID())),signature=signatures.get(p.id());
            var row=rows.getCompound(key);result.before.put(key,row.copy());var previous=CanvasEventCombination.State.empty();
            if(rows.contains(key)){
                if(!rows.contains(key,Tag.TAG_COMPOUND)||!row.contains("configuration",Tag.TAG_STRING))throw new IllegalArgumentException("生物组合记录损坏");
                if(signature.equals(row.getString("configuration"))){
                    if(!row.contains("mask",Tag.TAG_LONG)||!row.contains("cursor",Tag.TAG_INT)||!row.contains("time",Tag.TAG_LONG))throw new IllegalArgumentException("生物组合进度损坏");
                    previous=new CanvasEventCombination.State(row.getLong("mask"),row.getInt("cursor"),row.contains("start")?row.getLong("start"):null,row.getLong("time"),row.contains("token")?row.getString("token"):null,row.contains("ready")?row.getLong("ready"):null);
                    previous=CanvasProgressNbt.read(row,previous);
                }
            }
            var source=p.sequence()!=null&&p.sequence().stages().stream().anyMatch(s->s.cancellation()!=null)?new BlueprintDeferredRuntime.SequenceSource(definition.id(),entity.getUUID(),input.actor()==null?null:input.actor().getUUID(),entity.level().dimension().location().toString(),input.context().position("self"),null,new CanvasDeferredStore.EntitySource(input.target()==null?null:input.target().getUUID()),new CanvasDeferredStore.Participant(user==null?null:user.getUUID()),"",BlueprintDeferredRuntime.entityDelaySignature(event,definition),key):null;
            var gate=source==null?new BlueprintDeferredRuntime.SequenceGate(false,previous):BlueprintDeferredRuntime.sequenceGate(source,p,previous);if(gate.blocked())continue;
            var causalKey=BlueprintCausality.key(p,entity.getStringUUID()+":"+(input.target()==null?"self":input.target().getStringUUID()),user==null?null:user.getUUID());
            if(result.causality.blocked(p,entity.level().getGameTime(),gate.state(),causalKey))continue;
            var paid=funded?(p.sequence()!=null?funding.advance(p,actual,entity.level().getDayTime(),token,gate.state(),input.context(),user==null?null:user.getUUID()):funding.single(p,budgets.binding(p),actual,entity.level().getDayTime(),token,gate.state(),input.context(),user==null?null:user.getUUID())):null;
            boolean accepted=paid!=null?paid.accepted():p.combinationInputPriority(actual,entity.level().getGameTime(),entity.level().getDayTime(),gate.state(),input.context())!=null;
            if(accepted)result.accepted.add(p.id());
            var step=paid!=null?paid.step():accepted?p.advanceAcceptedCombination(actual,entity.level().getGameTime(),token,gate.state(),input.context()):new CanvasEventCombination.Step(false,gate.state());
            step=result.causality.advance(p,actual,entity.level().getGameTime(),gate.state(),step,input.context(),causalKey);
            if(step.fire()){result.ready.add(p.id());if(paid!=null)result.priorities.put(p.id(),paid.priority());}
            if(!step.next().equals(previous)){
                if(source!=null)result.waits.advance(source,p,previous,step.next(),input.context());
                if(!rows.contains(key)&&rows.size()>=LIMIT)throw new IllegalArgumentException("此生物累计组合参与者过多，请拆分流程");
                var state=step.next();var next=new CompoundTag();next.putString("configuration",signature);next.putLong("mask",state.mask());next.putInt("cursor",state.cursor());next.putLong("time",state.time());
                if(state.started()!=null)next.putLong("start",state.started());if(state.lastToken()!=null)next.putString("token",state.lastToken());if(state.readyAt()!=null)next.putLong("ready",state.readyAt());CanvasProgressNbt.write(next,state);rows.put(key,next);result.updates.put(key,next);
            }
        }
        return result;
    }
}
