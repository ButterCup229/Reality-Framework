package com.reality.neoforge.creator.script;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.script.CanvasScriptSustainedState;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.reality.core.variable.VariableDomain;
import net.minecraft.server.MinecraftServer;
import java.util.*;
import java.util.function.*;

/** Dependency-driven cache shared by placed blocks and living bodies. There is no
 * worker invocation for unchanged renewals, and losing a gate never clears live effects. */
public final class BlueprintSustainedScripts {
    private record Key(UUID program,UUID target){}
    private record Entry(Key key,CanvasEventProgram program,CanvasScriptSustainedState state,CanvasScriptSustainedState.Proposal proposal,CanvasEventProgram.Evaluation evaluation){}
    private final Map<Key,CanvasScriptSustainedState> states=new HashMap<>();
    private final Set<Key> sampled=new HashSet<>();
    public void begin(){sampled.clear();}
    public void finish(){states.keySet().retainAll(sampled);}
    public void sample(Object source,UUID sourceId,MinecraftServer server,VariableDomain domain,List<CanvasEventProgram> programs,
            UUID target,UUID owner,StudioDataInput.Context input,Supplier<StudioDataInput.Context> fresh,
            long now,long day,LongSupplier clock,LongSupplier dayClock,BooleanSupplier current,CanvasEffectEngine.Holders holders,
            Consumer<List<CanvasEventProgram.Effect>> apply,Consumer<RuntimeException> failed){
        var entries=new ArrayList<Entry>();boolean due=false;
        for(var p:programs){var key=new Key(p.id(),target);sampled.add(key);var state=states.get(key);
            if(state==null){if(states.size()>=4096)throw new IllegalStateException("对象持续代码参与记录超过安全容量");state=new CanvasScriptSustainedState(p);states.put(key,state);}
            var proposal=state.sample(input,p.owner().equals(owner),now,day);due|=proposal!=null||state.due(now);
            entries.add(new Entry(key,p,state,proposal,proposal==null?new CanvasEventProgram.Evaluation(state.current(),List.of()):proposal.evaluation()));
        }
        if(!due)return;
        var trace=ExternalRuleService.captureChanges();
        BlueprintObjectScripts.submit(source,server,()->{
            BooleanSupplier guard=()->current.getAsBoolean()&&entries.stream().allMatch(e->states.get(e.key())==e.state()&&(e.proposal()==null||e.state().current(e.proposal().token()))&&e.program().acceptsTime(dayClock.getAsLong())==e.program().acceptsTime(day));
            var outputs=entries.stream().map(e->new ExternalJavaScriptRuntime.GraphOutput(sourceId,target==null?new UUID(0,0):target,domain,e.program(),e.evaluation(),input,fresh,holders,guard)).toList();
            var future=ExternalJavaScriptRuntime.executeGraph(outputs,guard,resolved->{
                var effects=resolved.stream().flatMap(List::stream).toList();CanvasScriptSustainedState.validate(effects);
                for(var effect:effects)if(effect.nativeStatus()!=null&&com.reality.neoforge.holder.NativeStatusEffects.validate(effect.nativeStatus()).value().isInstantenous())throw new IllegalArgumentException("瞬时药水不能作为持续状态续期");
                try(var cause=ExternalRuleService.resumeChanges(trace)){apply.accept(effects);}
                long tick=clock.getAsLong();for(int i=0;i<entries.size();i++){var e=entries.get(i);if(e.proposal()!=null)e.state().resolve(e.proposal().token(),resolved.get(i),tick);e.state().renewed(tick);}
            });
            var finished=new java.util.concurrent.CompletableFuture<Void>();
            future.whenComplete((unused,error)->{Runnable end=()->{if(error!=null){try{long tick=clock.getAsLong();for(var e:entries){if(e.proposal()!=null)e.state().failed(e.proposal().token(),tick);e.state().retry(tick);}failed.accept(new IllegalStateException(error));}finally{finished.completeExceptionally(error);}}else finished.complete(null);};if(server.isSameThread())end.run();else server.execute(end);});
            BlueprintObjectScripts.await(finished);return false;
        });
    }
}
