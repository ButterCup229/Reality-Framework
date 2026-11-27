package com.reality.neoforge.creator.rule;

import com.reality.common.creator.effect.CanvasEffectBatch;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.rule.ExternalRuleClockStore;
import com.reality.common.creator.rule.ExternalRuleEffects;
import com.reality.common.creator.rule.ExternalRuleFlowPlanner;
import com.reality.common.creator.rule.ExternalRuleProgressStore;
import com.reality.common.creator.script.CanvasScriptSustainedState;
import com.reality.common.creator.trigger.CanvasBudgetTarget;
import com.reality.common.creator.trigger.CanvasBudgetWakeSchedule;
import com.reality.common.creator.trigger.CanvasChangeOrigins;
import com.reality.common.creator.trigger.CanvasChangeProgress;
import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner;
import com.reality.common.creator.trigger.CanvasSustainedState;
import com.reality.common.creator.trigger.CanvasTimeBudgetRuntime;
import com.reality.common.creator.trigger.CanvasTimeBudgetStore;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.rule.ExternalRuleFlow;
import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import com.reality.core.creator.trigger.CanvasBudgetSources;
import com.reality.core.creator.trigger.CanvasConditionGates;
import com.reality.core.creator.trigger.CanvasConditionalInterval;
import com.reality.core.creator.trigger.CanvasConditionalClocks;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasRangeTransition;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.neoforge.creator.player.PlayerIdentityLocks;
import com.reality.neoforge.creator.script.ExternalJavaScriptRuntime;

import com.reality.core.event.EventType;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BiConsumer;

/** Real-event dispatch for one published multi-entry rule. No per-tick disk scans or
 * fake item holders; only online players, due clocks and active waits are visited. */
final class ExternalRuleFlowRuntime {
    private static final UUID WORLD=new UUID(0,0);
    private record Flow(ExternalRule rule,List<StudioDataInput> references,List<CanvasEventSource> sources,Map<UUID,String> dimensions,
                        Map<UUID,CanvasBudgetSources.Entry> bindings,Map<UUID,CanvasTimeBudgetRuntime> budgets,List<ExternalRuleFlow.Route> sustained,Map<UUID,CanvasConditionGates> gates,List<StudioDataInput> liveReferences,Map<UUID,CanvasConditionalClocks.Plan> conditionalIntervals){}
    private record Key(UUID rule,UUID player){UUID id(){return UUID.nameUUIDFromBytes(("global-flow:"+rule+":"+player).getBytes(StandardCharsets.UTF_8));}}
    private record RangeKey(Key key,UUID source){}
    private record WaitBatch(UUID rule,String token,UUID individual){}
    private record Prepared(ServerPlayer player,CanvasSequenceBudgetPlanner funding,ExternalRuleFlowPlanner.Plan plan,Set<UUID> sources){}
    private final MinecraftServer server;
    private final ExternalRuleProgressStore progress;
    private final CanvasTimeBudgetStore storage;
    private final CanvasChangeQueue causality;
    private final ExternalRuleClockStore clocks;
    private final BiConsumer<ExternalRule,Exception> warning;
    private final CanvasEffectEngine engine=new CanvasEffectEngine();
    private Map<UUID,Flow> active=Map.of();
    private List<Flow> scheduled=List.of();
    private List<Flow> sustainedFlows=List.of();
    private final CanvasBudgetWakeSchedule<Key> wakes=new CanvasBudgetWakeSchedule<>();
    private final Map<Key,List<ExternalRuleProgressStore.Entry>> waiting=new HashMap<>();
    private record Cancellation(long generation,ExternalRuleProgressStore.FlowChange change){}
    private final Map<Key,Cancellation> cancellations=new HashMap<>();
    private final Set<Key> cancellationWarnings=new HashSet<>();
    private final Map<RangeKey,CanvasRangeTransition.State> ranges=new HashMap<>();
    private final Map<RangeKey,CanvasConditionGates.Snapshot> gates=new HashMap<>();
    private final Map<RangeKey,CanvasConditionalInterval.State> conditionalClocks=new HashMap<>();
    private final Map<RangeKey,Set<Integer>> closedGates=new HashMap<>();
    private final Map<Key,Long> gateEpochs=new HashMap<>();
    private final Set<UUID> loaded=new HashSet<>();
    private final Set<Key> executing=new HashSet<>();
    private final Map<String,Boolean> inputs=new LinkedHashMap<>();private long inputTick=Long.MIN_VALUE;
    private final String session=UUID.randomUUID().toString();
    private record Renewal(long generation,CanvasSustainedState state){}
    private final Map<RangeKey,Renewal> sustained=new HashMap<>();
    private record ScriptRenewal(long generation,CanvasScriptSustainedState state){}
    private record SustainedProposal(RangeKey key,CanvasScriptSustainedState state,CanvasScriptSustainedState.Proposal proposal){}
    private final Map<RangeKey,ScriptRenewal> scriptSustained=new HashMap<>();
    private final Set<UUID> sustainedExecuting=new HashSet<>();
    private final Map<UUID,Long> halted=new HashMap<>();private long lastClockCheckpoint;

