package com.reality.neoforge.item.blueprint;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.common.creator.trigger.CanvasChangeSubscriptions;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.common.creator.trigger.CanvasObjectRangeState;
import com.reality.common.creator.trigger.CanvasTimeBudgetRuntime;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.graph.CanvasRandomContext;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.script.CanvasPhysicalScripts;
import com.reality.core.creator.trigger.CanvasBlockEvent;
import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasRegion;

import com.reality.core.event.EventType;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.creator.trigger.BlueprintTimeBudgets;
import com.reality.neoforge.creator.script.BlueprintObjectScripts;
import com.reality.neoforge.creator.script.ExternalJavaScriptRuntime;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** Only loaded physical blocks run. Range recipients never become invented interaction actors. */
@net.neoforged.fml.common.EventBusSubscriber(modid="reality")
public final class BlueprintBlockRuntime {
    private static final CanvasEffectEngine ENGINE=new CanvasEffectEngine();
    private static final CanvasChangeSubscriptions<Registration> INDEX=new CanvasChangeSubscriptions<>();
    private static final Map<BlueprintBlockEntity,Registration> LOADED=new IdentityHashMap<>();
    private static final Set<BlueprintBlockEntity> DISPLAY_SOURCES=Collections.newSetFromMap(new IdentityHashMap<>());
    private static long captures;
    private record Spatial(CanvasBlockEvent event,CanvasEventSource source){}
    private static final class Registration {
        final BlueprintBlockEntity block;final BlockBlueprint definition;final String identity;
        final BlueprintTimeBudgets budgets;final Map<ServerPlayer,BudgetView> viewNodes=new IdentityHashMap<>();
        final List<StudioDataInput> visualRefs;final boolean budgetView,onlyBudgetView;boolean scripted;
        final List<StudioDataInput> references;final Map<UUID,String> signatures;final BlueprintBlockTimers timers;final BlueprintBlockSustained sustained;final CanvasObjectRangeState ranges=new CanvasObjectRangeState();final List<Spatial> spatial;long warning=Long.MIN_VALUE/2;
        Registration(BlueprintBlockEntity block,BlockBlueprint definition){this.block=block;spatial=definition.events().stream().flatMap(e->e.program().eventSources().stream().filter(s->s.range()!=null).map(s->new Spatial(e,s))).toList();this.definition=definition;identity=block.holderId();visualRefs=definition.canvas().references();budgetView=visualRefs.stream().anyMatch(ref->ref.kind()==StudioDataInput.Kind.TIMER);onlyBudgetView=budgetView&&visualRefs.stream().allMatch(ref->ref.kind()==StudioDataInput.Kind.TIMER);var refs=new LinkedHashSet<StudioDataInput>();definition.events().forEach(e->refs.addAll(e.program().references()));references=List.copyOf(refs);var sig=new LinkedHashMap<UUID,String>();for(var e:definition.events())if(e.budget()!=null||e.program().combination()!=null&&e.program().combination().persistent())sig.put(e.program().id(),BlueprintBlockCombinations.signature(e));signatures=Map.copyOf(sig);timers=new BlueprintBlockTimers(block,definition);sustained=new BlueprintBlockSustained(block,definition);budgets=new BlueprintTimeBudgets(UUID.fromString(identity),VariableDomain.BLOCK,definition.events().stream().map(e->new BlueprintTimeBudgets.Entry(e.program(),e.budget(),e.players().toString())).toList(),block.getLevel().getServer().overworld().getGameTime(),()->block.getLevel().getServer().overworld().getGameTime(),block.budgetData(),block::budgetData);}
    }
    private record Input(Registration registration,ServerPlayer actor,ServerPlayer target,UUID owner,StudioDataInput.Context context,ServerPlayer participant){
        Input(Registration registration,ServerPlayer actor,ServerPlayer target,UUID owner,StudioDataInput.Context context){this(registration,actor,target,owner,context,actor);}
    }
    private record BudgetView(UUID selected,long revision,long nextTick){}
    private record Invocation(Input input,List<CanvasBlockEvent> events){}
    public static long captures(){return captures;}
    public static boolean active(){return !INDEX.isEmpty();}
    public static void clear(){INDEX.clear();LOADED.clear();DISPLAY_SOURCES.clear();captures=0;}
    public static void remove(BlueprintBlockEntity block){if(block.getLevel()!=null&&block.getLevel().isClientSide())return;DISPLAY_SOURCES.remove(block);var r=LOADED.remove(block);if(r!=null){INDEX.remove(r);ExternalRuleService.refreshChangeListener();}}
    public static boolean hasBudgetDisplays(){return !DISPLAY_SOURCES.isEmpty();}
    public static List<CanvasBudgetDisplay> budgetDisplays(BlueprintBlockEntity block,ServerPlayer viewer){
        var r=LOADED.get(block);if(r==null||!DISPLAY_SOURCES.contains(block)||!valid(r)||viewer.level()!=block.getLevel())return List.of();
        var selected=block.resolve(viewer);if(selected==null||selected.stateId()==null||!r.definition.properties(selected).visible())return List.of();
        return r.budgets.displays("block",UUID.fromString(r.identity),"指向方块 · "+selected.stateName(),viewer,selected.stateId());
    }
    private static boolean valid(Registration r){var b=r.block;return !b.isRemoved()&&b.getLevel()!=null&&!b.getLevel().isClientSide()&&b.getLevel().hasChunkAt(b.getBlockPos())&&b.getLevel().getBlockEntity(b.getBlockPos())==b&&b.definition().orElse(null)==r.definition;}
    public static void observe(BlueprintBlockEntity block){
        if(block.getLevel()==null||block.getLevel().isClientSide()||!ExternalRuleService.changeRuntimeAvailable())return;
        var definition=block.definition().orElse(null);var old=LOADED.get(block);if(old!=null&&old.definition==definition)return;
        remove(block);block.expireModifiers(true);
        if(definition==null||definition.events().isEmpty())return;
        if(LOADED.size()>=16_384)throw new IllegalStateException("同时活动的方块流程超过安全容量");
        var r=new Registration(block,definition);var keys=new LinkedHashSet<CanvasChangeSubscriptions.Key>();
        for(var e:definition.events()){var w=e.program().changeWatch();if(w==null)continue;
            if(w.all()){keys.add(new CanvasChangeSubscriptions.Key(HolderType.REALITY_OBJECT,r.identity,null));keys.add(new CanvasChangeSubscriptions.Key(HolderType.WORLD,null,null));if(!e.players().mode().equals("none"))keys.add(new CanvasChangeSubscriptions.Key(HolderType.PLAYER,null,null));}
            else for(var ref:w.references()){HolderType type=switch(ref.source()){case BLOCK->HolderType.REALITY_OBJECT;case WORLD->HolderType.WORLD;case PLAYER->HolderType.PLAYER;default->throw new IllegalArgumentException("方块监听分区无效");};keys.add(new CanvasChangeSubscriptions.Key(type,type==HolderType.REALITY_OBJECT?r.identity:null,VariableId.parse(ref.key())));}
        }
        r.scripted=CanvasPhysicalScripts.scripted(definition);LOADED.put(block,r);if(r.budgets.hasDisplays())DISPLAY_SOURCES.add(block);INDEX.put(r,keys);ExternalRuleService.refreshChangeListener();
    }
    public static void tick(BlueprintBlockEntity block){
        if(block.getLevel()==null||block.getLevel().isClientSide())return;
        try{observe(block);}catch(RuntimeException error){ExternalRuleService.failChangeRuntime(error);return;}
        var existing=LOADED.get(block);if(existing==null||!existing.scripted){tickBody(block);return;}
        BlueprintObjectScripts.action(block,block.getLevel().getServer(),()->{tickBody(block);return false;});
    }
    private static void tickBody(BlueprintBlockEntity block){
        try{observe(block);block.expireModifiers(false);if(!ExternalRuleService.changeRuntimeAvailable())return;var r=LOADED.get(block);if(r==null)return;
            pollBudgets(r,false);syncBudgetViews(r);spatial(r);sustain(r);var ready=r.timers.ready();if(ready==null)return;var fired=new HashSet<UUID>();
            for(var invocation:prepareClock(r,ready)){for(var e:invocation.events())if(e.program().owner().equals(invocation.input().owner()))fired.add(e.program().id());execute(invocation.input(),invocation.events(),null,false,EventType.INTERVAL);}
            r.timers.observed(fired);
        }catch(RuntimeException error){ExternalRuleService.failChangeRuntime(error);}
    }
    public static boolean interact(BlueprintBlockEntity block,ServerPlayer actor){
        if(actor.level()!=block.getLevel()||!ExternalRuleService.changeRuntimeAvailable())return false;
        try{return BlueprintObjectScripts.action(block,block.getLevel().getServer(),()->{observe(block);var r=LOADED.get(block);if(r==null)return false;var events=r.definition.events().stream().filter(e->e.program().accepts(EventType.ON_INTERACT)).toList();return dispatch(r,events,actor,null,EventType.ON_INTERACT);});}
        catch(RuntimeException error){RealityMod.LOGGER.warn("方块互动未执行：{}",error.getMessage());return false;}
    }
    private static void spatial(Registration r){
        if(r.spatial.isEmpty()||!valid(r)||!r.ranges.begin(r.block.gameTime()))return;
        record Delivery(UUID participant,UUID target,EventType event){}
        var online=List.copyOf(r.block.getLevel().getServer().getPlayerList().getPlayers());
        var owners=new HashMap<UUID,UUID>();var snapshots=new HashMap<UUID,Input>();
        var inputs=new LinkedHashMap<Delivery,Input>();var ready=new LinkedHashMap<Delivery,List<CanvasBlockEvent>>();
        var sources=new HashMap<Delivery,Set<UUID>>();
        try{for(var entry:r.spatial){var e=entry.event();var source=entry.source();
            List<ServerPlayer> targets=e.players().mode().equals("none")?Collections.singletonList(null):online;
            for(var target:targets){if(target!=null&&target.isRemoved())continue;UUID key=target==null?null:target.getUUID();
                if(!owners.containsKey(key))owners.put(key,owner(r,null,target));
                var position=positionContext(r.block,target);boolean selected=e.players().region()==null||Boolean.TRUE.equals(e.players().region().contains(position));
                var actual=r.ranges.sampleEvent(e.program(),source.id(),key,owners.get(key),source.range().region().contains(position),selected);if(actual==null)continue;
                var p=e.program();boolean personal=p.combination()!=null&&p.combination().persistent();
                List<ServerPlayer> participants=personal&&p.spatialParticipantTarget()?Collections.singletonList(target):personal&&p.combination().requiresParticipant()?online:Collections.singletonList(null);
                var snapshot=snapshots.computeIfAbsent(key,k->capture(r,null,target));
                for(var participant:participants){
                    if(e.players().mode().equals("user")&&participant!=target)continue;
                    var delivery=new Delivery(participant==null?null:participant.getUUID(),key,actual);
                    inputs.putIfAbsent(delivery,new Input(r,null,target,snapshot.owner(),snapshot.context(),participant));
                    var batch=ready.computeIfAbsent(delivery,k->new ArrayList<>());if(!batch.contains(e))batch.add(e);sources.computeIfAbsent(delivery,k->new HashSet<>()).add(source.id());
                }
            }
        }
        // Capture everyone before any effects; a crossing is not a synthetic click.
        for(var entry:ready.entrySet()){var input=inputs.get(entry.getKey());execute(new Input(r,input.actor(),input.target(),input.owner(),CanvasEventSource.routed(input.context(),sources.get(entry.getKey())),input.participant()),entry.getValue(),null,false,entry.getKey().event());}
        }finally{r.ranges.finish();}
    }
    private static void sustain(Registration r){
        long now=r.block.gameTime();var state=r.sustained;if(!state.begin(now))return;
        try{for(var invocation:prepare(r,state.events,null,null)){var input=invocation.input();var target=input.target()==null?null:input.target().getUUID();
            if(state.scripted()){
                var bridge=RealityMod.getInstance().getHolderBridge();CanvasEffectEngine.Holders holders=com.reality.neoforge.creator.content.ContentApplicationEffects.holders(r.block.itemId(),s->s.domain()==VariableDomain.BLOCK?r.block:s.domain()==VariableDomain.WORLD?bridge.ofLevel(r.block.getLevel()):s.domain()==VariableDomain.PLAYER&&s.role()==StudioDataInput.Role.TARGET&&input.target()!=null?bridge.ofPlayer(input.target()):null);
                state.scripts.sample(r.block,UUID.fromString(r.identity),r.block.getLevel().getServer(),VariableDomain.BLOCK,state.active(invocation.events()),target,input.owner(),input.context(),()->new BlueprintBlockContext(r.block.getLevel(),r.block.getBlockPos(),r.block,null,input.target(),r.references),now,r.block.getLevel().getDayTime(),r.block::gameTime,()->r.block.getLevel().getDayTime(),
                    ()->LOADED.get(r.block)==r&&valid(r)&&Objects.equals(owner(r,null,input.target()),input.owner())&&(input.target()==null||r.block.getLevel().getServer().getPlayerList().getPlayer(target)==input.target())&&invocation.events().stream().allMatch(e->e.players().region()==null||inRange(r.block,input.target(),e.players().region())),holders,
                    effects->{try(var batch=VariableChangeJournal.batch()){ENGINE.apply(ENGINE.planEffectsForSubjects(effects,holders,RealityMod.getInstance().getPlayerStateManager().getVariableRegistry()::find));batch.commit();}},
                    error->{if(CanvasChangeQueue.uncertain(error))state.halt(invocation.events());if(r.block.gameTime()-r.warning>=100){r.warning=r.block.gameTime();RealityMod.LOGGER.warn("方块持续代码未续期：{}",error.getMessage());}});continue;
            }
            try{var effects=state.sample(invocation.events(),target,input.owner(),input.context(),now);
                for(var e:effects)if(e.nativeStatus()!=null&&com.reality.neoforge.holder.NativeStatusEffects.validate(e.nativeStatus()).value().isInstantenous())throw new IllegalArgumentException("瞬时药水不能作为持续状态续期");
                if(effects.isEmpty())continue;var mod=RealityMod.getInstance();CanvasEffectEngine.Holders holders=com.reality.neoforge.creator.content.ContentApplicationEffects.holders(r.block.itemId(),s->s.domain()==VariableDomain.BLOCK?r.block:s.domain()==VariableDomain.WORLD?mod.getHolderBridge().ofLevel(r.block.getLevel()):s.domain()==VariableDomain.PLAYER&&s.role()==StudioDataInput.Role.TARGET&&input.target()!=null?mod.getHolderBridge().ofPlayer(input.target()):null);
                var writes=ENGINE.planEffectsForSubjects(effects,r.budgets.holders(holders,input.actor(),input.target()),mod.getPlayerStateManager().getVariableRegistry()::find);try(var batch=VariableChangeJournal.batch()){ENGINE.apply(writes);batch.commit();}
            }catch(RuntimeException error){if(error.getSuppressed().length>0){state.halt(invocation.events());throw error;}state.retry(invocation.events(),target,now);if(now-r.warning>=100){r.warning=now;RealityMod.LOGGER.warn("方块 {} 持续状态未续期：{}",r.identity,error.getMessage());}}
        }}finally{state.finish();}
    }
    public static void append(List<VariableChangeJournal.Change> batch,Map<CanvasChangeQueue.Key,CanvasChangeQueue.Task> tasks){
        for(var r:INDEX.matching(batch))if(valid(r))dispatch(r,r.definition.events().stream().filter(e->e.program().changeWatch()!=null).toList(),null,new Pending(batch,tasks),EventType.VARIABLE_CHANGED);
    }
    /** Capture the original block before removal; caller runs the result only after native commit. */
    public static Runnable prepareBreak(BlueprintBlockEntity block,ServerPlayer actor){
        if(actor.level()!=block.getLevel()||!ExternalRuleService.changeRuntimeAvailable())return ()->{};
        observe(block);var r=LOADED.get(block);if(r==null)return ()->{};
        var invocations=prepare(r,r.definition.events().stream().filter(e->e.program().accepts(EventType.ON_BREAK_COMPLETE)).toList(),actor,null);
        return ()->{if(!block.isRemoved()&&block.getLevel().getBlockEntity(block.getBlockPos())==block)return;BlueprintObjectScripts.action(block,block.getLevel().getServer(),()->{acceptBudgets(r,invocations,EventType.ON_BREAK_COMPLETE,true);for(var invocation:invocations)execute(invocation.input(),invocation.events(),null,true,EventType.ON_BREAK_COMPLETE);return true;});};
    }
    private record Pending(List<VariableChangeJournal.Change> changes,Map<CanvasChangeQueue.Key,CanvasChangeQueue.Task> tasks){}
    private static String targetKey(Registration r,ServerPlayer target){return r.identity+":"+(target==null?"self":target.getStringUUID());}
    private static CanvasChangeQueue.Key key(Registration r,CanvasBlockEvent e,ServerPlayer target){return new CanvasChangeQueue.Key(e.program().id(),targetKey(r,target));}
    private static CanvasChangeQueue.Key key(Input input,CanvasBlockEvent e){return com.reality.neoforge.creator.trigger.BlueprintCausality.key(e.program(),targetKey(input.registration(),input.target()),input.participant()==null?null:input.participant().getUUID());}
    private static boolean dispatch(Registration r,List<CanvasBlockEvent> programs,ServerPlayer actor,Pending pending,EventType actual){
        boolean executed=false;
        var invocations=prepare(r,programs,actor,pending);
        if(pending!=null&&programs.stream().anyMatch(e->CanvasPhysicalScripts.scripted(e.program()))){
            var once=new java.util.concurrent.atomic.AtomicBoolean();var trace=ExternalRuleService.captureChanges();
            for(var call:invocations)for(var e:call.events()){var id=key(call.input(),e);pending.tasks().putIfAbsent(id,new CanvasChangeQueue.Task(id,()->{
                if(once.compareAndSet(false,true))try(var cause=ExternalRuleService.resumeChanges(trace)){
                    BlueprintObjectScripts.changes(r.block,r.block.getLevel().getServer(),()->{for(var next:invocations){var eligible=next.events().stream().filter(event->!ExternalRuleService.changeSuppressed(trace,key(next.input(),event))).toList();if(!eligible.isEmpty())execute(next.input(),eligible,eligible.getFirst(),false,actual);}});
                }return false;
            }));}return false;
        }
        if(pending==null)executed=acceptBudgets(r,invocations,actual,false);
        for(var invocation:invocations){var input=invocation.input();var accepted=invocation.events();
            if(pending==null)executed|=execute(input,accepted,null,false,actual);
            else for(var event:accepted){var key=key(input,event);pending.tasks().putIfAbsent(key,new CanvasChangeQueue.Task(key,()->execute(input,accepted,event,false,actual)));}
        }
        return executed;
    }
    private static List<Invocation> prepare(Registration r,List<CanvasBlockEvent> programs,ServerPlayer actor,Pending pending){
        if(pending!=null)return prepareClock(r,programs,pending);
        if(programs.isEmpty()||!valid(r))return List.of();
        var inputs=new LinkedHashMap<String,Input>();var selected=new LinkedHashMap<String,List<CanvasBlockEvent>>();
        for(var event:programs){
            if(!event.program().acceptsActionTime(r.block.getLevel().getGameTime()))continue;
            if(event.program().reactiveWindow()&&!event.program().acceptsTime(r.block.getLevel().getDayTime()))continue;
            List<ServerPlayer> players=switch(event.players().mode()){case "user"->actor==null?List.of():List.of(actor);case "range"->List.copyOf(r.block.getLevel().getServer().getPlayerList().getPlayers());default->Collections.singletonList(null);};
            for(var target:players){
                if(target!=null&&target.isRemoved())continue;
                if(pending!=null&&ExternalRuleService.changeSuppressed(key(r,event,target)))continue;
                if(pending!=null&&!pending.changes().stream().anyMatch(c->event.program().changeWatch().matches(c.key().type(),c.key().variable())&&(c.key().type()==HolderType.WORLD||c.key().type()==HolderType.REALITY_OBJECT&&c.key().holder().equals(r.identity)||c.key().type()==HolderType.PLAYER&&target!=null&&c.key().holder().equals(target.getStringUUID()))))continue;
                // Cheap position gate first: outside players never allocate variable snapshots.
                if(event.players().region()!=null&&!inRange(r.block,target,event.players().region()))continue;
                String id=targetKey(r,target);var input=inputs.computeIfAbsent(id,k->capture(r,actor,target));
                selected.computeIfAbsent(id,k->new ArrayList<>()).add(event);
            }
        }
        return selected.entrySet().stream().map(e->new Invocation(inputs.get(e.getKey()),List.copyOf(e.getValue()))).toList();
    }
    private static Input capture(Registration r,ServerPlayer actor,ServerPlayer target){
        var block=r.block;var level=block.getLevel();
        StudioDataInput.Context context=r.budgets.freeze(new BlueprintBlockContext(level,block.getBlockPos(),block,actor,target,r.references),r.references,actor,target);
        // Appearance chooses the same form the recipient sees, but never supplies an actor.
        captures++;return new Input(r,actor,target,owner(r,actor,target),context);
    }
    /** Neutral clock input is collected independently for each participant. Reusing a
     * recipient snapshot does not make that recipient the participant or an event actor. */
    private static List<Invocation> prepareClock(Registration r,List<CanvasBlockEvent> programs){
        return prepareClock(r,programs,null);
    }
    private static List<Invocation> prepareClock(Registration r,List<CanvasBlockEvent> programs,Pending changed){
        if(programs.isEmpty()||!valid(r))return List.of();
        record Audience(UUID participant,UUID target){}
        var online=List.copyOf(r.block.getLevel().getServer().getPlayerList().getPlayers());
        var captures=new HashMap<UUID,Input>();var inputs=new LinkedHashMap<Audience,Input>();var selected=new LinkedHashMap<Audience,List<CanvasBlockEvent>>();
        var sources=new HashMap<Audience,Set<UUID>>();
        for(var event:programs){
            if(changed!=null&&!event.program().acceptsTime(r.block.getLevel().getDayTime()))continue;
            var combo=event.program().combination();boolean targetOnly=combo!=null&&!combo.requiresParticipant()&&event.program().spatialParticipantTarget();
            boolean personal=combo!=null&&combo.persistent()&&(combo.requiresParticipant()||targetOnly);
            List<ServerPlayer> participants=personal?online:Collections.singletonList(null);
            for(var participant:participants){
                if(participant!=null&&participant.isRemoved())continue;
                List<ServerPlayer> targets=switch(event.players().mode()){case "user"->participant==null?List.of():List.of(participant);case "range"->online;default->Collections.singletonList(null);};
                for(var target:targets){
                    if(targetOnly&&participant!=target)continue;
                    if(target!=null&&target.isRemoved()||event.players().region()!=null&&!inRange(r.block,target,event.players().region()))continue;
                    var targetId=target==null?null:target.getUUID();var key=new Audience(participant==null?null:participant.getUUID(),targetId);
                    var matches=changed==null?r.timers.dueSources():event.program().changeSources(watch->changed.changes().stream().anyMatch(c->watch.matches(c.key().type(),c.key().variable())&&(c.key().type()==HolderType.WORLD||c.key().type()==HolderType.REALITY_OBJECT&&c.key().holder().equals(r.identity)||c.key().type()==HolderType.PLAYER&&targetId!=null&&c.key().holder().equals(targetId.toString()))));
                    if(changed!=null&&(matches.isEmpty()||ExternalRuleService.changeSuppressed(com.reality.neoforge.creator.trigger.BlueprintCausality.key(event.program(),targetKey(r,target),key.participant()))))continue;
                    sources.computeIfAbsent(key,k->new HashSet<>()).addAll(matches);
                    var snapshot=captures.computeIfAbsent(targetId,k->capture(r,null,target));
                    if(changed==null&&r.timers.conditional.contains(event.program().id())&&(!r.timers.conditional.sample(event.program().id(),key.participant(),targetId,snapshot.owner(),snapshot.context())||!event.program().acceptsTime(r.block.getLevel().getDayTime())))continue;
                    inputs.putIfAbsent(key,new Input(r,null,target,snapshot.owner(),snapshot.context(),participant));
                    selected.computeIfAbsent(key,k->new ArrayList<>()).add(event);
                }
            }
        }
        return selected.entrySet().stream().map(e->{var i=inputs.get(e.getKey());return new Invocation(new Input(r,i.actor(),i.target(),i.owner(),CanvasEventSource.routed(i.context(),sources.get(e.getKey())),i.participant()),List.copyOf(e.getValue()));}).toList();
    }
    private static UUID owner(Registration r,ServerPlayer actor,ServerPlayer target){var viewer=target==null?actor:target;return viewer==null&&r.visualRefs.stream().anyMatch(ref->ref.source()==VariableDomain.PLAYER)?null:com.reality.neoforge.creator.editor.CreatorWorkbenchService.resolveBlock(r.block.getLevel().getServer(),r.definition,r.block.context(viewer,r.definition)).stateId();}
    private static boolean execute(Input input,List<CanvasBlockEvent> accepted,CanvasBlockEvent current,boolean removed,EventType actual){
        var r=input.registration();String token=actual+":"+r.block.gameTime()+":"+(input.participant()==null?null:input.participant().getUUID());
        if(accepted.stream().anyMatch(e->CanvasPhysicalScripts.scripted(e.program()))&&!BlueprintObjectScripts.executing(r.block)){
            var trace=ExternalRuleService.captureChanges();
            return BlueprintObjectScripts.submit(r.block,r.block.getLevel().getServer(),()->{
                var remaining=current==null?accepted:accepted.stream().filter(e->!ExternalRuleService.changeSuppressed(trace,key(input,e))).toList();
                if(remaining.isEmpty())return false;
                var fresh=r.budgets.freeze(new BlueprintBlockContext(r.block.getLevel(),r.block.getBlockPos(),removed?null:r.block,input.actor(),input.target(),r.references),r.references,input.actor(),input.target());
                if(removed)fresh=BlueprintObjectScripts.terminalInput(fresh,input.context(),VariableDomain.BLOCK);
                var next=new Input(r,input.actor(),input.target(),input.owner(),BlueprintObjectScripts.routed(fresh,input.context(),remaining.stream().map(CanvasBlockEvent::program).toList()),input.participant());
                return executeNow(next,remaining,current,removed,actual,token);
            });
        }
        return executeNow(input,accepted,current,removed,actual,token);
    }
    private static boolean executeNow(Input input,List<CanvasBlockEvent> accepted,CanvasBlockEvent current,boolean removed,EventType actual,String token){
        accepted=accepted.stream().filter(e->e.budget()==null||input.registration().budgets.sequential(e.program())).toList();
        var r=input.registration();if(!removed&&!valid(r)||input.target()!=null&&(input.target().isRemoved()||input.target().level().getServer()!=r.block.getLevel().getServer()))return false;
        // Spatial sampling has already advanced its baseline. An event outside the clock
        // window is discarded now, never replayed as a crossing when the window opens.
        // Changes were gated at capture, before entering the original causal queue.
        if(current==null){long dayTime=r.block.getLevel().getDayTime();accepted=accepted.stream().filter(e->e.program().acceptsTime(dayTime)).toList();}
        try{var effects=new ArrayList<CanvasEventProgram.Effect>();var random=new com.reality.core.creator.graph.CanvasRandomContext.Batch();var plans=new LinkedHashMap<CanvasEventProgram,CanvasEventProgram.Evaluation>();var contexts=new HashMap<CanvasEventProgram,StudioDataInput.Context>();var completed=new ArrayList<CanvasChangeQueue.Key>();var waiting=new ArrayList<CanvasDeferredStore.Task>();boolean acceptedDelay=false;UUID pulse=null;
            UUID participant=input.participant()==null?null:input.participant().getUUID();
            var funding=BlueprintObjectScripts.funding(token,()->r.budgets.sequenceInput(token));
            var progress=BlueprintBlockCombinations.prepare(r.block,accepted,r.signatures,input.owner(),participant,input.target()==null?null:input.target().getUUID(),input.actor()==null?null:input.actor().getUUID(),actual,input.context(),r.budgets,funding);
            try(var causal=progress.causality.enter()){
            var post=funding.after(input.context(),VariableDomain.BLOCK,input.actor()==null?null:input.actor().getUUID(),input.target()==null?null:input.target().getUUID());
            for(var e:accepted){var key=key(input,e);if(!e.program().owner().equals(input.owner())||!progress.allows(e.program())||current!=null&&e!=current&&ExternalRuleService.changeVisited(key))continue;
                if(e.program().delay()!=null){Integer priority=progress.funded.contains(e.program().id())?progress.priorities.get(e.program().id()):e.program().triggerPriority(input.context());var target=input.target()==null?null:input.target().getUUID();
                    acceptedDelay|=priority!=null;
                    if(priority!=null&&!BlueprintDeferredRuntime.waitingBlock(r.block,e.program().id(),target,participant)){if(pulse==null)pulse=UUID.randomUUID();long now=r.block.getLevel().getServer().overworld().getGameTime();waiting.add(new CanvasDeferredStore.Task(UUID.randomUUID(),r.block.itemId(),e.program().id(),UUID.fromString(r.identity),input.actor()==null?null:input.actor().getUUID(),r.block.getLevel().dimension().location().toString(),now,Math.addExact(now,e.program().delay().timer().duration()),priority,BlueprintBlockCombinations.delaySignature(e,r.definition),removed,input.context().position("self"),"PENDING","",new CanvasDeferredStore.BlockSource(r.definition.id(),target,r.block.getBlockPos().asLong())).withPulse(pulse).withParticipant(participant).withItemReference(BlueprintItemOverrides.reference(r.block.source())).withRangeInside(e.program().acceptedRangeInside(input.context())));completed.add(key);}
                    continue;
                }
                var priority=progress.priorities.get(e.program().id());var evaluation=priority==null?e.program().evaluatePlan(random.wrap(input.context())):e.program().evaluatePlanFromTrigger(random.wrap(post),priority);plans.put(e.program(),evaluation);contexts.put(e.program(),priority==null?input.context():post);if(!evaluation.effects().isEmpty()||!evaluation.scripts().isEmpty()){effects.addAll(evaluation.effects());completed.add(key);}}
            boolean scripted=plans.values().stream().anyMatch(p->!p.scripts().isEmpty());
            if(!scripted&&effects.isEmpty()&&waiting.isEmpty()&&funding.isEmpty()){progress.causality.commit(()->{if(!removed)progress.commit(r.block);});return current==null&&(progress.accepted||acceptedDelay);}
            if(removed&&effects.removeIf(e->e.target()==VariableDomain.BLOCK))RealityMod.LOGGER.info("方块 {} 已实际挖除，跳过不存在方块的自身输出；玩家与世界输出继续执行",r.identity);
            if(!scripted&&effects.isEmpty()&&waiting.isEmpty()&&funding.isEmpty())return false;
            var mod=RealityMod.getInstance();CanvasEffectEngine.Holders holders=com.reality.neoforge.creator.content.ContentApplicationEffects.holders(r.block.itemId(),s->{if(s.domain()==VariableDomain.BLOCK)return removed?null:r.block;if(s.domain()==VariableDomain.WORLD)return mod.getHolderBridge().ofLevel(r.block.getLevel());if(s.domain()!=VariableDomain.PLAYER||s.role()==StudioDataInput.Role.OBSERVER)return null;var p=s.role()==StudioDataInput.Role.TARGET?input.target():input.actor();return p==null?null:mod.getHolderBridge().ofPlayer(p);});
            var targets=r.budgets.holders(holders,input.actor(),input.target());
            var delayed=waiting.isEmpty()?null:BlueprintDeferredRuntime.prepareBlock(waiting);
            var trace=ExternalRuleService.captureChanges();
            java.util.function.Consumer<List<CanvasEventProgram.Effect>> settle=resolved->{try(var cause=ExternalRuleService.resumeChanges(trace)){progress.causality.commit(current!=null?completed:List.of(),()->{
            var writes=funding.writes(resolved,targets,VariableDomain.BLOCK,input.actor()==null?null:input.actor().getUUID(),input.target()==null?null:input.target().getUUID(),mod.getPlayerStateManager().getVariableRegistry()::find);
            try(var batch=VariableChangeJournal.batch()){
                ENGINE.apply(writes);
                try{if(delayed!=null)delayed.commit();if(!removed)progress.commit(r.block);}catch(RuntimeException error){try{if(delayed!=null)delayed.rollback();}catch(RuntimeException rollback){error.addSuppressed(rollback);}try{ENGINE.restore(writes);}catch(RuntimeException rollback){error.addSuppressed(rollback);}throw error;}
                batch.commit();
            }
            });}};
            if(scripted){
                var server=r.block.getLevel().getServer();
                java.util.function.BooleanSupplier guard=()->ExternalRuleService.changeRuntimeAvailable()&&(removed?r.block.definition().orElse(null)==r.definition:LOADED.get(r.block)==r&&valid(r)&&Objects.equals(owner(r,input.actor(),input.target()),input.owner()))
                    &&(input.actor()==null||server.getPlayerList().getPlayer(input.actor().getUUID())==input.actor())&&(input.target()==null||server.getPlayerList().getPlayer(input.target().getUUID())==input.target())&&progress.current(r.block)&&(delayed==null||delayed.current());
                var lane=UUID.nameUUIDFromBytes((participant+":"+(input.target()==null?null:input.target().getUUID())).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                var outputs=plans.entrySet().stream().map(entry->{var p=entry.getKey();var plan=entry.getValue();if(removed)plan=new CanvasEventProgram.Evaluation(plan.effects().stream().filter(e->e.target()!=VariableDomain.BLOCK&&!e.timingValue()).toList(),plan.scripts());
                    return new ExternalJavaScriptRuntime.GraphOutput(UUID.fromString(r.identity),lane,VariableDomain.BLOCK,p,plan,contexts.get(p),()->{var fresh=r.budgets.freeze(new BlueprintBlockContext(r.block.getLevel(),r.block.getBlockPos(),removed?null:r.block,input.actor(),input.target(),r.references),r.references,input.actor(),input.target());if(removed)fresh=BlueprintObjectScripts.terminalInput(fresh,input.context(),VariableDomain.BLOCK);return progress.priorities.containsKey(p.id())?funding.after(fresh,VariableDomain.BLOCK,input.actor()==null?null:input.actor().getUUID(),input.target()==null?null:input.target().getUUID()):fresh;},targets,()->guard.getAsBoolean()&&p.acceptsTime(r.block.getLevel().getDayTime()),removed?Set.of(com.reality.common.script.javascript.JavaScriptRole.SELF):Set.of());}).toList();
                BlueprintObjectScripts.await(ExternalJavaScriptRuntime.executeGraph(outputs,guard,resolved->settle.accept(resolved.stream().flatMap(List::stream).toList())));return false;
            }
            settle.accept(effects);
            return current==null||completed.contains(key(input,current));
            }
        }catch(RuntimeException error){if(error.getSuppressed().length>0||BlueprintObjectScripts.executing(r.block))throw error;long now=r.block.gameTime();if(now-r.warning>=100){r.warning=now;RealityMod.LOGGER.warn("方块 {} 流程未执行：{}",r.identity,error.getMessage());}return false;}
    }
    public static OptionalDouble timerValue(BlueprintBlockEntity block,StudioDataInput.Subject subject,VariableId id,ServerPlayer actor,ServerPlayer target){var r=LOADED.get(block);return r==null?OptionalDouble.empty():r.budgets.read(subject,id,actor,target);}
    static BlueprintTimeBudgets loadedBudgets(BlueprintBlockEntity block){var r=LOADED.get(block);return r!=null&&valid(r)?r.budgets:null;}
    private static void syncBudgetViews(Registration r){
        if(!r.budgetView)return;
        var level=(net.minecraft.server.level.ServerLevel)r.block.getLevel();var players=level.getChunkSource().chunkMap.getPlayers(new net.minecraft.world.level.ChunkPos(r.block.getBlockPos()),false);r.viewNodes.keySet().retainAll(players);
        for(var player:players)syncBudgetView(r,player);
    }
    private static void syncBudgetView(Registration r,ServerPlayer player){
        if(!r.budgetView)return;long now=r.block.getLevel().getServer().overworld().getGameTime();var old=r.viewNodes.get(player);
        if(old!=null&&r.onlyBudgetView&&old.revision()==r.budgets.revision()&&now<old.nextTick())return;
        UUID selected=owner(r,null,player);r.viewNodes.put(player,new BudgetView(selected,r.budgets.revision(),r.onlyBudgetView?r.budgets.nextVisualChange(r.visualRefs,player):now));
        if(old!=null&&Objects.equals(old.selected(),selected))return;
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,new com.reality.neoforge.network.creator.BlockBudgetViewPayload(r.block.getLevel().dimension().location().toString(),r.block.getBlockPos().asLong(),UUID.fromString(r.identity),r.definition.id(),selected));
    }
    @net.neoforged.bus.api.SubscribeEvent public static void chunkSent(net.neoforged.neoforge.event.level.ChunkWatchEvent.Sent event){
        // Sent (not Watch) runs after the client receives the chunk. Force a fresh selection
        // even if an unload/reload happened between two block ticks.
        for(var block:event.getChunk().getBlockEntities().values())if(block instanceof BlueprintBlockEntity blueprint)try{
            observe(blueprint);var r=LOADED.get(blueprint);if(r!=null){r.viewNodes.remove(event.getPlayer());syncBudgetView(r,event.getPlayer());}
        }catch(RuntimeException error){RealityMod.LOGGER.warn("方块计时外观同步失败，原数据保留",error);}
    }
    private static boolean acceptBudgets(Registration r,List<Invocation> invocations,EventType actual,boolean removed){
        var audiences=new LinkedHashMap<CanvasBlockEvent,List<CanvasTimeBudgetRuntime.Audience>>();UUID actor=null;
        for(var call:invocations){var input=call.input();actor=input.actor()==null?null:input.actor().getUUID();
            for(var e:call.events())if(e.budget()!=null&&!r.budgets.sequential(e.program())&&e.program().owner().equals(input.owner())&&e.program().acceptsTime(r.block.getLevel().getDayTime())){
                if(e.program().delay()!=null&&BlueprintDeferredRuntime.waitingBlockBudget(r.block,e.program().id(),actor))continue;
                Integer priority=e.program().triggerPriority(input.context());if(priority!=null)audiences.computeIfAbsent(e,k->new ArrayList<>()).add(new CanvasTimeBudgetRuntime.Audience(input.target()==null?null:input.target().getUUID(),priority));
            }
        }
        boolean accepted=false;String token=UUID.randomUUID().toString();long now=r.block.getLevel().getServer().overworld().getGameTime();
        for(var entry:audiences.entrySet())accepted|=r.budgets.runtime(entry.getKey().program().id()).accept(actor,actor,entry.getValue(),actual,now,token);
        pollBudgets(r,removed);return accepted;
    }
    private static void pollBudgets(Registration r,boolean removed){
        var server=r.block.getLevel().getServer();var mod=RealityMod.getInstance();
        for(var due:r.budgets.ready()){
            var ticket=due.ticket();ServerPlayer actor=ticket.actor()==null?null:server.getPlayerList().getPlayer(ticket.actor());
            if(ticket.actor()!=null&&actor==null||ticket.audience().stream().anyMatch(a->a.target()!=null&&server.getPlayerList().getPlayer(a.target())==null)){
                due.runtime().defer(ticket,ticket.now()+20);continue;
            }
            try(var batch=VariableChangeJournal.batch()){
                due.runtime().finish(ticket,()->{
                    if(due.entry().program().delay()!=null){enqueueBudgetDelay(r,due,removed);return;}
                    var applied=new ArrayList<List<CanvasEffectEngine.Write>>();
                    try{
                        // Read every recipient before any effect changes another recipient's conditions.
                        var frozen=new LinkedHashMap<CanvasTimeBudgetRuntime.Audience,List<CanvasEventProgram.Effect>>();
                        for(var audience:ticket.audience()){
                            var target=audience.target()==null?null:server.getPlayerList().getPlayer(audience.target());
                            var context=r.budgets.freeze(new BlueprintBlockContext(r.block.getLevel(),r.block.getBlockPos(),removed?null:r.block,actor,target,r.references),r.references,actor,target);
                            var effects=due.entry().program().evaluateFromTrigger(context,audience.priority());
                            frozen.put(audience,removed?effects.stream().filter(e->e.target()!=VariableDomain.BLOCK&&!e.timingValue()).toList():effects);
                        }
                        for(var entry:frozen.entrySet()){
                            var target=entry.getKey().target()==null?null:server.getPlayerList().getPlayer(entry.getKey().target());
                            CanvasEffectEngine.Holders holders=com.reality.neoforge.creator.content.ContentApplicationEffects.holders(r.block.itemId(),s->s.domain()==VariableDomain.BLOCK?r.block:s.domain()==VariableDomain.WORLD?mod.getHolderBridge().ofLevel(r.block.getLevel()):s.domain()==VariableDomain.PLAYER&&s.role()!=StudioDataInput.Role.OBSERVER?(s.role()==StudioDataInput.Role.TARGET?target:actor)==null?null:mod.getHolderBridge().ofPlayer(s.role()==StudioDataInput.Role.TARGET?target:actor):null);
                            var writes=ENGINE.planEffectsForSubjects(entry.getValue(),r.budgets.holders(holders,actor,target),mod.getPlayerStateManager().getVariableRegistry()::find);
                            ENGINE.apply(writes);applied.add(writes);
                        }
                    }catch(RuntimeException error){Collections.reverse(applied);for(var writes:applied)try{ENGINE.restore(writes);}catch(RuntimeException rollback){error.addSuppressed(rollback);}throw error;}
                });batch.commit();
            }catch(RuntimeException error){due.runtime().defer(ticket,ticket.now()+20);if(error.getSuppressed().length>0)throw error;long now=r.block.gameTime();if(now-r.warning>=100){r.warning=now;RealityMod.LOGGER.warn("方块计时结算未执行：{}",error.getMessage());}}
        }
    }
    private static void enqueueBudgetDelay(Registration r,BlueprintTimeBudgets.Ready ready,boolean removed){
        var ticket=ready.ticket();var p=ready.entry().program();var event=r.definition.events().stream().filter(e->e.program().id().equals(p.id())).findFirst().orElseThrow();
        long now=ticket.now();var block=r.block;var waits=new ArrayList<CanvasDeferredStore.Task>();
        var origin=new CanvasRegion.Position(block.getBlockPos().getX()+.5,block.getBlockPos().getY()+.5,block.getBlockPos().getZ()+.5,block.getLevel().dimension().location().toString());
        for(var audience:ticket.audience()){
            UUID id=UUID.nameUUIDFromBytes((ticket.request()+":"+audience.target()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            waits.add(new CanvasDeferredStore.Task(id,block.itemId(),p.id(),UUID.fromString(r.identity),ticket.actor(),origin.dimension(),now,Math.addExact(now,p.delay().timer().duration()),audience.priority(),BlueprintBlockCombinations.delaySignature(event,r.definition),removed,origin,"PENDING","",new CanvasDeferredStore.BlockSource(r.definition.id(),audience.target(),block.getBlockPos().asLong())).withPulse(ticket.request()).withParticipant(ticket.participant()).withItemReference(BlueprintItemOverrides.reference(block.source())));
        }
        BlueprintDeferredRuntime.prepareBlock(waits).commitOrRollback();
    }
    private static boolean inRange(BlueprintBlockEntity block,ServerPlayer target,CanvasRegion region){
        if(target==null)return false;
        return Boolean.TRUE.equals(region.contains(positionContext(block,target)));
    }
    private static StudioDataInput.Context positionContext(BlueprintBlockEntity block,ServerPlayer target){
        return new StudioDataInput.Context(){
            public CanvasRegion.Position position(String subject){if(subject.equals("target")&&target!=null)return new CanvasRegion.Position(target.getX(),target.getY(),target.getZ(),target.level().dimension().location().toString());if(subject.equals("self"))return new CanvasRegion.Position(block.getBlockPos().getX()+.5,block.getBlockPos().getY()+.5,block.getBlockPos().getZ()+.5,block.getLevel().dimension().location().toString());return null;}
            public boolean available(VariableDomain d){return false;}public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.empty();}public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}
        };
    }
    private BlueprintBlockRuntime(){}
}
