package com.reality.neoforge.creator.rule;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.rule.ExternalRuleEffects;
import com.reality.common.creator.trigger.CanvasBudgetTarget;
import com.reality.common.creator.trigger.CanvasBudgetWakeSchedule;
import com.reality.common.creator.trigger.CanvasTimeBudgetRuntime;
import com.reality.common.creator.trigger.CanvasTimeBudgetStore;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasTimeBudget;
import com.reality.neoforge.creator.player.PlayerIdentityLocks;

import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.BiConsumer;

/** Rule-owned private credit, with independent real-player action progress even when shared.
 * One accepted player event is one completion; no synthetic periodic event is created. */
final class ExternalRuleTimeBudgets {
    static final class UncertainWaitException extends IllegalStateException {
        UncertainWaitException(String message,Throwable cause){super(message,cause);}
    }
    private record Entry(ExternalRule rule,String signature,CanvasTimeBudgetRuntime runtime){}
    private final MinecraftServer server;
    private final CanvasTimeBudgetStore store;
    private final BiConsumer<ExternalRule,Exception> warning;
    private final CanvasEffectEngine engine=new CanvasEffectEngine();
    private Map<UUID,Entry> active=Map.of();
    private List<Entry> displays=List.of();
    private final CanvasBudgetWakeSchedule<Entry> wakeups=new CanvasBudgetWakeSchedule<>();
    private long pendingPolls;
    private final Set<String> reportedFrozen=new HashSet<>();
    long pendingPolls(){return pendingPolls;}

