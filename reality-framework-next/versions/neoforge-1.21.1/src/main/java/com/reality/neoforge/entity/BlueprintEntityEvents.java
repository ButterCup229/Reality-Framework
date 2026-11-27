package com.reality.neoforge.entity;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.graph.CanvasRandomContext;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.script.CanvasPhysicalScripts;
import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import com.reality.core.creator.trigger.CanvasEntityEvent;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasRegion;

import com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner;
import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasTimeBudgetRuntime;
import com.reality.neoforge.creator.trigger.BlueprintTimeBudgets;
import com.reality.neoforge.creator.script.BlueprintObjectScripts;
import com.reality.neoforge.creator.script.ExternalJavaScriptRuntime;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.common.creator.trigger.CanvasObjectRangeState;
import com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime;
import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.damagesource.DamageSource;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import java.util.*;

/** Native, committed inputs only. Viewing the same entity never runs its effects. */
@EventBusSubscriber(modid=RealityMod.MOD_ID)
public final class BlueprintEntityEvents{
    private static final CanvasEffectEngine ENGINE=new CanvasEffectEngine();
    private static final Map<LivingEntity,Registration> LOADED=new IdentityHashMap<>();
    private static final Set<LivingEntity> DISPLAY_SOURCES=Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<LivingEntity> DEATHS=Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<LivingEntity,Long> WARNINGS=new WeakHashMap<>();
    private record Clicks(long tick,Set<UUID> players){}
    private static final Map<LivingEntity,Clicks> CLICKS=new WeakHashMap<>();
    private static long captures;
    private static final String SESSION=UUID.randomUUID().toString();
    private static long sequence;
    /** Recursion deduplication must distinguish the real participant from the output recipient
     * and distinguish two different actual event inputs of one combination. */
    record ExecutionKey(UUID entity,UUID program,UUID target,UUID participant,EventType actual){}
    private static final Set<ExecutionKey> EXECUTED=new HashSet<>();
    private static int depth;
    record Spatial(CanvasEntityEvent event,CanvasEventSource source){}
    record Registration(EntityBlueprint definition,List<StudioDataInput> references,BlueprintEntityTimers timers,BlueprintEntityCombinations combinations,BlueprintEntitySustained sustained,CanvasObjectRangeState ranges,List<Spatial> spatial,BlueprintTimeBudgets budgets){}
    record Input(ServerPlayer actor,ServerPlayer target,UUID owner,StudioDataInput.Context context,ServerPlayer participant){
        Input(ServerPlayer actor,ServerPlayer target,UUID owner,StudioDataInput.Context context){this(actor,target,owner,context,actor);}
    }
    record Invocation(Input input,List<CanvasEntityEvent> events){}
    public static long captures(){return captures;}
    public static void clear(){LOADED.clear();DISPLAY_SOURCES.clear();DEATHS.clear();WARNINGS.clear();CLICKS.clear();EXECUTED.clear();depth=0;captures=0;BlueprintEntityChanges.clear();}
    public static boolean hasBudgetDisplays(){return !DISPLAY_SOURCES.isEmpty();}
    public static List<CanvasBudgetDisplay> budgetDisplays(LivingEntity entity,ServerPlayer viewer){
        var r=LOADED.get(entity);if(r==null||!DISPLAY_SOURCES.contains(entity)||!valid(entity)||!entity.isAlive()||entity.isInvisibleTo(viewer)||viewer.level()!=entity.level()||BlueprintEntityRuntime.definition(entity)!=r.definition())return List.of();
        var view=BlueprintEntityRuntime.view(entity,viewer);if(view==null||!view.properties().visible()||view.selected().stateId()==null)return List.of();
        return r.budgets().displays("entity",entity.getUUID(),"指向生物 · "+r.definition().name(),viewer,view.selected().stateId());
    }
    /** A purely visual/template-layer change must not reset loaded clocks, renewal due times
     * or the last spatial sample. Event edits retain the existing signature-based policy. */
    static Registration retainUnchangedEvents(Registration old,EntityBlueprint definition){
        if(old==null||definition==null||!old.definition().events().equals(definition.events()))return null;
        return new Registration(definition,old.references(),old.timers(),old.combinations(),old.sustained(),old.ranges(),old.spatial(),old.budgets());
    }
    private static Registration observe(LivingEntity entity){
        var definition=BlueprintEntityRuntime.definition(entity);var old=LOADED.get(entity);if(old!=null&&old.definition()==definition)return old;
        var retained=retainUnchangedEvents(old,definition);
        if(retained!=null){BlueprintEntityChanges.remove(entity);BlueprintEntityChanges.observe(entity,definition);LOADED.put(entity,retained);return retained;}
        LOADED.remove(entity);DISPLAY_SOURCES.remove(entity);BlueprintEntityChanges.remove(entity);if(definition==null||definition.events().isEmpty())return null;
        if(LOADED.size()>=16_384)throw new IllegalStateException("同时活动的实体流程超过安全容量");
        BlueprintEntityRuntime.initialize(entity);var refs=new LinkedHashSet<StudioDataInput>();definition.events().forEach(e->refs.addAll(e.program().references()));
        var r=new Registration(definition,List.copyOf(refs),new BlueprintEntityTimers(entity,definition),new BlueprintEntityCombinations(entity,definition),new BlueprintEntitySustained(entity,definition),new CanvasObjectRangeState(),definition.events().stream().flatMap(e->e.program().eventSources().stream().filter(s->s.range()!=null).map(s->new Spatial(e,s))).toList(),budgets(entity,definition));LOADED.put(entity,r);if(r.budgets().hasDisplays())DISPLAY_SOURCES.add(entity);BlueprintEntityChanges.observe(entity,definition);return r;
    }
    private static boolean valid(LivingEntity entity){return !entity.level().isClientSide()&&!(entity instanceof Player)&&!entity.isRemoved();}
    private static void warn(LivingEntity entity,RuntimeException error){long now=entity.level().getGameTime();if(now>=WARNINGS.getOrDefault(entity,Long.MIN_VALUE)){WARNINGS.put(entity,now+100);RealityMod.LOGGER.warn("实体 {} 事件未执行，原数据保留",entity.getUUID(),error);}}
    /** Called only after the complete native interaction cancellation vote. */
    public static void interact(LivingEntity entity,ServerPlayer actor){
        if(!valid(entity)||!entity.isAlive()||actor.isSpectator())return;
        var definition=BlueprintEntityRuntime.definition(entity);if(definition==null)return;
        boolean hasEvent=definition.events().stream().anyMatch(e->e.program().accepts(EventType.ON_INTERACT));
        if(!hasEvent&&definition.properties().values().stream().noneMatch(p->p.interaction()!=null))return;
        long now=entity.level().getGameTime();var clicks=CLICKS.get(entity);if(clicks==null||clicks.tick()!=now){clicks=new Clicks(now,new HashSet<>());CLICKS.put(entity,clicks);}
        // One click may send precise, generic and both-hand fallback packets.
        if(!clicks.players().add(actor.getUUID()))return;
        NpcInteractionRuntime.open(entity,actor);
        if(hasEvent)fire(entity,EventType.ON_INTERACT,actor,null);
    }
    public static void died(LivingEntity entity,DamageSource source){if(!valid(entity)||!DEATHS.add(entity))return;fire(entity,EventType.ON_DEATH,source.getEntity() instanceof ServerPlayer p?p:null,null);BlueprintDeferredRuntime.destroyedEntity(entity);}
    @SubscribeEvent public static void damaged(LivingDamageEvent.Post event){
        if(event.getEntity().level().isClientSide()||event.getNewDamage()<=0)return;
        if(event.getSource().getEntity() instanceof LivingEntity source&&valid(source))fire(source,EventType.ON_DAMAGE,null,event.getEntity() instanceof ServerPlayer p?p:null);
        if(valid(event.getEntity()))fire(event.getEntity(),EventType.ON_DAMAGED,event.getSource().getEntity() instanceof ServerPlayer p?p:null,null);
    }
    public static void fire(LivingEntity entity,EventType type,ServerPlayer actor,ServerPlayer hit){
        if(!valid(entity))return;
        BlueprintObjectScripts.action(entity,entity.getServer(),()->{fireBody(entity,type,actor,hit);return true;});
    }
    private static void fireBody(LivingEntity entity,EventType type,ServerPlayer actor,ServerPlayer hit){
        boolean root=depth++==0;if(root)EXECUTED.clear();
        try{var r=observe(entity);if(r==null)return;var accepted=r.definition().events().stream().filter(e->e.program().accepts(type)).toList();String token=SESSION+":"+(++sequence);var invocations=prepare(entity,r,accepted,actor,hit);acceptBudgets(entity,r,invocations,type,token);for(var invocation:invocations)execute(entity,r,invocation,type,token);}
        catch(RuntimeException error){warn(entity,error);}
        finally{depth--;if(root)EXECUTED.clear();}
    }
    @SubscribeEvent public static void tick(EntityTickEvent.Post event){
        if(!(event.getEntity() instanceof LivingEntity entity)||!valid(entity)||!entity.isAlive())return;
        BlueprintObjectScripts.action(entity,entity.getServer(),()->{tickBody(entity);return false;});
    }
    private static void tickBody(LivingEntity entity){
        DEATHS.remove(entity);
        boolean root=depth++==0;if(root)EXECUTED.clear();
        try{var r=observe(entity);if(r==null)return;pollBudgets(entity,r);spatial(entity,r);sustain(entity,r);var ready=r.timers().ready();if(ready==null)return;var fired=new HashSet<UUID>();
            for(var invocation:prepareClock(entity,r,ready)){for(var e:invocation.events())if(e.program().owner().equals(invocation.input().owner()))fired.add(e.program().id());execute(entity,r,invocation,EventType.INTERVAL,"clock:"+entity.level().getGameTime());}
            r.timers().observed(fired);
        }catch(RuntimeException error){warn(entity,error);}finally{depth--;if(root)EXECUTED.clear();}
    }
    private static void spatial(LivingEntity entity,Registration r){
        if(r.spatial().isEmpty()||!r.ranges().begin(entity.level().getGameTime()))return;
        record Delivery(UUID participant,UUID target,EventType event){}
        var online=List.copyOf(entity.getServer().getPlayerList().getPlayers());
        var owners=new HashMap<UUID,UUID>();var snapshots=new HashMap<UUID,Input>();
        var inputs=new LinkedHashMap<Delivery,Input>();var ready=new LinkedHashMap<Delivery,List<CanvasEntityEvent>>();
        var sources=new HashMap<Delivery,Set<UUID>>();
        try{for(var entry:r.spatial()){var e=entry.event();var source=entry.source();
            List<ServerPlayer> targets=e.players().mode().equals("none")?Collections.singletonList(null):online;
            for(var target:targets){if(target!=null&&target.isRemoved())continue;UUID key=target==null?null:target.getUUID();
                if(!owners.containsKey(key)){var view=BlueprintEntityRuntime.view(entity,target);owners.put(key,target==null&&r.definition().canvas().references().stream().anyMatch(ref->ref.source()==VariableDomain.PLAYER)?null:view==null?null:view.selected().stateId());}
                var position=positionContext(entity,target);boolean selected=e.players().region()==null||Boolean.TRUE.equals(e.players().region().contains(position));
                var actual=r.ranges().sampleEvent(e.program(),source.id(),key,owners.get(key),source.range().region().contains(position),selected);if(actual==null)continue;
                var p=e.program();boolean personal=p.combination()!=null&&p.combination().persistent();
                List<ServerPlayer> participants=personal&&p.spatialParticipantTarget()?Collections.singletonList(target):personal&&p.combination().requiresParticipant()?online:Collections.singletonList(null);
                var snapshot=snapshots.computeIfAbsent(key,k->{captures++;return new Input(null,target,owners.get(key),new BlueprintEntityEventContext(entity,null,target,r.references()));});
                for(var participant:participants){
                    if(Set.of("user","target").contains(e.players().mode())&&participant!=target)continue;
                    var delivery=new Delivery(participant==null?null:participant.getUUID(),key,actual);
                    inputs.putIfAbsent(delivery,new Input(null,target,snapshot.owner(),snapshot.context(),participant));var batch=ready.computeIfAbsent(delivery,k->new ArrayList<>());if(!batch.contains(e))batch.add(e);sources.computeIfAbsent(delivery,k->new HashSet<>()).add(source.id());
                }
            }
        }
        for(var entry:ready.entrySet()){var input=inputs.get(entry.getKey());execute(entity,r,new Invocation(new Input(input.actor(),input.target(),input.owner(),CanvasEventSource.routed(input.context(),sources.get(entry.getKey())),input.participant()),entry.getValue()),entry.getKey().event(),"range:"+entity.level().getGameTime());}
        }finally{r.ranges().finish();}
    }
    private static void sustain(LivingEntity entity,Registration r){
        long now=entity.level().getGameTime();var state=r.sustained();if(!state.begin(now))return;
        try{for(var invocation:prepare(entity,r,state.events,null,null)){
            if(state.scripted()){
                var input=invocation.input();var target=input.target()==null?null:input.target().getUUID();var bridge=RealityMod.getInstance().getHolderBridge();CanvasEffectEngine.Holders holders=com.reality.neoforge.creator.content.ContentApplicationEffects.holders(entity.getPersistentData().getUUID(BlueprintEntityRuntime.ID),s->s.domain()==VariableDomain.ENTITY?bridge.ofEntity(entity):s.domain()==VariableDomain.WORLD?bridge.ofLevel(entity.level()):s.domain()==VariableDomain.PLAYER&&s.role()==StudioDataInput.Role.TARGET&&input.target()!=null?bridge.ofPlayer(input.target()):null);
                state.scripts.sample(entity,entity.getUUID(),entity.getServer(),VariableDomain.ENTITY,state.active(invocation.events()),target,input.owner(),input.context(),()->new BlueprintEntityEventContext(entity,null,input.target(),r.references()),now,entity.level().getDayTime(),()->entity.level().getGameTime(),()->entity.level().getDayTime(),
                    ()->LOADED.get(entity)==r&&valid(entity)&&entity.isAlive()&&BlueprintEntityRuntime.definition(entity)==r.definition()&&Objects.equals(owner(entity,r,input.target()),input.owner())&&(input.target()==null||entity.getServer().getPlayerList().getPlayer(target)==input.target())&&invocation.events().stream().allMatch(e->e.players().region()==null||inRange(entity,input.target(),e.players().region())),holders,
                    effects->apply(entity,input,effects,()->{}),error->{if(CanvasChangeQueue.uncertain(error))state.halt(invocation);warn(entity,error);});continue;
            }
            try{var effects=state.sample(invocation,now);for(var e:effects)if(e.nativeStatus()!=null&&com.reality.neoforge.holder.NativeStatusEffects.validate(e.nativeStatus()).value().isInstantenous())throw new IllegalArgumentException("瞬时药水不能作为持续状态续期");if(!effects.isEmpty())apply(entity,invocation.input(),effects,()->{});}
            catch(RuntimeException error){if(error.getSuppressed().length>0){state.halt(invocation);RealityMod.LOGGER.error("实体 {} 持续效果回滚不确定，相关入口已停止；核对日志并修正配置后再发布，不自动重放",entity.getUUID(),error);throw error;}state.retry(invocation,now);warn(entity,error);}
        }}finally{state.finish();}
    }
    private static List<Invocation> prepare(LivingEntity entity,Registration r,List<CanvasEntityEvent> programs,ServerPlayer actor,ServerPlayer hit){
        return prepare(entity,r,programs,actor,hit,(e,p)->true);
    }
    static List<Invocation> changed(LivingEntity entity,List<CanvasEntityEvent> programs,List<com.reality.core.holder.VariableChangeJournal.Change> changes){
        var r=observe(entity);return r==null?List.of():prepareClock(entity,r,programs,changes);
    }
    private static List<Invocation> prepare(LivingEntity entity,Registration r,List<CanvasEntityEvent> programs,ServerPlayer actor,ServerPlayer hit,java.util.function.BiPredicate<CanvasEntityEvent,ServerPlayer> accepts){
        var inputs=new LinkedHashMap<UUID,Input>();var events=new LinkedHashMap<UUID,List<CanvasEntityEvent>>();
        for(var e:programs){
            if(!e.program().acceptsActionTime(entity.level().getGameTime()))continue;
            if(e.program().reactiveWindow()&&!e.program().acceptsTime(entity.level().getDayTime()))continue;
            List<ServerPlayer> targets=switch(e.players().mode()){case "user"->actor==null?List.of():List.of(actor);case "target"->hit==null?List.of():List.of(hit);case "range"->List.copyOf(entity.getServer().getPlayerList().getPlayers());default->Collections.singletonList(null);};
            for(var target:targets){if(target!=null&&target.isRemoved()||!accepts.test(e,target)||e.players().region()!=null&&!inRange(entity,target,e.players().region()))continue;
                UUID key=target==null?null:target.getUUID();
                try{inputs.computeIfAbsent(key,k->{var viewer=target==null?actor:target;var view=BlueprintEntityRuntime.view(entity,viewer);UUID owner=viewer==null&&r.definition().canvas().references().stream().anyMatch(ref->ref.source()==VariableDomain.PLAYER)?null:view==null?null:view.selected().stateId();captures++;return new Input(actor,target,owner,r.budgets().freeze(new BlueprintEntityEventContext(entity,actor,target,r.references()),r.references(),actor,target),actor==null?hit:actor);});}
                catch(RuntimeException error){warn(entity,error);if(error.getSuppressed().length>0)throw error;continue;}
                events.computeIfAbsent(key,k->new ArrayList<>()).add(e);
            }
        }
        return events.entrySet().stream().map(e->new Invocation(inputs.get(e.getKey()),List.copyOf(e.getValue()))).toList();
    }
    private static void execute(LivingEntity entity,Registration registration,Invocation invocation,EventType actual,String token){
        try{executeChecked(entity,registration,invocation,actual,token);}catch(RuntimeException error){warn(entity,error);if(error.getSuppressed().length>0)throw error;}
    }
    private static List<Invocation> prepareClock(LivingEntity entity,Registration r,List<CanvasEntityEvent> programs){
        return prepareClock(entity,r,programs,null);
    }
    private static List<Invocation> prepareClock(LivingEntity entity,Registration r,List<CanvasEntityEvent> programs,List<com.reality.core.holder.VariableChangeJournal.Change> changes){
        record Audience(UUID participant,UUID target){}
        var online=List.copyOf(entity.getServer().getPlayerList().getPlayers());
        var snapshots=new HashMap<UUID,Input>();var inputs=new LinkedHashMap<Audience,Input>();var selected=new LinkedHashMap<Audience,List<CanvasEntityEvent>>();
        var sources=new HashMap<Audience,Set<UUID>>();
        for(var event:programs){
            if(changes!=null&&!event.program().acceptsTime(entity.level().getDayTime()))continue;
            var combo=event.program().combination();boolean targetOnly=combo!=null&&!combo.requiresParticipant()&&event.program().spatialParticipantTarget();
            boolean personal=combo!=null&&combo.persistent()&&(combo.requiresParticipant()||targetOnly);
            List<ServerPlayer> participants=personal?online:Collections.singletonList(null);
            for(var participant:participants){
                if(participant!=null&&participant.isRemoved())continue;
                List<ServerPlayer> targets=switch(event.players().mode()){case "user","target"->participant==null?List.of():List.of(participant);case "range"->online;default->Collections.singletonList(null);};
                for(var target:targets){
                    if(targetOnly&&participant!=target)continue;
                    if(target!=null&&target.isRemoved()||event.players().region()!=null&&!inRange(entity,target,event.players().region()))continue;
                    var targetId=target==null?null:target.getUUID();var key=new Audience(participant==null?null:participant.getUUID(),targetId);
                    var matches=changes==null?r.timers().dueSources():event.program().changeSources(watch->changes.stream().anyMatch(c->watch.matches(c.key().type(),c.key().variable())&&(c.key().type()==com.reality.core.holder.HolderType.WORLD||c.key().type()==com.reality.core.holder.HolderType.ENTITY&&c.key().holder().equals(entity.getStringUUID())||c.key().type()==com.reality.core.holder.HolderType.PLAYER&&targetId!=null&&c.key().holder().equals(targetId.toString()))));
                    if(changes!=null&&(matches.isEmpty()||ExternalRuleService.changeSuppressed(com.reality.neoforge.creator.trigger.BlueprintCausality.key(event.program(),entity.getStringUUID()+":"+(targetId==null?"self":targetId),key.participant()))))continue;
                    sources.computeIfAbsent(key,k->new HashSet<>()).addAll(matches);
                    var snapshot=snapshots.computeIfAbsent(targetId,k->{
                        var view=BlueprintEntityRuntime.view(entity,target);UUID owner=target==null&&r.definition().canvas().references().stream().anyMatch(ref->ref.source()==VariableDomain.PLAYER)?null:view==null?null:view.selected().stateId();
                        captures++;return new Input(null,target,owner,r.budgets().freeze(new BlueprintEntityEventContext(entity,null,target,r.references()),r.references(),null,target),null);
                    });
                    if(changes==null&&r.timers().conditional.contains(event.program().id())&&(!r.timers().conditional.sample(event.program().id(),key.participant(),targetId,snapshot.owner(),snapshot.context())||!event.program().acceptsTime(entity.level().getDayTime())))continue;
                    inputs.putIfAbsent(key,new Input(null,target,snapshot.owner(),snapshot.context(),participant));selected.computeIfAbsent(key,k->new ArrayList<>()).add(event);
                }
            }
        }
        return selected.entrySet().stream().map(e->{var i=inputs.get(e.getKey());return new Invocation(new Input(i.actor(),i.target(),i.owner(),CanvasEventSource.routed(i.context(),sources.get(e.getKey())),i.participant()),List.copyOf(e.getValue()));}).toList();
    }
    static CanvasChangeQueue.Key changeKey(LivingEntity entity,CanvasEventProgram p,UUID target,UUID participant){return com.reality.neoforge.creator.trigger.BlueprintCausality.key(p,entity.getStringUUID()+":"+(target==null?"self":target),participant);}
    private static void executeChecked(LivingEntity entity,Registration registration,Invocation invocation,EventType actual,String token){
        executeChecked(entity,registration,invocation,actual,token,null);
    }
    static boolean executeChanged(LivingEntity entity,Invocation invocation,CanvasEntityEvent current){
        var registration=LOADED.get(entity);if(registration==null||!valid(entity))return false;
        return executeChecked(entity,registration,invocation,EventType.VARIABLE_CHANGED,UUID.randomUUID().toString(),current);
    }
    private static boolean executeChecked(LivingEntity entity,Registration registration,Invocation invocation,EventType actual,String token,CanvasEntityEvent current){
        if(invocation.events().stream().anyMatch(e->CanvasPhysicalScripts.scripted(e.program()))&&!BlueprintObjectScripts.executing(entity)){
            var trace=ExternalRuleService.captureChanges();boolean terminal=!entity.isAlive();
            return BlueprintObjectScripts.submit(entity,entity.getServer(),()->{
                var i=invocation.input();var events=current==null?invocation.events():invocation.events().stream().filter(e->!ExternalRuleService.changeSuppressed(trace,changeKey(entity,e.program(),i.target()==null?null:i.target().getUUID(),i.participant()==null?null:i.participant().getUUID()))).toList();
                if(events.isEmpty()||BlueprintEntityRuntime.definition(entity)!=registration.definition()||(terminal?entity.isAlive():LOADED.get(entity)!=registration||!valid(entity)||!entity.isAlive()))return false;
                var fresh=registration.budgets().freeze(new BlueprintEntityEventContext(entity.level(),entity.isAlive()?entity:null,i.actor(),i.target(),registration.references(),BlueprintEntityEventContext.positionOf(entity)),registration.references(),i.actor(),i.target());
                if(!entity.isAlive())fresh=BlueprintObjectScripts.terminalInput(fresh,i.context(),VariableDomain.ENTITY);
                var next=new Invocation(new Input(i.actor(),i.target(),i.owner(),BlueprintObjectScripts.routed(fresh,i.context(),events.stream().map(CanvasEntityEvent::program).toList()),i.participant()),events);
                return executeNow(entity,registration,next,actual,token,current);
            });
        }
        return executeNow(entity,registration,invocation,actual,token,current);
    }
    private static boolean executeNow(LivingEntity entity,Registration registration,Invocation invocation,EventType actual,String token,CanvasEntityEvent current){
        var input=invocation.input();var effects=new ArrayList<CanvasEventProgram.Effect>();var waits=new ArrayList<CanvasDeferredStore.Task>();UUID pulse=null;
        var plans=new LinkedHashMap<CanvasEventProgram,CanvasEventProgram.Evaluation>();var contexts=new HashMap<CanvasEventProgram,StudioDataInput.Context>();
        var completed=new ArrayList<CanvasChangeQueue.Key>();
        UUID participant=input.participant()==null?null:input.participant().getUUID(),target=input.target()==null?null:input.target().getUUID();
        var accepted=invocation.events().stream().filter(e->(e.budget()==null||registration.budgets().sequential(e.program()))&&(current!=null||e.program().acceptsTime(entity.level().getDayTime()))&&(current==null?!EXECUTED.contains(new ExecutionKey(entity.getUUID(),e.program().id(),target,participant,actual)):e==current||!ExternalRuleService.changeVisited(changeKey(entity,e.program(),target,participant)))&&(e.program().delay()==null||!BlueprintDeferredRuntime.waitingEntity(entity.getUUID(),e.program().id(),target,participant))).toList();
        String fundingToken=actual+":"+token+":"+participant;var funding=BlueprintObjectScripts.funding(fundingToken,()->registration.budgets().sequenceInput(fundingToken));
        var progress=registration.combinations().prepare(accepted,input,actual,token,registration.budgets(),funding);
        try(var causal=progress.causality.enter()){
        var post=funding.after(input.context(),VariableDomain.ENTITY,input.actor()==null?null:input.actor().getUUID(),target);
        var random=new com.reality.core.creator.graph.CanvasRandomContext.Batch();
        for(var event:accepted)if(event.program().owner().equals(input.owner())&&progress.allows(event.program())){
            if(event.program().delay()!=null){
                var p=event.program();Integer priority=progress.funded.contains(p.id())?progress.priorities.get(p.id()):p.triggerPriority(input.context());if(priority==null)continue;if(pulse==null)pulse=token==null?UUID.randomUUID():UUID.nameUUIDFromBytes((actual+":"+token).getBytes(java.nio.charset.StandardCharsets.UTF_8));long now=entity.getServer().overworld().getGameTime();
                waits.add(new CanvasDeferredStore.Task(UUID.randomUUID(),registration.definition().id(),p.id(),entity.getUUID(),input.actor()==null?null:input.actor().getUUID(),entity.level().dimension().location().toString(),now,Math.addExact(now,p.delay().timer().duration()),priority,BlueprintDeferredRuntime.entityDelaySignature(event,registration.definition()),!entity.isAlive(),input.context().position("self"),"PENDING","",null,new CanvasDeferredStore.EntitySource(target)).withPulse(pulse).withParticipant(participant).withRangeInside(p.acceptedRangeInside(input.context())));
                if(current==null)EXECUTED.add(new ExecutionKey(entity.getUUID(),p.id(),target,participant,actual));completed.add(changeKey(entity,p,target,participant));continue;
            }
            var p=event.program();var priority=progress.priorities.get(p.id());var evaluation=priority==null?p.evaluatePlan(random.wrap(input.context())):p.evaluatePlanFromTrigger(random.wrap(post),priority);var key=new ExecutionKey(entity.getUUID(),p.id(),target,participant,actual);
            if((!evaluation.effects().isEmpty()||!evaluation.scripts().isEmpty())&&(current!=null||EXECUTED.add(key))){effects.addAll(evaluation.effects());plans.put(p,evaluation);contexts.put(p,priority==null?input.context():post);completed.add(changeKey(entity,p,target,participant));}
        }
        if(current==null)for(var id:progress.accepted)EXECUTED.add(new ExecutionKey(entity.getUUID(),id,target,participant,actual));
        boolean removed=!entity.isAlive(),scripted=plans.values().stream().anyMatch(p->!p.scripts().isEmpty());
        if(removed)effects.removeIf(e->e.target()==VariableDomain.ENTITY);
        if(!scripted&&effects.isEmpty()&&waits.isEmpty()&&funding.isEmpty()){progress.causality.commit(progress::commit);return false;}
        var waiting=waits.isEmpty()?null:BlueprintDeferredRuntime.prepareEntity(waits);
        var trace=ExternalRuleService.captureChanges();
        java.util.function.Consumer<List<CanvasEventProgram.Effect>> settle=resolved->{try(var cause=ExternalRuleService.resumeChanges(trace)){progress.causality.commit(current!=null?completed:List.of(),()->{
        try{apply(entity,input,resolved,()->{if(waiting!=null)waiting.commit();},progress::commit,funding);}
        catch(RuntimeException error){if(waiting!=null)try{waiting.rollback();}catch(RuntimeException rollback){error.addSuppressed(rollback);}throw error;}
        });}};
        if(scripted){
            var server=entity.getServer();var definition=registration.definition();
            java.util.function.BooleanSupplier guard=()->ExternalRuleService.changeRuntimeAvailable()&&BlueprintEntityRuntime.definition(entity)==definition
                &&(removed?!entity.isAlive():LOADED.get(entity)==registration&&valid(entity)&&entity.isAlive()&&Objects.equals(owner(entity,registration,input.target()),input.owner()))
                &&(input.actor()==null||server.getPlayerList().getPlayer(input.actor().getUUID())==input.actor())&&(input.target()==null||server.getPlayerList().getPlayer(input.target().getUUID())==input.target())&&progress.current()&&(waiting==null||waiting.current());
            var bridge=RealityMod.getInstance().getHolderBridge();CanvasEffectEngine.Holders base=com.reality.neoforge.creator.content.ContentApplicationEffects.holders(entity.getPersistentData().getUUID(BlueprintEntityRuntime.ID),s->s.domain()==VariableDomain.ENTITY?(removed?null:bridge.ofEntity(entity)):s.domain()==VariableDomain.WORLD?bridge.ofLevel(entity.level()):s.domain()==VariableDomain.PLAYER&&s.role()!=StudioDataInput.Role.OBSERVER?(s.role()==StudioDataInput.Role.TARGET?input.target():input.actor())==null?null:bridge.ofPlayer(s.role()==StudioDataInput.Role.TARGET?input.target():input.actor()):null);
            var holders=registration.budgets().holders(base,input.actor(),input.target());var lane=UUID.nameUUIDFromBytes((participant+":"+target).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var outputs=plans.entrySet().stream().map(entry->{var p=entry.getKey();var plan=entry.getValue();if(removed)plan=new CanvasEventProgram.Evaluation(plan.effects().stream().filter(e->e.target()!=VariableDomain.ENTITY&&!e.timingValue()).toList(),plan.scripts());
                return new ExternalJavaScriptRuntime.GraphOutput(entity.getUUID(),lane,VariableDomain.ENTITY,p,plan,contexts.get(p),()->{var fresh=registration.budgets().freeze(new BlueprintEntityEventContext(entity.level(),removed?null:entity,input.actor(),input.target(),registration.references(),BlueprintEntityEventContext.positionOf(entity)),registration.references(),input.actor(),input.target());if(removed)fresh=BlueprintObjectScripts.terminalInput(fresh,input.context(),VariableDomain.ENTITY);return progress.priorities.containsKey(p.id())?funding.after(fresh,VariableDomain.ENTITY,input.actor()==null?null:input.actor().getUUID(),target):fresh;},holders,()->guard.getAsBoolean()&&p.acceptsTime(entity.level().getDayTime()),removed?Set.of(com.reality.common.script.javascript.JavaScriptRole.SELF):Set.of());}).toList();
            BlueprintObjectScripts.await(ExternalJavaScriptRuntime.executeGraph(outputs,guard,resolved->settle.accept(resolved.stream().flatMap(List::stream).toList())));return false;
        }
        settle.accept(effects);
        return current!=null&&completed.contains(changeKey(entity,current.program(),target,participant));
        }
    }
    private static UUID owner(LivingEntity entity,Registration r,ServerPlayer target){var view=BlueprintEntityRuntime.view(entity,target);return target==null&&r.definition().canvas().references().stream().anyMatch(ref->ref.source()==VariableDomain.PLAYER)?null:view==null?null:view.selected().stateId();}
    static void apply(LivingEntity entity,Input input,List<CanvasEventProgram.Effect> effects,Runnable beforeCommit){
        apply(entity,input,effects,beforeCommit,()->{});
    }
    private static void apply(LivingEntity entity,Input input,List<CanvasEventProgram.Effect> effects,Runnable beforeCommit,Runnable afterCommit){
        apply(entity,input,effects,beforeCommit,afterCommit,null);
    }
    private static void apply(LivingEntity entity,Input input,List<CanvasEventProgram.Effect> effects,Runnable beforeCommit,Runnable afterCommit,CanvasSequenceBudgetPlanner funding){
        var mod=RealityMod.getInstance();var bridge=mod.getHolderBridge();
        CanvasEffectEngine.Holders holders=com.reality.neoforge.creator.content.ContentApplicationEffects.holders(entity.getPersistentData().getUUID(BlueprintEntityRuntime.ID),s->{if(s.domain()==VariableDomain.ENTITY)return bridge.ofEntity(entity);if(s.domain()==VariableDomain.WORLD)return bridge.ofLevel(entity.level());if(s.domain()!=VariableDomain.PLAYER||s.role()==StudioDataInput.Role.OBSERVER)return null;var p=s.role()==StudioDataInput.Role.TARGET?input.target():input.actor();return p==null?null:bridge.ofPlayer(p);});
        var active=LOADED.get(entity);if(active!=null)holders=active.budgets().holders(holders,input.actor(),input.target());
        var plan=funding==null?ENGINE.planEffectsForSubjects(effects,holders,mod.getPlayerStateManager().getVariableRegistry()::find):funding.writes(effects,holders,VariableDomain.ENTITY,input.actor()==null?null:input.actor().getUUID(),input.target()==null?null:input.target().getUUID(),mod.getPlayerStateManager().getVariableRegistry()::find);beforeCommit.run();
        try(var batch=com.reality.core.holder.VariableChangeJournal.batch()){
            ENGINE.apply(plan);
            try{afterCommit.run();}catch(RuntimeException error){try{ENGINE.restore(plan);}catch(RuntimeException rollback){error.addSuppressed(rollback);}throw error;}
            batch.commit();
        }
    }
    public static OptionalDouble timerValue(LivingEntity entity,StudioDataInput.Subject subject,VariableId id,ServerPlayer actor,ServerPlayer target){var r=LOADED.get(entity);return r==null?OptionalDouble.empty():r.budgets().read(subject,id,actor,target);}
    static BlueprintTimeBudgets loadedBudgets(LivingEntity entity){var r=LOADED.get(entity);return r!=null&&valid(entity)&&entity.isAlive()&&r.definition()==BlueprintEntityRuntime.definition(entity)?r.budgets():null;}
    private static BlueprintTimeBudgets budgets(LivingEntity entity,EntityBlueprint definition){
        var root=entity.getPersistentData();String key="reality:time_budgets";
        if(root.contains(key)&&!root.contains(key,net.minecraft.nbt.Tag.TAG_COMPOUND))throw new IllegalArgumentException("实体计时储量记录损坏");
        return new BlueprintTimeBudgets(entity.getUUID(),VariableDomain.ENTITY,definition.events().stream().map(e->new BlueprintTimeBudgets.Entry(e.program(),e.budget(),e.players().toString())).toList(),entity.getServer().overworld().getGameTime(),()->entity.getServer().overworld().getGameTime(),root.getCompound(key),data->root.put(key,data));
    }
    private static void acceptBudgets(LivingEntity entity,Registration r,List<Invocation> calls,EventType actual,String token){
        var groups=new LinkedHashMap<CanvasEntityEvent,List<CanvasTimeBudgetRuntime.Audience>>();UUID participant=null,actor=null;
        for(var call:calls){var input=call.input();participant=input.participant()==null?null:input.participant().getUUID();actor=input.actor()==null?null:input.actor().getUUID();
            for(var e:call.events())if(e.budget()!=null&&!r.budgets().sequential(e.program())&&e.program().owner().equals(input.owner())&&e.program().acceptsTime(entity.level().getDayTime())){
                if(e.program().delay()!=null&&BlueprintDeferredRuntime.waitingEntityBudget(entity.getUUID(),e.program().id(),participant))continue;
                Integer priority=e.program().triggerPriority(input.context());if(priority!=null){var target=input.target()==null?null:input.target().getUUID();var key=new ExecutionKey(entity.getUUID(),e.program().id(),target,participant,actual);if(EXECUTED.add(key))groups.computeIfAbsent(e,k->new ArrayList<>()).add(new CanvasTimeBudgetRuntime.Audience(target,priority));}
            }
        }
        long now=entity.getServer().overworld().getGameTime();for(var entry:groups.entrySet()){if(participant==null&&entry.getKey().budget().value().scope().equals("player"))continue;r.budgets().runtime(entry.getKey().program().id()).accept(participant,actor,entry.getValue(),actual,now,token);}
        pollBudgets(entity,r);
    }
    private static void pollBudgets(LivingEntity entity,Registration r){
        var server=entity.getServer();var mod=RealityMod.getInstance();var bridge=mod.getHolderBridge();
        for(var due:r.budgets().ready()){
            var ticket=due.ticket();var actor=ticket.actor()==null?null:server.getPlayerList().getPlayer(ticket.actor());
            if(ticket.participant()!=null&&server.getPlayerList().getPlayer(ticket.participant())==null||ticket.actor()!=null&&actor==null||ticket.audience().stream().anyMatch(a->a.target()!=null&&server.getPlayerList().getPlayer(a.target())==null)){
                due.runtime().defer(ticket,ticket.now()+20);continue;
            }
            try(var batch=com.reality.core.holder.VariableChangeJournal.batch()){
                due.runtime().finish(ticket,()->{
                    if(due.entry().program().delay()!=null){enqueueBudgetDelay(entity,r,due);return;}
                    var applied=new ArrayList<List<CanvasEffectEngine.Write>>();
                    try{
                        var frozen=new LinkedHashMap<CanvasTimeBudgetRuntime.Audience,List<CanvasEventProgram.Effect>>();
                        for(var audience:ticket.audience()){
                            var target=audience.target()==null?null:server.getPlayerList().getPlayer(audience.target());
                            var context=r.budgets().freeze(new BlueprintEntityEventContext(entity.level(),entity.isAlive()?entity:null,actor,target,r.references(),BlueprintEntityEventContext.positionOf(entity)),r.references(),actor,target);
                            var effects=due.entry().program().evaluateFromTrigger(context,audience.priority());
                            frozen.put(audience,entity.isAlive()?effects:effects.stream().filter(e->e.target()!=VariableDomain.ENTITY&&!e.timingValue()).toList());
                        }
                        for(var entry:frozen.entrySet()){
                            var target=entry.getKey().target()==null?null:server.getPlayerList().getPlayer(entry.getKey().target());
                            CanvasEffectEngine.Holders holders=com.reality.neoforge.creator.content.ContentApplicationEffects.holders(entity.getPersistentData().getUUID(BlueprintEntityRuntime.ID),s->s.domain()==VariableDomain.ENTITY?bridge.ofEntity(entity):s.domain()==VariableDomain.WORLD?bridge.ofLevel(entity.level()):s.domain()==VariableDomain.PLAYER&&s.role()!=StudioDataInput.Role.OBSERVER?(s.role()==StudioDataInput.Role.TARGET?target:actor)==null?null:bridge.ofPlayer(s.role()==StudioDataInput.Role.TARGET?target:actor):null);
                            var writes=ENGINE.planEffectsForSubjects(entry.getValue(),r.budgets().holders(holders,actor,target),mod.getPlayerStateManager().getVariableRegistry()::find);ENGINE.apply(writes);applied.add(writes);
                        }
                    }catch(RuntimeException error){Collections.reverse(applied);for(var writes:applied)try{ENGINE.restore(writes);}catch(RuntimeException rollback){error.addSuppressed(rollback);}throw error;}
                });batch.commit();
            }catch(RuntimeException error){due.runtime().defer(ticket,ticket.now()+20);warn(entity,error);if(error.getSuppressed().length>0)throw error;}
        }
    }
    private static void enqueueBudgetDelay(LivingEntity entity,Registration r,BlueprintTimeBudgets.Ready ready){
        var ticket=ready.ticket();var p=ready.entry().program();var event=r.definition().events().stream().filter(e->e.program().id().equals(p.id())).findFirst().orElseThrow();
        long now=ticket.now();var origin=BlueprintEntityEventContext.positionOf(entity);var waits=new ArrayList<CanvasDeferredStore.Task>();
        for(var audience:ticket.audience()){
            UUID id=UUID.nameUUIDFromBytes((ticket.request()+":"+audience.target()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            waits.add(new CanvasDeferredStore.Task(id,r.definition().id(),p.id(),entity.getUUID(),ticket.actor(),origin.dimension(),now,Math.addExact(now,p.delay().timer().duration()),audience.priority(),BlueprintDeferredRuntime.entityDelaySignature(event,r.definition()),!entity.isAlive(),origin,"PENDING","",null,new CanvasDeferredStore.EntitySource(audience.target())).withPulse(ticket.request()).withParticipant(ticket.participant()));
        }
        BlueprintDeferredRuntime.prepareEntity(waits).commitOrRollback();
    }
    private static boolean inRange(LivingEntity entity,ServerPlayer target,CanvasRegion region){
        if(target==null)return false;
        return Boolean.TRUE.equals(region.contains(positionContext(entity,target)));
    }
    private static StudioDataInput.Context positionContext(LivingEntity entity,ServerPlayer target){
        return new StudioDataInput.Context(){
            public CanvasRegion.Position position(String subject){return subject.equals("self")?BlueprintEntityEventContext.positionOf(entity):subject.equals("target")?BlueprintEntityEventContext.positionOf(target):null;}
            public boolean available(VariableDomain d){return false;}public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.empty();}public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}
        };
    }
    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event){if(event.getEntity() instanceof LivingEntity e&&!event.getLevel().isClientSide()){LOADED.remove(e);DISPLAY_SOURCES.remove(e);DEATHS.remove(e);WARNINGS.remove(e);CLICKS.remove(e);BlueprintEntityChanges.remove(e);}}
    @SubscribeEvent public static void stop(net.neoforged.neoforge.event.server.ServerStoppedEvent event){clear();}
    private BlueprintEntityEvents(){}
}