    ExternalRuleFlowRuntime(MinecraftServer server,ExternalRuleProgressStore progress,CanvasTimeBudgetStore storage,CanvasChangeQueue causality,ExternalRuleClockStore clocks,BiConsumer<ExternalRule,Exception> warning){this.server=server;this.progress=progress;this.storage=storage;this.causality=causality;this.clocks=clocks;this.warning=warning;}
    void checkpoint()throws IOException{
        // The stop checkpoint runs on the server thread, outside synchronous commits.
        // Async jobs may still be marked executing; their epoch is already invalidated.
        try{for(var key:closedGates.keySet().stream().map(RangeKey::key).distinct().toList()){var flow=active.get(key.rule());if(flow!=null)flushGates(flow,key.player(),server.overworld().getGameTime());}}
        catch(RuntimeException error){throw new IOException("条件取消记录未能保存，保留原执行标记",error);}
        clocks.checkpoint();
    }
    void refresh(Map<UUID,ExternalRule> rules,long now){
        var previous=active;
        var next=new LinkedHashMap<UUID,Flow>();
        try{clocks.retain(rules);}catch(IOException error){throw new UncheckedIOException(error);}
        for(var rule:rules.values())if(rule.enabled()&&rule.flow()!=null)try{
            var old=active.get(rule.id());if(old!=null&&old.rule().equals(rule)){next.put(rule.id(),old);continue;}
            clocks.register(rule,now);
            var bindings=CanvasBudgetSources.entries(rule.flow().programs(),rule.flow().budgets());var budgets=new LinkedHashMap<UUID,CanvasTimeBudgetRuntime>();
            if(!bindings.isEmpty()&&storage==null)throw new IllegalStateException("全局流程的计时存储未就绪，未执行");
            String generation="flow:"+rule.id()+":"+rule.generation();
            for(var entry:bindings.entrySet()){
                var p=entry.getValue().program();var actions=p.combination()==null?new CanvasEventCombination("any",List.of(p.event()),0):p.combination();
                budgets.put(entry.getKey(),new CanvasTimeBudgetRuntime(entry.getKey(),generation,entry.getValue().binding().value(),actions,now,storage.find(entry.getKey(),generation),snapshot->{
                    var current=active.get(rule.id());if(current==null||current.rule().generation()!=rule.generation())throw new IllegalStateException("规则已替换，未提交旧代计时数值");
                    try{storage.save(snapshot);}catch(IOException error){throw new UncheckedIOException(error);}
                }));
            }
            var refs=new LinkedHashSet<StudioDataInput>();var sources=new LinkedHashSet<CanvasEventSource>();var dimensions=new HashMap<UUID,String>();
            rule.flow().programs().forEach(p->{refs.addAll(p.references());sources.addAll(p.eventSources());});
            for(var route:rule.flow().routes()){
                var p=route.program();if(p.sequence()==null)for(var source:p.eventSources())dimensions.put(source.id(),route.dimensions().getFirst());
                else for(int i=0;i<p.sequence().stages().size();i++){var source=p.sequence().stages().get(i).source();if(source!=null)dimensions.put(source.id(),route.dimensions().get(i));}
            }
            var plans=new LinkedHashMap<UUID,CanvasConditionGates>();var live=new LinkedHashSet<StudioDataInput>();
            for(var p:rule.flow().programs()){var plan=new CanvasConditionGates(p);if(plan.active()&&p.event()!=EventType.CONDITION_SUSTAINED)plans.put(p.id(),plan);live.addAll(plans.containsKey(p.id())?plan.liveReferences():p.references());}
            var intervals=new HashMap<UUID,CanvasConditionalClocks.Plan>();for(var p:rule.flow().programs()){var conditional=CanvasConditionalClocks.plan(p);if(conditional!=null)intervals.put(p.id(),conditional);}
            next.put(rule.id(),new Flow(rule,List.copyOf(refs),List.copyOf(sources),Map.copyOf(dimensions),bindings,Map.copyOf(budgets),rule.flow().routes().stream().filter(r->r.program().event()==EventType.CONDITION_SUSTAINED).toList(),Map.copyOf(plans),List.copyOf(live),Map.copyOf(intervals)));
        }catch(IOException|RuntimeException error){warning.accept(rule,error);}
        active=Collections.unmodifiableMap(next);
        for(var flow:List.copyOf(active.values()))try{flow.budgets().values().forEach(CanvasTimeBudgetRuntime::checkpoint);}
        catch(RuntimeException error){next.remove(flow.rule().id());warning.accept(flow.rule(),error);}
        active=Map.copyOf(next);scheduled=active.values().stream().filter(f->f.sources().stream().anyMatch(s->s.clock()!=null||s.range()!=null)||f.rule().listenedEvents().contains("day")).toList();
        sustainedFlows=active.values().stream().filter(f->!f.sustained().isEmpty()).toList();
        sustained.entrySet().removeIf(e->{var f=active.get(e.getKey().key().rule());return f==null||f.rule().generation()!=e.getValue().generation();});
        scriptSustained.entrySet().removeIf(e->{var f=active.get(e.getKey().key().rule());return f==null||f.rule().generation()!=e.getValue().generation();});
        halted.entrySet().removeIf(e->{var f=active.get(e.getKey());return f==null||f.rule().generation()!=e.getValue();});
        cancellations.entrySet().removeIf(e->!active.containsKey(e.getKey().rule())||active.get(e.getKey().rule()).rule().generation()!=e.getValue().generation());cancellationWarnings.retainAll(cancellations.keySet());
        gates.keySet().removeIf(k->!Objects.equals(previous.get(k.key().rule()),active.get(k.key().rule()))||!active.containsKey(k.key().rule()));
        closedGates.keySet().removeIf(k->!Objects.equals(previous.get(k.key().rule()),active.get(k.key().rule()))||!active.containsKey(k.key().rule()));
        gateEpochs.keySet().removeIf(k->!Objects.equals(previous.get(k.rule()),active.get(k.rule()))||!active.containsKey(k.rule()));
        conditionalClocks.keySet().removeIf(k->!Objects.equals(previous.get(k.key().rule()),active.get(k.key().rule()))||!active.containsKey(k.key().rule()));
        ranges.clear();waiting.clear();wakes.clear();loaded.clear();inputs.clear();
        sync(WORLD,now);for(var player:server.getPlayerList().getPlayers())sync(player.getUUID(),now);
    }
    private void sync(UUID player,long now){
        loaded.add(player);
        for(var flow:active.values())if(flow.rule().scope().equals("world")==player.equals(WORLD))try{var actor=player.equals(WORLD)?null:server.getPlayerList().getPlayer(player);sampleGates(flow,actor,null);flushGates(flow,player,now);schedule(flow,player,progress.flowEntries(flow.rule(),player),now);}catch(Exception error){warning.accept(flow.rule(),error);}
    }
    private void schedule(Flow flow,UUID player,List<ExternalRuleProgressStore.Entry> entries,long now){
        var key=new Key(flow.rule().id(),player);long wake=ExternalRuleFlowPlanner.nextWake(flow.rule(),entries,now);
        if(wake==Long.MAX_VALUE){waiting.remove(key);wakes.remove(key.id());return;}
        waiting.put(key,entries);wakes.schedule(key.id(),key,Math.max(now,wake));
    }
    void forget(UUID player){
        conditionalClocks.keySet().removeIf(k->k.key().player().equals(player));
        gates.keySet().removeIf(k->k.key().player().equals(player)); // Pending cancellation must survive logout until durably cleared.
        loaded.remove(player);ranges.keySet().removeIf(k->k.key().player().equals(player));
        sustained.keySet().removeIf(k->k.key().player().equals(player));
        scriptSustained.keySet().removeIf(k->k.key().player().equals(player));
        for(var key:List.copyOf(waiting.keySet()))if(key.player().equals(player)){waiting.remove(key);wakes.remove(key.id());}
    }
    boolean ready(ExternalRule rule){return active.containsKey(rule.id())&&active.get(rule.id()).rule().generation()==rule.generation()&&!Objects.equals(halted.get(rule.id()),rule.generation());}
    void accept(ExternalRule rule,ServerPlayer player,String event,String dimension,String token,long now){
        var flow=active.get(rule.id());if(flow==null||flow.rule().generation()!=rule.generation()||player==null)return;
        acceptMany(flow,List.of(player),ExternalRule.eventType(event),dimension,token,now,Map.of());
    }
    void worldEvent(ExternalRule rule,String event,String dimension,String token,long now){
        var flow=active.get(rule.id());if(flow==null||flow.rule().generation()!=rule.generation())return;
        var players=players(rule);
        if(rule.scope().equals("event"))for(var player:players)acceptMany(flow,Collections.singletonList(player),ExternalRule.eventType(event),dimension,token,now,Map.of());
        else if(!players.isEmpty())acceptMany(flow,players,ExternalRule.eventType(event),dimension,token,now,Map.of());
    }
    private List<ServerPlayer> players(ExternalRule rule){return rule.scope().equals("world")?Collections.singletonList(null):server.getPlayerList().getPlayers().stream().filter(p->PlayerIdentityLocks.matches(rule,p)).toList();}
    private boolean first(Flow flow,UUID player,String token,long now){
        if(inputTick!=now){inputs.clear();inputTick=now;}
        String key=flow.rule().id()+":"+player+":"+token;
        if(inputs.containsKey(key))return false;
        if(inputs.size()>=16384)throw new IllegalStateException("单 tick 全局输入超过安全容量，未重复执行");inputs.put(key,true);return true;
    }
    private void acceptMany(Flow flow,List<ServerPlayer> players,EventType event,String eventDimension,String token,long now,Map<UUID,Set<UUID>> sources){
        if(!ready(flow.rule()))return;
        var changes=new ArrayList<ExternalRuleProgressStore.FlowChange>();var keys=new ArrayList<Key>();
        var traces=new ArrayList<CanvasChangeOrigins.Trace>();var completed=new HashSet<CanvasChangeQueue.Key>();
        var prepared=new ArrayList<Prepared>();boolean pending=false;
        try{
            // One source's debit is reused across branches; distinct players remain distinct actual inputs.
            for(var player:players){
                if(!PlayerIdentityLocks.matches(flow.rule(),player))continue;
                UUID person=player==null?WORLD:player.getUUID();var key=new Key(flow.rule().id(),person);
                if(executing.contains(key)||cancellations.containsKey(key)||!first(flow,person,token,now))continue;
                ensureGates(flow,player);flushGates(flow,person,now);if(!anyGateOpen(flow,person))continue;executing.add(key);keys.add(key);
                var before=progress.flowEntries(flow.rule(),person);var context=context(flow,player,now,sources.get(person));
                var funding=new CanvasSequenceBudgetPlanner(now,flow.budgets()::get);
                var plan=ExternalRuleFlowPlanner.accept(flow.rule(),before,event,token,now,(player==null?server.overworld():player.level()).getDayTime(),eventDimension==null?(player==null?server.overworld():player.level()).dimension().location().toString():eventDimension,context,player==null?null:person,funding,causality,p->gateOpen(flow,person,p));
                if(plan.trace()!=null)traces.add(plan.trace());completed.addAll(plan.completed());
                changes.add(new ExternalRuleProgressStore.FlowChange(person,before,plan.entries()));
                prepared.add(new Prepared(player,funding,plan,sources.get(person)));
            }
            pending=settle(flow,prepared,changes,now,CanvasChangeProgress.merge(traces),completed,keys,()->{});
        }catch(Exception error){warning.accept(flow.rule(),error);}finally{if(!pending)executing.removeAll(keys);}
    }
    /** All ready paths and recipients share one proposal/commit boundary. Partial combo
     * progress contains no code call and retains its existing cheap synchronous path. */
    private boolean settle(Flow flow,List<Prepared> prepared,List<ExternalRuleProgressStore.FlowChange> changes,long now,
            CanvasChangeOrigins.Trace trace,Set<CanvasChangeQueue.Key> completed,List<Key> keys,Runnable after)throws IOException{
        var registry=RealityMod.getInstance().getPlayerStateManager().getVariableRegistry();
        if(prepared.stream().noneMatch(p->p.plan().scripted())){
            var batches=new ArrayList<List<CanvasEffectEngine.Write>>();for(var p:prepared){var target=holders(flow,p.player(),now);
                batches.add(p.funding()==null?engine.planEffectsForSubjects(p.plan().effects(),target,registry::find):p.funding().writes(p.plan().effects(),target,VariableDomain.WORLD,p.player()==null?null:p.player().getUUID(),null,registry::find));}
            commit(flow,changes,CanvasEffectBatch.merge(batches),now,trace,completed);after.run();return false;
        }
        var outputs=new ArrayList<ExternalJavaScriptRuntime.GraphOutput>();var slices=new ArrayList<int[]>();
        for(var p:prepared){int start=outputs.size();var player=p.player();UUID person=player==null?WORLD:player.getUUID();
            String dimension=(player==null?server.overworld():player.level()).dimension().location().toString();long gateEpoch=gateEpochs.getOrDefault(new Key(flow.rule().id(),person),0L);
            for(var out:p.plan().outputs())outputs.add(new ExternalJavaScriptRuntime.GraphOutput(flow.rule().id(),person,null,out.program(),out.evaluation(),out.context(),
                ()->{var fresh=context(flow,player,now,p.sources());return p.funding()==null?fresh:p.funding().after(fresh,VariableDomain.WORLD,player==null?null:person,null);},holders(flow,player,now),
                ()->ExternalRuleService.currentFlow(this,flow.rule())&&ready(flow.rule())&&!cancellations.containsKey(new Key(flow.rule().id(),person))&&gateEpoch==gateEpochs.getOrDefault(new Key(flow.rule().id(),person),0L)
                        &&(player==null||server.getPlayerList().getPlayer(person)==player&&!player.isRemoved()&&player.level().dimension().location().toString().equals(dimension))));
            slices.add(new int[]{start,outputs.size()});
        }
        var future=ExternalJavaScriptRuntime.executeGraph(outputs,()->ExternalRuleService.currentFlow(this,flow.rule())&&ready(flow.rule()),resolved->{
            var batches=new ArrayList<List<CanvasEffectEngine.Write>>();for(int i=0;i<prepared.size();i++){
                var p=prepared.get(i);var effects=new ArrayList<CanvasEventProgram.Effect>();for(int j=slices.get(i)[0];j<slices.get(i)[1];j++)effects.addAll(resolved.get(j));
                var target=holders(flow,p.player(),now);batches.add(p.funding()==null?engine.planEffectsForSubjects(effects,target,registry::find):p.funding().writes(effects,target,VariableDomain.WORLD,p.player()==null?null:p.player().getUUID(),null,registry::find));
            }
            try{commit(flow,changes,CanvasEffectBatch.merge(batches),now,trace,completed);after.run();}catch(IOException error){throw new UncheckedIOException(error);}
        });
        future.whenComplete((unused,error)->server.execute(()->{
            executing.removeAll(keys);if(error!=null){
                // A failed due code output is consumed as a failed wait, not silently
                // replayed by the next pulse or a server restart. Historical debits remain.
                if(ExternalRuleService.currentFlow(this,flow.rule()))try{
                    var abandoned=ExternalRuleFlowPlanner.failedWaits(changes);
                    if(!abandoned.isEmpty()){
                        var cancelled=abandoned.stream().map(c->cancellations.containsKey(new Key(flow.rule().id(),c.player()))?cancellations.get(new Key(flow.rule().id(),c.player())).change():c).toList();
                        progress.commitFlows(flow.rule(),cancelled,()->{},false);for(var c:cancelled){var key=new Key(flow.rule().id(),c.player());cancellations.remove(key);cancellationWarnings.remove(key);schedule(flow,c.player(),c.after(),server.overworld().getGameTime());}
                    }
                }catch(IOException|RuntimeException save){error.addSuppressed(save);halted.put(flow.rule().id(),flow.rule().generation());ExternalRuleService.haltFlow(flow.rule(),new IllegalStateException("失败代码等待的清理存储不确定",save));}
                warning.accept(flow.rule(),new IllegalStateException("代码输出未提交；此前成功扣款保留，失败等待不自动重放",error));
                if(CanvasChangeQueue.uncertain(error))ExternalRuleService.failChangeRuntime(new IllegalStateException(error));}
        }));return true;
    }
    private void commit(Flow flow,List<ExternalRuleProgressStore.FlowChange> changes,List<CanvasEffectEngine.Write> writes,long now,CanvasChangeOrigins.Trace trace,Set<CanvasChangeQueue.Key> completed)throws IOException{
        if(changes.isEmpty())return;
        // Pure repeated clocks need no file write. Accumulation/waits or effects with a
        // durable ledger use execution markers, and normal failures restore THIS input.
        var changed=changes.stream().filter(c->!c.before().equals(c.after())).toList();
        try(var causal=causality.enter(trace);var journal=VariableChangeJournal.batch()){
            causality.commit(completed,()->{if(changed.isEmpty())engine.apply(writes);else progress.commitFlows(flow.rule(),changed,()->engine.apply(writes),!writes.isEmpty());});
            journal.commit();
        }
        for(var c:changes)schedule(flow,c.player(),c.after(),now);
    }
    void tick(long now,boolean dayChanged){
        var online=new HashSet<UUID>();online.add(WORLD);
        for(var p:server.getPlayerList().getPlayers()){online.add(p.getUUID());if(!loaded.contains(p.getUUID()))sync(p.getUUID(),now);}
        for(var id:List.copyOf(loaded))if(!online.contains(id))forget(id);
        for(var key:closedGates.keySet().stream().map(RangeKey::key).distinct().toList()){var flow=active.get(key.rule());if(flow!=null&&!executing.contains(key))try{flushGates(flow,key.player(),now);}catch(Exception error){halted.put(flow.rule().id(),flow.rule().generation());warning.accept(flow.rule(),error);}}
        gateEpochs.keySet().removeIf(k->!online.contains(k.player())&&!executing.contains(k)&&closedGates.keySet().stream().noneMatch(g->g.key().equals(k)));
        sustain(now);
        if(now-lastClockCheckpoint>=200){lastClockCheckpoint=now;try{clocks.checkpoint();}catch(IOException error){RealityMod.LOGGER.error("Global unbounded timer checkpoint failed; original file retained",error);}}
        // Range cancellation is an active-wait sample, never starved behind output batches.
        var due=wakes.poll(now,Math.max(1,waiting.size()));
        var batches=new LinkedHashMap<WaitBatch,LinkedHashSet<Key>>();
        for(var key:due){
            finish(List.of(key),now,null,true);var flow=active.get(key.rule());if(flow==null||cancellations.containsKey(key))continue;
            for(var entry:waiting.getOrDefault(key,List.of()))if(entry.pending()!=null&&entry.pending().stage()==null&&entry.pending().due()<=now)
                batches.computeIfAbsent(new WaitBatch(key.rule(),entry.state().lastToken(),flow.rule().scope().equals("event")?key.player():null),unused->new LinkedHashSet<>()).add(key);
        }
        for(var entry:batches.entrySet())finish(List.copyOf(entry.getValue()),now,entry.getKey().token(),false);
        for(var flow:scheduled){
            if(!ready(flow.rule()))continue;var dueSources=new HashSet<UUID>();
            try{dueSources.addAll(clocks.sample(flow.rule(),flow.sources(),now,server.overworld().getDayTime()));}catch(IOException|RuntimeException error){warning.accept(flow.rule(),error);continue;}
            for(var source:flow.sources())if(source.clock()!=null&&!flow.conditionalIntervals().containsKey(source.id())&&!flow.rule().flow().functionClocks().contains(source.id())&&now>0&&source.clock().due(now,server.overworld().getDayTime(),0,null,null))dueSources.add(source.id());
            if(dueSources.isEmpty()&&flow.conditionalIntervals().isEmpty()&&!dayChanged&&flow.sources().stream().noneMatch(s->s.range()!=null))continue;
            // Closed prerequisites must still be sampled to cancel dynamic clocks; filtering
            // recipients here would leave an old start alive while every route is closed.
            var players=players(flow.rule());
            var entering=new HashMap<UUID,Set<UUID>>();var leaving=new HashMap<UUID,Set<UUID>>();
            for(var source:flow.sources())if(source.range()!=null)for(var player:players){
                if(player==null)continue;var key=new RangeKey(new Key(flow.rule().id(),player.getUUID()),source.id());
                var input=new BlueprintContext(ItemStack.EMPTY,player.level(),player,List.of());
                String dimension=flow.dimensions().get(source.id());boolean allowed=dimension.equals("*")||dimension.equals(player.level().dimension().location().toString());
                var step=CanvasRangeTransition.sample(allowed?source.id():null,player.getUUID(),source.range().region().contains(input),now,ranges.get(key));ranges.put(key,step.next());
                if(step.enter())entering.computeIfAbsent(player.getUUID(),unused->new HashSet<>()).add(source.id());
                if(step.leave())leaving.computeIfAbsent(player.getUUID(),unused->new HashSet<>()).add(source.id());
            }
            automatic(flow,players,EventType.ON_ENTER_RANGE,session+":enter_range:"+now,now,entering);
            automatic(flow,players,EventType.ON_LEAVE_RANGE,session+":leave_range:"+now,now,leaving);
            if(dayChanged&&flow.rule().listenedEvents().contains("day"))automatic(flow,players,EventType.DAY_CHANGED,session+":day:"+now,now,null);
            var pulses=new HashMap<UUID,Set<UUID>>();
            for(var player:players){
                UUID person=player==null?WORLD:player.getUUID();var selected=new HashSet<>(dueSources);
                for(var entry:flow.conditionalIntervals().entrySet()){
                    var key=new RangeKey(new Key(flow.rule().id(),person),entry.getKey());var snapshot=gates.get(key);
                    String dimension=flow.dimensions().get(entry.getKey());String current=(player==null?server.overworld():player.level()).dimension().location().toString();
                    var plan=entry.getValue();boolean open=dimension.equals("*")||dimension.equals(current);
                    if(open)open=plan.cachedPrefix()?snapshot!=null&&snapshot.open(-1):plan.program().reachesTrigger(new BlueprintContext(ItemStack.EMPTY,player==null?server.overworld():player.level(),player,plan.references()));
                    var step=CanvasConditionalInterval.sample(open,now,plan.period(),conditionalClocks.get(key));
                    conditionalClocks.put(key,step.next());if(step.fire())selected.add(entry.getKey());
                }
                if(!selected.isEmpty())pulses.put(person,Set.copyOf(selected));
            }
            if(!pulses.isEmpty())automatic(flow,players,EventType.INTERVAL,session+":tick:"+now,now,pulses);
        }
    }
    private void sustain(long now){
        for(var flow:sustainedFlows){
            var programs=flow.sustained();if(!ready(flow.rule()))continue;
            if(programs.stream().anyMatch(r->r.program().nodes().stream().anyMatch(n->n.script()!=null))){sustainScripted(flow,now);continue;}
            var players=players(flow.rule());
            var batches=new ArrayList<List<CanvasEffectEngine.Write>>();var sampled=new ArrayList<CanvasSustainedState>();
            try{
                for(var player:players){var context=context(flow,player,now,null);var level=player==null?server.overworld():player.serverLevel();var effects=new ArrayList<CanvasEventProgram.Effect>();boolean due=false;
                    for(var route:programs){var key=new RangeKey(new Key(flow.rule().id(),player==null?WORLD:player.getUUID()),route.program().id());var state=sustained.computeIfAbsent(key,k->new Renewal(flow.rule().generation(),new CanvasSustainedState(route.program()))).state();sampled.add(state);
                        boolean allowed=route.dimensions().getFirst().equals("*")||route.dimensions().getFirst().equals(level.dimension().location().toString());due|=!state.sample(context,allowed,now,level.getDayTime()).isEmpty();effects.addAll(state.current());}
                    if(!due||effects.isEmpty())continue;
                    for(var e:effects)if(e.nativeStatus()!=null&&com.reality.neoforge.holder.NativeStatusEffects.validate(e.nativeStatus()).value().isInstantenous())throw new IllegalArgumentException("瞬时药水不能持续续期");
                    var writes=engine.planEffectsForSubjects(effects,holders(flow,player,now),RealityMod.getInstance().getPlayerStateManager().getVariableRegistry()::find);
                    if(flow.rule().scope().equals("event"))engine.apply(writes);else batches.add(writes);
                }
                if(!batches.isEmpty())engine.apply(CanvasEffectBatch.merge(batches));
            }catch(RuntimeException error){sampled.forEach(s->s.retry(now));if(error.getSuppressed().length>0){halted.put(flow.rule().id(),flow.rule().generation());ExternalRuleService.haltFlow(flow.rule(),error);}else warning.accept(flow.rule(),error);}
        }
    }
    /** Sample gates every tick, execute code on dependency changes, renew cached output
     * locally. One batch includes sibling static states and all selected recipients. */
    private void sustainScripted(Flow flow,long now){
        var players=players(flow.rule());
        var outputs=new ArrayList<ExternalJavaScriptRuntime.GraphOutput>();var proposals=new ArrayList<SustainedProposal>();var outputKeys=new ArrayList<RangeKey>();
        var ordinary=new ArrayList<CanvasSustainedState>();var scripted=new ArrayList<CanvasScriptSustainedState>();boolean due=false;boolean busy=sustainedExecuting.contains(flow.rule().id());
        try{
            for(var player:players){var input=context(flow,player,now,null);var level=player==null?server.overworld():player.serverLevel();UUID person=player==null?WORLD:player.getUUID();
                for(var route:flow.sustained()){
                    var program=route.program();var key=new RangeKey(new Key(flow.rule().id(),person),program.id());
                    boolean allowed=route.dimensions().getFirst().equals("*")||route.dimensions().getFirst().equals(level.dimension().location().toString());
                    CanvasScriptSustainedState scriptState=null;CanvasScriptSustainedState.Proposal proposal=null;CanvasEventProgram.Evaluation evaluation;
                    long day=level.getDayTime();
                    if(program.nodes().stream().noneMatch(n->n.script()!=null)){
                        var state=sustained.computeIfAbsent(key,k->new Renewal(flow.rule().generation(),new CanvasSustainedState(program))).state();ordinary.add(state);
                        due|=!state.sample(input,allowed,now,day).isEmpty();evaluation=new CanvasEventProgram.Evaluation(state.current(),List.of());
                    }else{
                        scriptState=scriptSustained.computeIfAbsent(key,k->new ScriptRenewal(flow.rule().generation(),new CanvasScriptSustainedState(program))).state();scripted.add(scriptState);
                        if(busy){scriptState.observe(input,allowed,now,day);continue;}
                        proposal=scriptState.sample(input,allowed,now,day);due|=scriptState.due(now);
                        if(proposal!=null)proposals.add(new SustainedProposal(key,scriptState,proposal));
                        evaluation=proposal==null?new CanvasEventProgram.Evaluation(scriptState.current(),List.of()):proposal.evaluation();
                    }
                    if(busy)continue;
                    var state=scriptState;var pending=proposal;String dimension=level.dimension().location().toString();outputKeys.add(key);
                    // A static or cached sibling is still part of this asynchronous batch.
                    // Freeze it and validate its dependencies, not just the new code lanes.
                    outputs.add(new ExternalJavaScriptRuntime.GraphOutput(flow.rule().id(),person,null,program,evaluation,input,
                        ()->context(flow,player,server.overworld().getGameTime(),null),holders(flow,player,now),
                        ()->ExternalRuleService.currentFlow(this,flow.rule())&&ready(flow.rule())&&(pending==null||scriptSustained.get(key)!=null&&scriptSustained.get(key).state()==state&&state.current(pending.token()))
                            &&program.acceptsTime(level.getDayTime())==program.acceptsTime(day)
                            &&(player==null||server.getPlayerList().getPlayer(person)==player&&!player.isRemoved()&&player.level().dimension().location().toString().equals(dimension))));
                }
            }
            if(busy){ordinary.forEach(s->s.retry(now));return;}
            if(proposals.isEmpty()){if(due)applySustained(flow,players,Map.of(),now);return;}
            sustainedExecuting.add(flow.rule().id());
            var future=ExternalJavaScriptRuntime.executeGraph(outputs,()->ExternalRuleService.currentFlow(this,flow.rule())&&ready(flow.rule()),resolved->{
                long currentTick=server.overworld().getGameTime();var replacements=new HashMap<RangeKey,List<CanvasEventProgram.Effect>>();
                for(int i=0;i<outputKeys.size();i++){CanvasScriptSustainedState.validate(resolved.get(i));replacements.put(outputKeys.get(i),resolved.get(i));}
                applySustained(flow,players,replacements,currentTick);
                for(var p:proposals)p.state().resolve(p.proposal().token(),replacements.get(p.key()),currentTick);
                scripted.forEach(s->s.renewed(currentTick));
            });
            future.whenComplete((unused,error)->server.execute(()->{
                sustainedExecuting.remove(flow.rule().id());
                if(error!=null){long tick=server.overworld().getGameTime();ordinary.forEach(s->s.retry(tick));scripted.forEach(s->s.retry(tick));proposals.forEach(p->p.state().failed(p.proposal().token(),tick));
                    if(ExternalRuleService.currentFlow(this,flow.rule())){warning.accept(flow.rule(),new IllegalStateException("持续代码未续加；已有状态自然到期",error));if(CanvasChangeQueue.uncertain(error)){halted.put(flow.rule().id(),flow.rule().generation());ExternalRuleService.haltFlow(flow.rule(),new IllegalStateException(error));}}}
            }));
        }catch(RuntimeException error){ordinary.forEach(s->s.retry(now));scripted.forEach(s->s.retry(now));proposals.forEach(p->p.state().failed(p.proposal().token(),now));warning.accept(flow.rule(),error);
            if(CanvasChangeQueue.uncertain(error)){halted.put(flow.rule().id(),flow.rule().generation());ExternalRuleService.haltFlow(flow.rule(),error);}}
    }
    private void applySustained(Flow flow,List<ServerPlayer> players,Map<RangeKey,List<CanvasEventProgram.Effect>> replacements,long now){
        var batches=new ArrayList<List<CanvasEffectEngine.Write>>();var renewed=new ArrayList<CanvasScriptSustainedState>();
        for(var player:players){var effects=new ArrayList<CanvasEventProgram.Effect>();UUID person=player==null?WORLD:player.getUUID();
            for(var route:flow.sustained()){
                var key=new RangeKey(new Key(flow.rule().id(),person),route.program().id());
                if(replacements.containsKey(key))effects.addAll(replacements.get(key));
                else if(scriptSustained.containsKey(key)){var state=scriptSustained.get(key).state();effects.addAll(state.current());renewed.add(state);}
                else if(sustained.containsKey(key))effects.addAll(sustained.get(key).state().current());
            }
            for(var e:effects)if(e.nativeStatus()!=null&&com.reality.neoforge.holder.NativeStatusEffects.validate(e.nativeStatus()).value().isInstantenous())throw new IllegalArgumentException("瞬时药水不能持续续期");
            batches.add(engine.planEffectsForSubjects(effects,holders(flow,player,now),RealityMod.getInstance().getPlayerStateManager().getVariableRegistry()::find));
        }
        engine.apply(CanvasEffectBatch.merge(batches));renewed.forEach(s->s.renewed(now));
    }
    private void automatic(Flow flow,List<ServerPlayer> players,EventType event,String token,long now,Map<UUID,Set<UUID>> sources){
        var selected=sources==null?players:players.stream().filter(p->sources.containsKey(p==null?WORLD:p.getUUID())).toList();if(selected.isEmpty())return;
        if(flow.rule().scope().equals("event"))for(var p:selected)acceptMany(flow,Collections.singletonList(p),event,null,token,now,sources==null?Map.of():sources);
        else acceptMany(flow,selected,event,null,token,now,sources==null?Map.of():sources);
    }
    private void finish(List<Key> keys,long now,String token,boolean cancellationOnly){
        var flow=active.get(keys.getFirst().rule());if(flow==null||!ready(flow.rule())){keys.forEach(waiting::remove);return;}
        var acquired=new ArrayList<Key>();var changes=new ArrayList<ExternalRuleProgressStore.FlowChange>();
        var traces=new ArrayList<CanvasChangeOrigins.Trace>();
        var prepared=new ArrayList<Prepared>();boolean pending=false;
        try{
            for(var key:keys){
                var player=key.player().equals(WORLD)?null:server.getPlayerList().getPlayer(key.player());if(player==null&&!key.player().equals(WORLD)){forget(key.player());continue;}if(!PlayerIdentityLocks.matches(flow.rule(),player)){waiting.remove(key);continue;}
                if(executing.contains(key)){
                    if(cancellationOnly&&!cancellations.containsKey(key)){
                        var before=progress.flowEntries(flow.rule(),key.player());var sampled=ExternalRuleFlowPlanner.waits(flow.rule(),before,now,context(flow,player,now,null),null,true);
                        if(before.stream().anyMatch(e->e.pending()!=null&&sampled.entries().stream().anyMatch(n->n.route().equals(e.route())&&n.pending()==null&&n.state().cursor()==0)))
                            cancellations.put(key,new Cancellation(flow.rule().generation(),new ExternalRuleProgressStore.FlowChange(key.player(),before,sampled.entries())));
                        wakes.schedule(key.id(),key,Math.addExact(now,1));
                    }continue;
                }
                ensureGates(flow,player);flushGates(flow,key.player(),now);
                executing.add(key);acquired.add(key);
                var pendingCancel=cancellations.get(key);if(pendingCancel!=null){changes.add(pendingCancel.change());continue;}
                var before=progress.flowEntries(flow.rule(),key.player());var context=context(flow,player,now,null);
                var result=ExternalRuleFlowPlanner.waits(flow.rule(),before,now,context,token,cancellationOnly);
                if(result.trace()!=null)traces.add(result.trace());
                prepared.add(new Prepared(player,null,result,null));
                var change=new ExternalRuleProgressStore.FlowChange(key.player(),before,result.entries());changes.add(change);
                if(cancellationOnly&&before.stream().anyMatch(e->e.pending()!=null&&result.entries().stream().anyMatch(n->n.route().equals(e.route())&&n.pending()==null&&n.state().cursor()==0)))
                    cancellations.put(key,new Cancellation(flow.rule().generation(),change));
            }
            pending=settle(flow,prepared,changes,now,CanvasChangeProgress.merge(traces),Set.of(),acquired,()->{for(var key:acquired){cancellations.remove(key);cancellationWarnings.remove(key);}});
        }catch(Exception error){
            warning.accept(flow.rule(),error);for(var key:keys){
                if(cancellations.containsKey(key)&&cancellationWarnings.add(key))RealityMod.LOGGER.error("Global flow {} cancellation could not be saved; this player's flow is held inactive and will not revive on re-entry. Repair storage before restarting; the original disk wait is preserved.",flow.rule().id(),error);
                wakes.schedule(key.id(),key,Math.addExact(now,20));
            }
        }finally{if(!pending)executing.removeAll(acquired);}
    }
    private CanvasTimeBudgetRuntime budget(Flow flow,StudioDataInput.Subject s,VariableId id){
        for(var entry:flow.bindings().entrySet())if(entry.getValue().binding().id().equals(id.toString())){
            boolean personal=entry.getValue().binding().value().scope().equals("player");
            if(personal?s.domain()==VariableDomain.PLAYER&&Set.of(StudioDataInput.Role.DEFAULT,StudioDataInput.Role.ACTOR).contains(s.role()):s.domain()==VariableDomain.WORLD&&s.role()==StudioDataInput.Role.DEFAULT)return flow.budgets().get(entry.getKey());
        }return null;
    }
    /** Capture an actual variable batch once. Route each watch to its own source card;
     * the causal key is a path/player, not the entire public rule. */
    void append(ExternalRule rule,List<VariableChangeJournal.Change> changes,Map<CanvasChangeQueue.Key,CanvasChangeQueue.Task> tasks){
        var flow=active.get(rule.id());if(flow==null)return;
        var players=players(rule);
        long now=server.overworld().getGameTime();String token="change:"+UUID.randomUUID();
        for(var player:players){var person=player==null?null:player.getUUID();var level=player==null?server.overworld():player.level();
            var ids=new HashSet<UUID>();var programs=new LinkedHashSet<UUID>();
            for(var p:rule.flow().programs())if(p.changeWatch()!=null&&p.acceptsTime(level.getDayTime())&&!causality.suppresses(ExternalRuleFlowPlanner.causalKey(rule,p,person))){
                var sources=p.changeSources(w->changes.stream().anyMatch(c->w.matches(c.key().type(),c.key().variable())&&(c.key().type()==HolderType.WORLD||c.key().type()==HolderType.PLAYER&&person!=null&&c.key().holder().equals(person.toString()))));
                if(!sources.isEmpty()){ids.addAll(sources);programs.add(p.id());}
            }
            if(programs.isEmpty())continue;
            ensureGates(flow,player);var input=context(flow,player,now,Set.copyOf(ids));String dimension=level.dimension().location().toString();long day=level.getDayTime();
            for(var p:rule.flow().programs())if(programs.contains(p.id())){var key=ExternalRuleFlowPlanner.causalKey(rule,p,person);
                long gateEpoch=gateEpochs.getOrDefault(new Key(rule.id(),person==null?WORLD:person),0L);
                tasks.putIfAbsent(key,new CanvasChangeQueue.Task(key,()->changed(flow,person,p,input,dimension,day,token,programs,gateEpoch)));
            }
        }
    }
    private boolean changed(Flow flow,UUID person,CanvasEventProgram current,StudioDataInput.Context input,String dimension,long day,String token,Set<UUID> programs,long gateEpoch){
        var latest=active.get(flow.rule().id());if(latest!=flow)return false;var player=person==null?null:server.getPlayerList().getPlayer(person);if(person!=null&&player==null||!PlayerIdentityLocks.matches(flow.rule(),player))return false;
        UUID partition=person==null?WORLD:person;var key=new Key(flow.rule().id(),partition);if(cancellations.containsKey(key)||executing.contains(key)||gateEpoch!=gateEpochs.getOrDefault(key,0L))return false;
        long now=server.overworld().getGameTime();
        boolean pending=false;try{
            ensureGates(flow,player);flushGates(flow,partition,now);executing.add(key);
            var before=progress.flowEntries(flow.rule(),partition);var funding=new CanvasSequenceBudgetPlanner(now,flow.budgets()::get);
            var plan=ExternalRuleFlowPlanner.accept(flow.rule(),before,EventType.VARIABLE_CHANGED,token,now,day,dimension,input,person,funding,causality,p->gateOpen(flow,partition,p)&&programs.contains(p.id())&&(p.id().equals(current.id())||!causality.suppresses(ExternalRuleFlowPlanner.causalKey(flow.rule(),p,person))));
            pending=settle(flow,List.of(new Prepared(player,funding,plan,null)),List.of(new ExternalRuleProgressStore.FlowChange(partition,before,plan.entries())),now,plan.trace(),plan.completed(),List.of(key),()->{});
            return !pending&&plan.completed().contains(ExternalRuleFlowPlanner.causalKey(flow.rule(),current,person));
        }catch(Exception error){warning.accept(flow.rule(),error);if(CanvasChangeQueue.uncertain(error))ExternalRuleService.failChangeRuntime(error instanceof RuntimeException r?r:new IllegalStateException(error));return false;}finally{if(!pending)executing.remove(key);}
    }
    private StudioDataInput.Context context(Flow flow,ServerPlayer player,long now,Set<UUID> sources){
        var base=new BlueprintContext(ItemStack.EMPTY,player==null?server.overworld():player.level(),player,flow.liveReferences());
        var snapshots=new HashMap<UUID,CanvasConditionGates.Snapshot>();var key=new Key(flow.rule().id(),player==null?WORLD:player.getUUID());for(var id:flow.gates().keySet()){var snapshot=gates.get(new RangeKey(key,id));if(snapshot!=null)snapshots.put(id,snapshot);}
        return new StudioDataInput.Context(){
            public CanvasConditionGates.Verdict condition(UUID program,int node){var snapshot=snapshots.get(program);return snapshot==null?null:snapshot.values().get(node);}
            public boolean eventSource(UUID id){return sources==null||sources.contains(id);}
            public CanvasRegion.Position position(String role){return base.position(role);}
            public boolean available(VariableDomain d){return base.available(d);}
            public boolean available(StudioDataInput.Subject s){return base.available(s);}
            public OptionalDouble variable(VariableDomain d,VariableId id){return base.variable(d,id);}
            public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return base.variable(s,id);}
            public OptionalDouble builtin(VariableDomain d,String key){return base.builtin(d,key);}
            public OptionalDouble builtin(StudioDataInput.Subject s,String key){return base.builtin(s,key);}
            public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){var runtime=budget(flow,s,id);return runtime==null||player==null&&s.domain()==VariableDomain.PLAYER?OptionalDouble.empty():OptionalDouble.of(runtime.balance(player==null?null:player.getUUID(),now).balance().doubleValue());}
        };
    }
    boolean hasConditionGates(){return active.values().stream().anyMatch(f->!f.gates().isEmpty());}
    void conditionsChanged(List<VariableChangeJournal.Change> changes){
        for(var flow:active.values())if(!flow.gates().isEmpty())try{for(var player:players(flow.rule()))sampleGates(flow,player,changes);}
        catch(RuntimeException error){halted.put(flow.rule().id(),flow.rule().generation());warning.accept(flow.rule(),error);}
    }
    private void ensureGates(Flow flow,ServerPlayer player){
        var key=new Key(flow.rule().id(),player==null?WORLD:player.getUUID());
        if(flow.gates().keySet().stream().anyMatch(id->!gates.containsKey(new RangeKey(key,id))))sampleGates(flow,player,null);
    }
    private void sampleGates(Flow flow,ServerPlayer player,List<VariableChangeJournal.Change> changes){
        var key=new Key(flow.rule().id(),player==null?WORLD:player.getUUID());
        for(var entry:flow.gates().entrySet()){
            var plan=entry.getValue();var id=new RangeKey(key,entry.getKey());
            if(changes!=null&&gates.containsKey(id)&&plan.references().stream().noneMatch(ref->changes.stream().anyMatch(c->c.key().variable().toString().equals(ref.key())
                    &&(ref.source()==VariableDomain.WORLD&&c.key().type()==HolderType.WORLD||ref.source()==VariableDomain.PLAYER&&c.key().type()==HolderType.PLAYER&&player!=null&&c.key().holder().equals(player.getUUID().toString())))))continue;
            var snapshot=plan.sample(new BlueprintContext(ItemStack.EMPTY,player==null?server.overworld():player.level(),player,List.copyOf(plan.references())));var old=gates.put(id,snapshot);
            // Subscribe at the actual value-change tick, not the next world-modulo pulse.
            if(flow.conditionalIntervals().containsKey(entry.getKey())&&flow.conditionalIntervals().get(entry.getKey()).cachedPrefix()){
                String dimension=flow.dimensions().get(entry.getKey());String current=(player==null?server.overworld():player.level()).dimension().location().toString();
                conditionalClocks.put(id,CanvasConditionalInterval.observe(snapshot.open(-1)&&(dimension.equals("*")||dimension.equals(current)),server.overworld().getGameTime(),conditionalClocks.get(id)));
            }
            var closed=new HashSet<>(snapshot.closedTriggers());if(old!=null)closed.removeAll(old.closedTriggers());
            if(!closed.isEmpty()){closedGates.computeIfAbsent(id,k->new HashSet<>()).addAll(closed);gateEpochs.merge(key,1L,Long::sum);}
        }
    }
    private boolean gateOpen(Flow flow,UUID player,CanvasEventProgram p){var snapshot=gates.get(new RangeKey(new Key(flow.rule().id(),player),p.id()));return !flow.gates().containsKey(p.id())||snapshot!=null&&snapshot.open(-1);}
    private boolean anyGateOpen(Flow flow,UUID player){return flow.rule().flow().programs().stream().anyMatch(p->gateOpen(flow,player,p));}
    /** Closing a prerequisite discards only uncompleted collection/waits. Already
     * committed effects and debits remain. Persist before accepting another input. */
    private void flushGates(Flow flow,UUID player,long now)throws IOException{
        var key=new Key(flow.rule().id(),player);var marked=closedGates.keySet().stream().filter(k->k.key().equals(key)).toList();if(marked.isEmpty())return;
        var before=progress.flowEntries(flow.rule(),player);if(before.stream().anyMatch(e->e.status().equals("EXECUTING")))throw new IllegalStateException("规则结算状态不确定，不能用条件停用覆盖原执行标记");var after=new ArrayList<ExternalRuleProgressStore.Entry>();
        for(var entry:before){var closed=closedGates.get(new RangeKey(key,entry.route()));var p=flow.rule().flow().programs().stream().filter(x->x.id().equals(entry.route())).findFirst().orElse(null);
            int stop=p==null?-1:p.sequence()==null?p.nodes().size():entry.pending()!=null&&entry.pending().stage()==null?p.sequence().lastNode():p.sequence().stages().get(Math.min(entry.state().cursor(),p.sequence().stages().size()-1)).node();
            if(closed==null||closed.stream().noneMatch(n->n<=stop))after.add(entry);
        }
        if(!before.equals(after))progress.commitFlows(flow.rule(),List.of(new ExternalRuleProgressStore.FlowChange(player,before,List.copyOf(after))),()->{},false);
        marked.forEach(closedGates::remove);schedule(flow,player,after,now);
    }
    private CanvasEffectEngine.Holders holders(Flow flow,ServerPlayer player,long now){
        var bridge=RealityMod.getInstance().getHolderBridge();return new CanvasEffectEngine.Holders(){
            public com.reality.core.holder.RuleEffectSource statusSource(){return ExternalRuleEffects.source(flow.rule());}
            public VariableHolder resolve(StudioDataInput.Subject s){return s.domain()==VariableDomain.WORLD&&s.role()==StudioDataInput.Role.DEFAULT?bridge.ofLevel(server.overworld()):player!=null&&s.domain()==VariableDomain.PLAYER&&Set.of(StudioDataInput.Role.DEFAULT,StudioDataInput.Role.ACTOR).contains(s.role())?bridge.ofPlayer(player):null;}
            public CanvasBudgetTarget budget(StudioDataInput.Subject s,VariableId id){var runtime=ExternalRuleFlowRuntime.this.budget(flow,s,id);return runtime==null?null:runtime.target(player==null?null:player.getUUID(),now);}
        };
    }
    List<CanvasBudgetDisplay> displays(ServerPlayer viewer){
        var result=new ArrayList<CanvasBudgetDisplay>();long now=server.overworld().getGameTime();
        for(var flow:active.values())for(var entry:flow.bindings().entrySet())if(entry.getValue().binding().playerVisible()&&PlayerIdentityLocks.matches(flow.rule(),viewer))try{result.add(CanvasBudgetDisplay.of("rule",entry.getKey(),"规则 · "+flow.rule().name(),entry.getValue().binding(),flow.budgets().get(entry.getKey()).balance(viewer.getUUID(),now)));}catch(RuntimeException error){warning.accept(flow.rule(),error);}
        return List.copyOf(result);
    }
}