    ExternalRuleTimeBudgets(MinecraftServer server,CanvasTimeBudgetStore store,BiConsumer<ExternalRule,Exception> warning){this.server=server;this.store=store;this.warning=warning;}
    void refresh(Map<UUID,ExternalRule> rules,long now){
        var next=new LinkedHashMap<UUID,Entry>();
        for(var rule:rules.values())if(rule.enabled()&&rule.budget()!=null){
            String signature=signature(rule);var old=active.get(rule.id());
            if(old!=null&&old.signature().equals(signature)){next.put(rule.id(),old);continue;}
            try{
                var actions=rule.combination()==null?new CanvasEventCombination("any",List.of(ExternalRule.eventType(rule.event())),0):rule.combination();
                var restored=store.find(rule.id(),signature);validateRuleState(restored);
                var runtime=new CanvasTimeBudgetRuntime(rule.id(),signature,rule.budget().value(),actions,now,restored,snapshot->{
                    var current=active.get(rule.id());
                    if(current==null||!current.signature().equals(signature))throw new IllegalStateException("旧规则计时回调已失效，未覆盖新版余额");
                    try{store.save(snapshot);}catch(java.io.IOException error){throw new UncheckedIOException(error);}
                });
                next.put(rule.id(),new Entry(rule,signature,runtime));
            }catch(RuntimeException error){warning.accept(rule,error);}
        }
        active=Collections.unmodifiableMap(next);
        wakeups.clear();
        for(var entry:List.copyOf(active.values()))try{entry.runtime().checkpoint();schedule(entry,now);report(entry,null);}
        catch(RuntimeException error){var valid=new LinkedHashMap<>(active);valid.remove(entry.rule().id());active=Collections.unmodifiableMap(valid);warning.accept(entry.rule(),error);}
        displays=active.values().stream().filter(e->e.rule().budget().playerVisible()).sorted(Comparator.comparing(e->e.rule().id())).toList();
    }
    void stop(){active=Map.of();displays=List.of();wakeups.clear();reportedFrozen.clear();}
    List<CanvasBudgetDisplay> displays(ServerPlayer viewer){
        if(viewer.getServer()!=server||displays.isEmpty())return List.of();
        String dimension=viewer.level().dimension().location().toString();long now=server.overworld().getGameTime();var result=new ArrayList<CanvasBudgetDisplay>();
        for(var entry:displays)if(PlayerIdentityLocks.matches(entry.rule(),viewer)&&(entry.rule().dimension().equals("*")||entry.rule().dimension().equals(dimension)))try{
            result.add(CanvasBudgetDisplay.of("rule",entry.rule().id(),"规则 · "+entry.rule().name(),entry.rule().budget(),entry.runtime().balance(viewer.getUUID(),now)));
        }catch(RuntimeException error){warning.accept(entry.rule(),error);}
        return List.copyOf(result);
    }
    private void schedule(Entry entry,long now){
        if(active.get(entry.rule().id())!=entry)return;
        long due=entry.runtime().nextWake();
        // Only a live range-cancellable wait needs movement samples between due times.
        if(entry.runtime().hasDelays()&&cancelOnExit(entry.rule()))due=Math.min(due,Math.min(CanvasTimeBudget.MAX_TICK,now+1));
        wakeups.schedule(entry.rule().id(),entry,Math.max(now,due));
    }
    void accept(ExternalRule rule,ServerPlayer player,String event,String token,long now){
        if(player==null||!PlayerIdentityLocks.matches(rule,player))return;var entry=active.get(rule.id());if(entry==null||entry.rule().generation()!=rule.generation())return;
        if(rule.mounts()!=null&&!rule.mounts().acceptsTime(player.level().getDayTime()))return;
        try{
            var input=context(entry,player,now);var range=rule.mounts()==null?null:rule.mounts().range();
            if(range!=null&&range.enabled()&&!Boolean.TRUE.equals(range.region().contains(input)))return;
            Integer priority=rule.program().events().getFirst().triggerPriority(input);if(priority==null)return;
            String identity=UUID.nameUUIDFromBytes((event+":"+token).getBytes(StandardCharsets.UTF_8)).toString();
            var audience=List.of(new CanvasTimeBudgetRuntime.Audience(player.getUUID(),priority));
            if(rule.mounts()!=null&&rule.mounts().delayed())entry.runtime().acceptDelayed(player.getUUID(),player.getUUID(),audience,ExternalRule.eventType(event),now,identity,rule.mounts().timer().duration());
            else entry.runtime().accept(player.getUUID(),player.getUUID(),audience,ExternalRule.eventType(event),now,identity);
            poll(entry,now);
            schedule(entry,now);
        }catch(RuntimeException error){
            if(active.get(rule.id())==entry)wakeups.schedule(rule.id(),entry,Math.min(CanvasTimeBudget.MAX_TICK,now+20));
            report(entry,error);
        }
    }
    void tick(long now){
        if(now<wakeups.nextWake())return;
        for(var entry:wakeups.poll(now,64))try{poll(entry,now);schedule(entry,now);}
        catch(RuntimeException error){
            if(active.get(entry.rule().id())==entry)wakeups.schedule(entry.rule().id(),entry,Math.min(CanvasTimeBudget.MAX_TICK,now+20));
            report(entry,error);
        }
    }
    private void poll(Entry entry,long now){
        if(active.get(entry.rule().id())!=entry)return;
        pendingPolls++;
        if(cancelOnExit(entry.rule()))for(var ticket:entry.runtime().delayed(now)){
            var player=server.getPlayerList().getPlayer(ticket.actor());if(player==null)continue;
            var input=new BlueprintContext(ItemStack.EMPTY,player.level(),player,List.of());
            if(!permittedDimension(entry.rule(),player)||Boolean.FALSE.equals(entry.rule().mounts().range().region().contains(input)))entry.runtime().cancel(ticket);
        }
        for(var ticket:entry.runtime().ready(now)){
            if(active.get(entry.rule().id())!=entry)return;
            var player=server.getPlayerList().getPlayer(ticket.actor());
            if(player==null){entry.runtime().defer(ticket,Math.min(CanvasTimeBudget.MAX_TICK,now+20));continue;}
            if(!PlayerIdentityLocks.matches(entry.rule(),player)||ticket.due()!=null&&!permittedDimension(entry.rule(),player)){entry.runtime().cancel(ticket);continue;}
            try(var batch=VariableChangeJournal.batch()){
                entry.runtime().finish(ticket,()->{
                    var effects=entry.rule().program().events().getFirst().evaluateFromTrigger(context(entry,player,now),ticket.audience().getFirst().priority());
                    var writes=engine.planEffectsForSubjects(effects,holders(entry,player,now),RealityMod.getInstance().getPlayerStateManager().getVariableRegistry()::find);
                    engine.apply(writes);
                });
                batch.commit();
            }catch(RuntimeException error){entry.runtime().defer(ticket,Math.min(CanvasTimeBudget.MAX_TICK,now+20));report(entry,error);}
        }
    }
    private static boolean permittedDimension(ExternalRule rule,ServerPlayer player){return PlayerIdentityLocks.matches(rule,player)&&(rule.dimension().equals("*")||rule.dimension().equals(player.level().dimension().location().toString()));}
    private static boolean cancelOnExit(ExternalRule rule){return rule.mounts()!=null&&rule.mounts().delayed()&&rule.mounts().timer().exit().equals("cancel")&&rule.mounts().range()!=null&&rule.mounts().range().enabled();}
    private void report(Entry entry,RuntimeException error){
        boolean frozen=entry.runtime().snapshot().pending().stream().anyMatch(CanvasTimeBudgetRuntime.Pending::executing);
        if(frozen||entry.runtime().cancellationPending()){
            String key=entry.rule().id()+":"+entry.signature()+":"+(frozen?"execution":"cancel");
            if(reportedFrozen.add(key))warning.accept(entry.rule(),new UncertainWaitException(frozen
                    ?"储量结算不确定，已保留执行记录且不会自动重放；请核对日志后处理，不能直接重新赠送余额"
                    :"储量等待取消未能保存，本会话已阻止执行；重启前必须处理存储故障，磁盘旧等待尚未获得持久取消保证",error));
        }else if(error!=null)warning.accept(entry.rule(),error);
    }
    private boolean matches(Entry entry,StudioDataInput.Subject subject,VariableId id){
        var b=entry.rule().budget();return id.toString().equals(b.id())&&(b.value().scope().equals("player")
                ?subject.domain()==VariableDomain.PLAYER&&Set.of(StudioDataInput.Role.DEFAULT,StudioDataInput.Role.ACTOR).contains(subject.role())
                :subject.domain()==VariableDomain.WORLD&&subject.role()==StudioDataInput.Role.DEFAULT);
    }
    private StudioDataInput.Context context(Entry entry,ServerPlayer player,long now){
        var base=new BlueprintContext(ItemStack.EMPTY,player.level(),player,entry.rule().program().events().getFirst().references());
        double balance=entry.runtime().balance(player.getUUID(),now).balance().doubleValue();
        return new StudioDataInput.Context(){
            public CanvasRegion.Position position(String s){return base.position(s);}
            public boolean available(VariableDomain d){return base.available(d);}
            public boolean available(StudioDataInput.Subject s){return base.available(s);}
            public OptionalDouble variable(VariableDomain d,VariableId id){return base.variable(d,id);}
            public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return base.variable(s,id);}
            public OptionalDouble builtin(VariableDomain d,String key){return base.builtin(d,key);}
            public OptionalDouble builtin(StudioDataInput.Subject s,String key){return base.builtin(s,key);}
            public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){return matches(entry,s,id)?OptionalDouble.of(balance):OptionalDouble.empty();}
        };
    }
    private CanvasEffectEngine.Holders holders(Entry entry,ServerPlayer player,long now){
        var bridge=RealityMod.getInstance().getHolderBridge();
        return new CanvasEffectEngine.Holders(){
            public com.reality.core.holder.RuleEffectSource statusSource(){return ExternalRuleEffects.source(entry.rule());}
            public VariableHolder resolve(StudioDataInput.Subject s){
                if(s.domain()==VariableDomain.WORLD&&s.role()==StudioDataInput.Role.DEFAULT)return bridge.ofLevel(server.overworld());
                return s.domain()==VariableDomain.PLAYER&&Set.of(StudioDataInput.Role.DEFAULT,StudioDataInput.Role.ACTOR).contains(s.role())?bridge.ofPlayer(player):null;
            }
            public CanvasBudgetTarget budget(StudioDataInput.Subject s,VariableId id){return matches(entry,s,id)?entry.runtime().target(player.getUUID(),now):null;}
        };
    }
    private static String signature(ExternalRule rule){
        try{return rule.generation()+":"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule).getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException error){throw new IllegalStateException(error);}
    }
    private static void validateRuleState(CanvasTimeBudgetRuntime.Snapshot saved){
        if(saved==null)return;
        if(saved.progress().stream().anyMatch(p->p.participant()==null||!p.participant().equals(p.target()))
                ||saved.pending().stream().anyMatch(p->p.participant()==null||!p.participant().equals(p.actor())||!p.participant().equals(p.target())))
            throw new IllegalArgumentException("全局储量进度的参与者／接收者不一致，原文件保留");
    }
}
