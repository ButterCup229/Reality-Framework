package com.reality.neoforge.entity;

import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.common.creator.trigger.CanvasChangeSubscriptions;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.script.CanvasPhysicalScripts;
import com.reality.core.creator.trigger.CanvasEntityEvent;

import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.creator.script.BlueprintObjectScripts;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import java.util.*;

/** Exact physical-entity subscriptions, sharing the world/player/item causal budget. */
public final class BlueprintEntityChanges{
    private static final CanvasChangeSubscriptions<LivingEntity> INDEX=new CanvasChangeSubscriptions<>();
    private record Registration(EntityBlueprint definition,List<CanvasEntityEvent> programs){}
    private static final Map<LivingEntity,Registration> REGISTERED=new IdentityHashMap<>();
    private static final Map<LivingEntity,Long> WARNINGS=new WeakHashMap<>();
    public static boolean active(){return !INDEX.isEmpty();}
    public static void clear(){INDEX.clear();REGISTERED.clear();WARNINGS.clear();}
    static void remove(LivingEntity entity){if(REGISTERED.remove(entity)==null)return;INDEX.remove(entity);WARNINGS.remove(entity);ExternalRuleService.refreshChangeListener();}
    static void observe(LivingEntity entity,EntityBlueprint definition){
        if(!ExternalRuleService.changeRuntimeAvailable())return;
        var programs=definition.events().stream().filter(e->e.program().changeWatch()!=null).toList();if(programs.isEmpty())return;
        var keys=new LinkedHashSet<CanvasChangeSubscriptions.Key>();
        for(var event:programs){var watch=event.program().changeWatch();
            if(watch.all()){keys.add(new CanvasChangeSubscriptions.Key(HolderType.ENTITY,entity.getStringUUID(),null));keys.add(new CanvasChangeSubscriptions.Key(HolderType.WORLD,null,null));if(!event.players().mode().equals("none"))keys.add(new CanvasChangeSubscriptions.Key(HolderType.PLAYER,null,null));}
            else for(var ref:watch.references()){HolderType type=switch(ref.source()){case ENTITY->HolderType.ENTITY;case PLAYER->HolderType.PLAYER;case WORLD->HolderType.WORLD;default->throw new IllegalArgumentException("生物监听分区不符");};keys.add(new CanvasChangeSubscriptions.Key(type,type==HolderType.ENTITY?entity.getStringUUID():null,VariableId.parse(ref.key())));}
        }
        INDEX.put(entity,keys);REGISTERED.put(entity,new Registration(definition,programs));ExternalRuleService.refreshChangeListener();
    }
    private static boolean valid(LivingEntity entity,Registration r){return r!=null&&entity.isAlive()&&!entity.isRemoved()&&BlueprintEntityRuntime.definition(entity)==r.definition();}
    private static CanvasChangeQueue.Key key(LivingEntity entity,CanvasEntityEvent event,ServerPlayer target){return new CanvasChangeQueue.Key(event.program().id(),entity.getStringUUID()+":"+(target==null?"self":target.getStringUUID()));}
    public static void append(List<VariableChangeJournal.Change> changes,Map<CanvasChangeQueue.Key,CanvasChangeQueue.Task> tasks){
        for(var entity:INDEX.matching(changes)){
            var r=REGISTERED.get(entity);if(!valid(entity,r))continue;
            var invocations=BlueprintEntityEvents.changed(entity,r.programs(),changes);
            if(r.programs().stream().anyMatch(e->CanvasPhysicalScripts.scripted(e.program()))){
                var once=new java.util.concurrent.atomic.AtomicBoolean();var trace=ExternalRuleService.captureChanges();
                for(var call:invocations)for(var event:call.events()){var i=call.input();var id=BlueprintEntityEvents.changeKey(entity,event.program(),i.target()==null?null:i.target().getUUID(),i.participant()==null?null:i.participant().getUUID());
                    tasks.putIfAbsent(id,new CanvasChangeQueue.Task(id,()->{if(once.compareAndSet(false,true))try(var cause=ExternalRuleService.resumeChanges(trace)){
                        BlueprintObjectScripts.changes(entity,entity.getServer(),()->{for(var next:invocations){var n=next.input();var eligible=next.events().stream().filter(e->!ExternalRuleService.changeSuppressed(trace,BlueprintEntityEvents.changeKey(entity,e.program(),n.target()==null?null:n.target().getUUID(),n.participant()==null?null:n.participant().getUUID()))).toList();if(!eligible.isEmpty())execute(entity,r,new BlueprintEntityEvents.Invocation(n,eligible),eligible.getFirst());}});
                    }return false;}));
                }continue;
            }
            for(var invocation:invocations){
                var input=invocation.input();for(var event:invocation.events()){var key=BlueprintEntityEvents.changeKey(entity,event.program(),input.target()==null?null:input.target().getUUID(),input.participant()==null?null:input.participant().getUUID());tasks.putIfAbsent(key,new CanvasChangeQueue.Task(key,()->execute(entity,r,invocation,event)));}
            }
        }
    }
    private static boolean execute(LivingEntity entity,Registration r,BlueprintEntityEvents.Invocation invocation,CanvasEntityEvent current){
        if(!valid(entity,r)||invocation.input().target()!=null&&invocation.input().target().isRemoved())return false;
        try{
            return BlueprintEntityEvents.executeChanged(entity,invocation,current);
        }catch(RuntimeException error){if(error.getSuppressed().length>0)throw error;long now=entity.level().getGameTime();if(now>=WARNINGS.getOrDefault(entity,Long.MIN_VALUE)){WARNINGS.put(entity,now+100);RealityMod.LOGGER.warn("实体 {} 数值变化分支未执行：{}",entity.getUUID(),error.getMessage());}return true;}
    }
    private BlueprintEntityChanges(){}
}
