package com.reality.neoforge.creator.script;

import com.reality.common.creator.trigger.CanvasChangeOrigins;
import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import net.minecraft.server.MinecraftServer;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Serial recipients of one recorded native input. A busy source never queues new clicks
 * or clock pulses. Only real change notifications may continue their original causal trace. */
@net.neoforged.fml.common.EventBusSubscriber(modid="reality")
public final class BlueprintObjectScripts {
    private record Job(BooleanSupplier action,CanvasChangeOrigins.Trace trace){}
    private static final class Batch {
        final Object source;final MinecraftServer server;final ArrayDeque<Job> jobs=new ArrayDeque<>();
        CompletableFuture<Void> pending;int count;
        final Map<String,CanvasSequenceBudgetPlanner> funding=new HashMap<>();
        Batch(Object source,MinecraftServer server){this.source=source;this.server=server;}
    }
    private static final Map<Object,Batch> ACTIVE=new IdentityHashMap<>();
    private static final ThreadLocal<Batch> COLLECT=new ThreadLocal<>(),RUNNING=new ThreadLocal<>();
    public static boolean busy(Object source){return ACTIVE.containsKey(source);}
    public static boolean executing(Object source){return RUNNING.get()!=null&&RUNNING.get().source==source;}
    public static boolean action(Object source,MinecraftServer server,BooleanSupplier dispatch){
        if(COLLECT.get()!=null&&COLLECT.get().source==source)return dispatch.getAsBoolean();
        if(ACTIVE.containsKey(source))return false;
        if(ACTIVE.size()>=64)throw new IllegalStateException("物理代码活动来源已达 64 个，未接受本次输入");
        var batch=new Batch(source,server);ACTIVE.put(source,batch);var previous=COLLECT.get();COLLECT.set(batch);
        boolean accepted;
        try{accepted=dispatch.getAsBoolean();}catch(RuntimeException|Error error){ACTIVE.remove(source,batch);throw error;}
        finally{if(previous==null)COLLECT.remove();else COLLECT.set(previous);}
        drain(batch);return accepted;
    }
    public static boolean submit(Object source,MinecraftServer server,BooleanSupplier action){
        var batch=COLLECT.get();
        if(batch==null||batch.source!=source)return action(source,server,()->submit(source,server,action));
        if(++batch.count>128)throw new IllegalStateException("同次物理输入的接收者和连锁超过 128 项，停止未执行部分");
        batch.jobs.add(new Job(action,ExternalRuleService.captureChanges()));return true;
    }
    public static void await(CompletableFuture<Void> future){
        var batch=RUNNING.get();if(batch==null)throw new IllegalStateException("代码必须归属真实物理输入");
        if(batch.pending!=null)throw new IllegalStateException("同一物理输入不能并发提交两次代码");batch.pending=future;
    }
    public static CanvasSequenceBudgetPlanner funding(String token,java.util.function.Supplier<CanvasSequenceBudgetPlanner> create){
        var batch=RUNNING.get();if(batch==null)return create.get();var old=batch.funding.get(token);
        if(old!=null){old.nextDelivery();return old;}var next=create.get();batch.funding.put(token,next);return next;
    }
    public static void changes(Object source,MinecraftServer server,Runnable gather){
        var batch=ACTIVE.get(source);
        if(batch==null){action(source,server,()->{gather.run();return false;});return;}
        var previous=COLLECT.get();var running=RUNNING.get();COLLECT.set(batch);RUNNING.remove();
        try{gather.run();}finally{if(previous==null)COLLECT.remove();else COLLECT.set(previous);if(running!=null)RUNNING.set(running);}
    }
    private static void drain(Batch batch){
        if(ACTIVE.get(batch.source)!=batch)return;
        var job=batch.jobs.poll();if(job==null){ACTIVE.remove(batch.source,batch);return;}
        var previous=RUNNING.get();RUNNING.set(batch);batch.pending=null;
        CompletableFuture<Void> future;
        try(var cause=ExternalRuleService.resumeChanges(job.trace())){job.action().getAsBoolean();future=batch.pending==null?CompletableFuture.completedFuture(null):batch.pending;}
        catch(RuntimeException error){future=CompletableFuture.failedFuture(error);}
        finally{if(previous==null)RUNNING.remove();else RUNNING.set(previous);}
        future.whenComplete((unused,error)->{
            Runnable finish=()->{
                if(ACTIVE.get(batch.source)!=batch)return;
                if(error!=null){ACTIVE.remove(batch.source,batch);if(CanvasChangeQueue.uncertain(error))ExternalRuleService.failChangeRuntime(new IllegalStateException(error));com.reality.neoforge.RealityMod.LOGGER.warn("物理代码批次停止；已完成接收者保留，未完成部分不重放：{}",error.getMessage());}
                else drain(batch);
            };
            if(batch.server.isSameThread())finish.run();else batch.server.execute(finish);
        });
    }
    public static StudioDataInput.Context routed(StudioDataInput.Context fresh,StudioDataInput.Context recorded,List<CanvasEventProgram> programs){
        var sources=new HashSet<UUID>();for(var p:programs)for(var source:p.eventSources())if(recorded.eventSource(source.id()))sources.add(source.id());
        return CanvasEventSource.routed(fresh,sources);
    }
    /** A committed break/death can still check its recorded self values, but does not
     * restore a writable self. Other roles are refreshed for each actual recipient. */
    public static StudioDataInput.Context terminalInput(StudioDataInput.Context fresh,StudioDataInput.Context recorded,com.reality.core.variable.VariableDomain self){
        return new StudioDataInput.Context(){
            private StudioDataInput.Context from(StudioDataInput.Subject s){return s.domain()==self&&s.role()==StudioDataInput.Role.DEFAULT?recorded:fresh;}
            public boolean eventSource(UUID id){return fresh.eventSource(id);}
            public CanvasRegion.Position position(String subject){return subject.equals("self")?recorded.position(subject):fresh.position(subject);}
            public boolean available(com.reality.core.variable.VariableDomain d){return (d==self?recorded:fresh).available(d);}
            public boolean available(StudioDataInput.Subject s){return from(s).available(s);}
            public OptionalDouble variable(com.reality.core.variable.VariableDomain d,com.reality.core.id.VariableId id){return (d==self?recorded:fresh).variable(d,id);}
            public OptionalDouble variable(StudioDataInput.Subject s,com.reality.core.id.VariableId id){return from(s).variable(s,id);}
            public OptionalDouble builtin(com.reality.core.variable.VariableDomain d,String key){return (d==self?recorded:fresh).builtin(d,key);}
            public OptionalDouble builtin(StudioDataInput.Subject s,String key){return from(s).builtin(s,key);}
            public OptionalDouble timer(StudioDataInput.Subject s,com.reality.core.id.VariableId id){return from(s).timer(s,id);}
        };
    }
    @net.neoforged.bus.api.SubscribeEvent public static void stop(net.neoforged.neoforge.event.server.ServerStoppedEvent event){ACTIVE.clear();}
    private BlueprintObjectScripts(){}
}
