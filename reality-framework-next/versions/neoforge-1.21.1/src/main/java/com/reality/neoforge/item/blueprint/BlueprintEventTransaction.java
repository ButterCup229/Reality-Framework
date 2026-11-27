package com.reality.neoforge.item.blueprint;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasBudgetTarget;
import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.common.creator.trigger.CanvasEventSubjects;
import com.reality.common.creator.trigger.CanvasItemBudgetPlanner;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.script.CanvasScriptOutput;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.neoforge.creator.content.ContentApplicationEffects;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.creator.script.ExternalJavaScriptRuntime;
import com.reality.neoforge.creator.trigger.BlueprintCausality;

import com.reality.core.event.EventContext;
import com.reality.core.holder.VariableChangeJournal;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableDomain;
import net.minecraft.world.item.ItemStack;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.*;

/** One settlement path for real actions and queued changes, including delivered potion
 * targets. All debits, progress, waits and output writes share the same failure boundary. */
public final class BlueprintEventTransaction {
    // 按真实 ItemStack 引用及目标通道隔离待执行动作，外观或组件相同的另一堆物品不能借用 pending。
    private static final Map<ItemStack,Map<String,UUID>> PENDING=new IdentityHashMap<>();
    private static final Map<ItemStack,UUID> ACTIONS=new IdentityHashMap<>();
    private static final Map<net.minecraft.server.level.ServerPlayer,Long> FAILURE_NOTICES=new WeakHashMap<>();
    private static final ThreadLocal<UUID> ACTION_TOKEN=new ThreadLocal<>();
    private record Input(ItemBlueprint item,UUID owner,EventContext event,BlueprintContext actual,
            StudioDataInput.Context input,CanvasEffectEngine.Holders targets,
            Function<VariableId,Optional<VariableDefinition>> definitions,Predicate<CanvasEventProgram> eligible){}
    private static final ThreadLocal<List<Input>> NATIVE_ACTION=new ThreadLocal<>();
    private record Execution(Set<CanvasChangeQueue.Key> completed,CompletableFuture<Void> settled){
        static Execution done(Set<CanvasChangeQueue.Key> keys){return new Execution(keys,CompletableFuture.completedFuture(null));}
    }
    /** Collect only the synchronous lifecycle callbacks of this exact native operation.
     * This is not an action queue: no later click or clock is replayed after a worker. */
    // 仅收集本次原生动作同步派发的事件；后续点击不会排队重放，避免脚本等待后重复消费物品。
    public static void nativeAction(Runnable dispatch){
        if(NATIVE_ACTION.get()!=null){dispatch.run();return;}
        settledAction(dispatch);
    }
    /** Completion belongs to this accepted action, not to the next tick or a new click.
     * Multi-recipient native adapters use it to preserve ordinary sequential semantics. */
    static CompletableFuture<Void> settledAction(Runnable dispatch){
        var previous=NATIVE_ACTION.get();var inputs=new ArrayList<Input>();NATIVE_ACTION.set(inputs);
        try{dispatch.run();}catch(RuntimeException|Error failure){inputs.clear();throw failure;}
        finally{if(previous==null)NATIVE_ACTION.remove();else NATIVE_ACTION.set(previous);}
        var groups=new ArrayList<List<Input>>();
        for(var input:inputs){
            var group=groups.stream().filter(g->sameAction(g.getFirst(),input)).findFirst().orElse(null);
            if(group==null){group=new ArrayList<>();groups.add(group);}group.add(input);
        }
        var bySource=new IdentityHashMap<ItemStack,List<List<Input>>>();
        for(var group:groups)bySource.computeIfAbsent(group.getFirst().actual().runtimeStack(),k->new ArrayList<>()).add(group);
        var futures=new ArrayList<CompletableFuture<Void>>();
        for(var source:bySource.entrySet()){
            var stack=source.getKey();
            if(ACTIONS.containsKey(stack)||PENDING.containsKey(stack))continue; // A later click is not a queued receipt.
            if(ACTIONS.size()>=64){futures.add(CompletableFuture.failedFuture(new IllegalStateException("物品动作待处理容量已满")));continue;}
            var token=UUID.randomUUID();ACTIONS.put(stack,token);
            var trace=ExternalRuleService.captureChanges();
            CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
            boolean firstGroup=true;
            for(var group:source.getValue()){
                boolean recapture=!firstGroup;firstGroup=false;
                chain=chain.thenCompose(unused->{
                    var first=group.getFirst();var previousToken=ACTION_TOKEN.get();ACTION_TOKEN.set(token);
                    try(var cause=ExternalRuleService.resumeChanges(trace)){
                        if(!token.equals(ACTIONS.get(stack)))throw new IllegalStateException("原生动作会话已变化，停止剩余目标");
                        if(group.stream().anyMatch(next->!sameSnapshot(first,next)))throw new IllegalStateException("同次原生动作的条件快照已变化，未执行物品输出");
                        if(recapture&&!first.actual().currentSource(first.item()))throw new IllegalStateException("原物品或实际目标已变化，停止剩余目标");
                        var refs=new LinkedHashSet<>(first.item().references(first.actual().runtimeForm()));first.item().events().forEach(p->refs.addAll(p.references()));
                        // Prior successful recipients have spent the same world/self values.
                        // Re-read only this recorded target, never replay an action or find a replacement.
                        var input=recapture?CanvasEventSubjects.freeze(first.event(),first.actual().fresh(List.copyOf(refs)),List.copyOf(refs)):first.input();
                        return executeInputs(first.item(),first.owner(),group.stream().map(Input::event).toList(),first.actual(),input,first.targets(),first.definitions(),p->group.stream().anyMatch(i->i.eligible().test(p)&&BlueprintFunctionRuntime.acceptsInput(p,i.event()))).settled();
                    }catch(RuntimeException failure){return CompletableFuture.failedFuture(failure);}
                    finally{if(previousToken==null)ACTION_TOKEN.remove();else ACTION_TOKEN.set(previousToken);}
                });
            }
            var origin=source.getValue().getFirst().getFirst();
            futures.add(chain.whenComplete((unused,error)->{ACTIONS.remove(stack,token);if(error!=null)reportFailure(origin,error);}));
        }
        return CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new));
    }
    private static void reportFailure(Input origin,Throwable error){
        while((error instanceof java.util.concurrent.CompletionException||error instanceof java.util.concurrent.ExecutionException)&&error.getCause()!=null)error=error.getCause();
        String reason=Objects.toString(error.getMessage(),error.getClass().getSimpleName());
        com.reality.neoforge.RealityMod.LOGGER.warn("原生物品动作停止；已完成目标保留，未完成目标不重放：{}",reason);
        var actor=origin.actual().runtimeActor();
        if(actor==null)return;
        var server=actor.getServer();if(server==null)return;
        // Diagnostics belong to the author using the item, never to other players or a new login.
        String message="[Reality] 物品效果执行失败："+(reason.length()>400?reason.substring(0,400):reason);
        Runnable notice=()->{
            if(server.getPlayerList().getPlayer(actor.getUUID())!=actor||!actor.hasPermissions(2))return;
            long now=server.overworld().getGameTime(),previous=FAILURE_NOTICES.getOrDefault(actor,Long.MIN_VALUE/2);
            if(now>=previous&&now-previous<100)return;
            FAILURE_NOTICES.put(actor,now);
            actor.sendSystemMessage(net.minecraft.network.chat.Component.literal(message));
        };
        if(server.isSameThread())notice.run();else server.execute(notice);
    }
    private static boolean sameAction(Input a,Input b){return a.actual().runtimeStack()==b.actual().runtimeStack()
            &&a.item().equals(b.item())&&a.owner().equals(b.owner())&&a.event().gameTime()==b.event().gameTime()
            &&a.event().deduplicationKey().isPresent()&&a.event().deduplicationKey().equals(b.event().deduplicationKey())
            &&lane(a.actual(),a.event()).equals(lane(b.actual(),b.event()));}
    private static boolean sameSnapshot(Input a,Input b){
        if(a.actual().runtimeForm()!=b.actual().runtimeForm()||a.actual().consumedUse()!=b.actual().consumedUse())return false;
        var refs=new LinkedHashSet<>(a.item().references(a.actual().runtimeForm()));a.item().events().forEach(p->refs.addAll(p.references()));
        for(var ref:refs)if(!ref.read(a.input()).equals(ref.read(b.input())))return false;
        for(var p:a.item().events())for(var n:p.nodes())if(n.region()!=null&&!Objects.equals(n.region().contains(a.input()),n.region().contains(b.input())))return false;
        return true;
    }
    public static void clear(){PENDING.clear();ACTIONS.clear();FAILURE_NOTICES.clear();}
    static boolean busy(ItemStack stack){return PENDING.containsKey(stack)||ACTIONS.containsKey(stack);}
    private static void release(ItemStack stack,String lane,UUID token){
        var lanes=PENDING.get(stack);if(lanes==null)return;
        lanes.remove(lane,token);if(lanes.isEmpty())PENDING.remove(stack);
    }
    private static String lane(BlueprintContext actual,EventContext event){return actual.runtimeActorId()+":"+event.targetHolder().map(h->h.type()+":"+h.holderId()).orElse("none");}
    public static CanvasChangeQueue.Key key(CanvasEventProgram p,String item,UUID actor,UUID target){
        return BlueprintCausality.key(p,item+(p.potionInputs()?":potion:"+(target==null?"pending":target):""),actor);
    }
    public static Set<CanvasChangeQueue.Key> execute(ItemBlueprint item,UUID owner,EventContext event,
            BlueprintContext actual,StudioDataInput.Context input,CanvasEffectEngine.Holders targets,
            Function<VariableId,Optional<VariableDefinition>> definitions,Predicate<CanvasEventProgram> eligible){
        var action=NATIVE_ACTION.get();
        if(action!=null&&actual!=null){
            if(action.size()>=32)throw new IllegalStateException("同次原生物品事件超过安全容量，未执行输出");
            action.add(new Input(item,owner,event,actual,input,targets,definitions,eligible));return Set.of();
        }
        return executeInputs(item,owner,List.of(event),actual,input,targets,definitions,eligible).completed();
    }
    private static Execution executeInputs(ItemBlueprint item,UUID owner,List<EventContext> events,
            BlueprintContext actual,StudioDataInput.Context input,CanvasEffectEngine.Holders rawTargets,
            Function<VariableId,Optional<VariableDefinition>> definitions,Predicate<CanvasEventProgram> eligible){
        var targets=com.reality.neoforge.creator.content.ContentApplicationEffects.holders(item.id(),rawTargets);
        var event=events.getFirst();
        String lane=actual==null?null:lane(actual,event);
        if(actual!=null&&ACTIONS.containsKey(actual.runtimeStack())&&!Objects.equals(ACTIONS.get(actual.runtimeStack()),ACTION_TOKEN.get()))return Execution.done(Set.of());
        if(actual!=null&&PENDING.getOrDefault(actual.runtimeStack(),Map.of()).containsKey(lane))return Execution.done(Set.of());
        var progress=actual==null?null:BlueprintCombinationRuntime.prepare(actual.runtimeStack(),item,owner,events,actual,input,eligible);
        var causality=progress==null?new BlueprintCausality():progress.causality;
        try(var scope=causality.enter()){
            Predicate<CanvasEventProgram> accepts=p->eligible.test(p)&&events.stream().anyMatch(e->BlueprintFunctionRuntime.acceptsInput(p,e))
                    &&(p.timeWindow()==null||actual!=null&&actual.acceptsTime(p))
                    &&(p.id()!=null&&item.budgets().containsKey(p.id())&&(progress==null||!progress.managed().contains(p.id()))
                       ||(progress!=null?progress.allows(p):p.combination()==null||!p.combination().persistent()));
            var engine=new CanvasEffectEngine();
            var proposal=actual==null?new CanvasItemBudgetPlanner.Planned(engine.planForSubjects(item,owner,event.eventType(),input,targets,definitions,p->p.delay()==null&&accepts.test(p)),Map.of())
                    :actual.prepareEffects(item,owner,events,input,targets,definitions,accepts,progress);
            var planned=actual!=null&&actual.consumedUse()?withoutConsumedSelf(proposal):proposal;
            // A final accepted delay has its own destroyed-source receipt. An unfinished
            // combination on an item that no longer exists must not create a new wait.
            var committedProgress=actual!=null&&actual.consumedUse()?null:progress;
            var deferred=actual==null?null:BlueprintDeferredRuntime.prepare(actual,item,owner,events,accepts,planned.delayed(),input);
            var completed=new HashSet<>(causality.completed());
            if(actual!=null)for(var p:item.events())if(p.changeWatch()!=null&&p.owner().equals(owner)&&accepts.test(p)
                    &&(deferred!=null&&deferred.programs().contains(p.id())||p.delay()==null&&(p.combination()==null||!p.combination().persistent())&&planned.outputs().stream().anyMatch(o->o.program()==p&&(!o.evaluation().effects().isEmpty()||!o.evaluation().scripts().isEmpty()))))
                completed.add(key(p,BlueprintStacks.eventIdentity(actual.runtimeStack()),actual.runtimeActorId(),actual.runtimePotionTarget()==null?null:actual.runtimePotionTarget().getUUID()));
            if(planned.scripted()){
                if(actual==null)throw new IllegalStateException("物品代码缺少原物理来源，未提交普通效果");
                var stack=actual.runtimeStack();var server=actual.runtimeLevel().getServer();var token=UUID.randomUUID();
                if(PENDING.size()>=64&&!PENDING.containsKey(stack))throw new IllegalStateException("物品代码来源待处理容量已满；本次未提交");
                var trace=ExternalRuleService.captureChanges();
                var refs=new LinkedHashSet<>(item.references(actual.runtimeForm()));item.events().forEach(p->refs.addAll(p.references()));var references=List.copyOf(refs);
                var source=UUID.nameUUIDFromBytes(("item-script:"+item.id()+":"+BlueprintStacks.eventIdentity(stack)).getBytes(StandardCharsets.UTF_8));
                var participant=UUID.nameUUIDFromBytes(lane.getBytes(StandardCharsets.UTF_8));
                BooleanSupplier current=()->ExternalRuleService.statusSourceActive(targets.statusSource())&&Objects.equals(PENDING.getOrDefault(stack,Map.of()).get(lane),token)&&actual.currentSource(item)
                        &&(stack.isEmpty()||actual.completedUse()||actual.potionSource()||Objects.equals(item.resolve(actual.fresh(references),actual.runtimeForm()).stateId(),owner))
                        &&(progress==null||progress.current())&&(deferred==null||deferred.current());
                var consumed=actual.consumedUse();
                CanvasEffectEngine.Holders scriptTargets=consumed?new CanvasEffectEngine.Holders(){
                    public com.reality.core.holder.RuleEffectSource statusSource(){return targets.statusSource();}
                    public com.reality.core.holder.VariableHolder resolve(StudioDataInput.Subject s){return s.domain()==VariableDomain.ITEM?null:targets.resolve(s);}
                    public com.reality.core.holder.VariableHolder nativeTarget(StudioDataInput.Subject s){return s.domain()==VariableDomain.ITEM?null:targets.nativeTarget(s);}
                    public CanvasBudgetTarget budget(StudioDataInput.Subject s,VariableId id){return s.domain()==VariableDomain.ITEM?null:targets.budget(s,id);}
                }:targets;
                var absent=consumed?Set.of(com.reality.common.script.javascript.JavaScriptRole.SELF):Set.<com.reality.common.script.javascript.JavaScriptRole>of();
                var outputs=planned.outputs().stream().map(out->new ExternalJavaScriptRuntime.GraphOutput(source,participant,VariableDomain.ITEM,out.program(),
                    consumed?new CanvasEventProgram.Evaluation(out.evaluation().effects().stream().filter(e->e.target()!=VariableDomain.ITEM&&!e.timingValue()).toList(),out.evaluation().scripts()):out.evaluation(),out.context(),
                    ()->CanvasEventSubjects.freeze(event,actual.fresh(references),references),scriptTargets,current,absent)).toList();
                // Build every immutable proposal before reserving the lane. A synchronous
                // validation failure must not leave this item permanently marked as busy.
                PENDING.computeIfAbsent(stack,k->new HashMap<>()).put(lane,token);
                java.util.concurrent.CompletableFuture<Void> future;
                try{future=ExternalJavaScriptRuntime.executeGraph(outputs,current,resolved->{
                    try(var resumed=ExternalRuleService.resumeChanges(trace)){settle(engine,planned.resolve(resolved),deferred,committedProgress,causality,completed);}
                });}catch(RuntimeException failure){release(stack,lane,token);throw failure;}
                var settled=new CompletableFuture<Void>();
                future.whenComplete((unused,error)->server.execute(()->{
                    release(stack,lane,token);
                    if(error!=null){com.reality.neoforge.RealityMod.LOGGER.warn("物品代码整次未提交；原进度及历史消费保留：{}",error.getMessage());if(CanvasChangeQueue.uncertain(error))ExternalRuleService.failChangeRuntime(new IllegalStateException(error));}
                    if(error==null)settled.complete(null);else settled.completeExceptionally(error);
                }));
                // The queue releases its provisional mark; only the successful callback confirms it.
                return new Execution(Set.of(),settled);
            }
            settle(engine,planned.writes(),deferred,committedProgress,causality,completed);
            return Execution.done(Set.copyOf(completed));
        }
    }
    private static CanvasItemBudgetPlanner.Planned withoutConsumedSelf(CanvasItemBudgetPlanner.Planned proposal){
        Function<List<CanvasEventProgram.Effect>,List<CanvasEventProgram.Effect>> surviving=effects->effects.stream().filter(e->e.target()!=VariableDomain.ITEM&&!e.timingValue()).toList();
        var outputs=proposal.outputs().stream().map(out->new CanvasScriptOutput(out.program(),new CanvasEventProgram.Evaluation(surviving.apply(out.evaluation().effects()),out.evaluation().scripts()),out.context())).toList();
        Function<List<List<CanvasEventProgram.Effect>>,List<CanvasEffectEngine.Write>> settlement=effects->proposal.resolve(effects.stream().map(surviving).toList());
        return new CanvasItemBudgetPlanner.Planned(proposal.scripted()?List.of():settlement.apply(outputs.stream().map(out->out.evaluation().effects()).toList()),proposal.delayed(),outputs,settlement);
    }
    private static void settle(CanvasEffectEngine engine,List<CanvasEffectEngine.Write> writes,BlueprintDeferredRuntime.Pending deferred,
            BlueprintCombinationRuntime.Pending progress,BlueprintCausality causality,Set<CanvasChangeQueue.Key> completed){
        try(var journal=VariableChangeJournal.batch()){
            causality.commit(completed,()->{
                engine.apply(writes);
                try{if(deferred!=null)deferred.commit();if(progress!=null)progress.commit();}
                catch(RuntimeException failure){
                    // Never refund a paid wait while its queue row may still exist.
                    if(deferred!=null)try{deferred.rollback();}catch(RuntimeException rollback){failure.addSuppressed(rollback);throw failure;}
                    try{engine.restore(writes);}catch(RuntimeException rollback){failure.addSuppressed(rollback);}throw failure;
                }
            });journal.commit();
        }
    }
    private BlueprintEventTransaction(){}
}
