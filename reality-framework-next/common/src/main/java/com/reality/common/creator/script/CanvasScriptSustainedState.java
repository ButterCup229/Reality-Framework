package com.reality.common.creator.script;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRegion;

import java.util.*;

/** Server-thread cache for asynchronous sustained code. Only dependency changes run
 * the worker; unchanged statuses renew locally. Invalid gates forget future renewal,
 * not the already-applied status. Tokens reject late proposals after a gate change. */
public final class CanvasScriptSustainedState {
    public record Proposal(long token,CanvasEventProgram.Evaluation evaluation){}
    private final CanvasEventProgram program;
    private final List<StudioDataInput> references;
    private final List<CanvasRegion> regions;
    private Object[] inputs;
    private long generation,lastTime=-1,retryAt,nextRenew=Long.MAX_VALUE,evaluations;
    private boolean pending,needsEvaluation;
    private List<CanvasEventProgram.Effect> selected=List.of();
    public CanvasScriptSustainedState(CanvasEventProgram program){
        if(program.event()!=com.reality.core.event.EventType.CONDITION_SUSTAINED)throw new IllegalArgumentException("持续代码缓存需要持续入口");
        this.program=program;references=program.references();regions=program.nodes().stream().map(CanvasEventProgram.Node::region).filter(Objects::nonNull).toList();
    }
    public long evaluations(){return evaluations;}
    public List<CanvasEventProgram.Effect> current(){return selected;}
    private Object[] key(StudioDataInput.Context input,boolean allowed){
        var key=new Object[allowed?1+references.size()*2+regions.size():1];key[0]=allowed;int i=1;
        if(allowed){for(var ref:references){key[i++]=input.available(ref.subject());key[i++]=ref.read(input);}for(var region:regions)key[i++]=region.contains(input);}
        return key;
    }
    public void observe(StudioDataInput.Context input,boolean allowed,long now,long dayTime){
        if(now<0)throw new IllegalArgumentException("游戏时间无效");allowed&=program.acceptsTime(dayTime);
        var key=key(input,allowed);
        if(now<lastTime||!Arrays.equals(inputs,key)){
            generation++;inputs=key;pending=false;selected=List.of();nextRenew=Long.MAX_VALUE;retryAt=now;needsEvaluation=allowed;
        }
        lastTime=now;
    }
    public Proposal sample(StudioDataInput.Context input,boolean allowed,long now,long dayTime){
        observe(input,allowed,now,dayTime);
        if(!needsEvaluation||pending||now<retryAt)return null;
        var evaluation=program.evaluatePlan(input);evaluations++;
        pending=true;needsEvaluation=false;return new Proposal(generation,evaluation);
    }
    public boolean current(long token){return token==generation&&pending;}
    public void resolve(long token,List<CanvasEventProgram.Effect> effects,long now){
        if(!current(token))throw new IllegalStateException("持续代码检查已变化，未续加旧结果");
        validate(effects);
        selected=List.copyOf(effects);pending=false;nextRenew=now;
    }
    public static void validate(List<CanvasEventProgram.Effect> effects){
        for(var e:effects)if(e.status()==null&&e.nativeStatus()==null||e.status()!=null&&!e.status().enabled()||e.nativeStatus()!=null&&!e.nativeStatus().enabled())
            throw new IllegalArgumentException("持续代码只能续加状态，不能直接改值或清除");
    }
    public void failed(long token,long now){if(token==generation){pending=false;needsEvaluation=true;retryAt=Math.addExact(now,20);}}
    public boolean due(long now){return !selected.isEmpty()&&now>=nextRenew;}
    public void renewed(long now){
        long shortest=selected.stream().mapToLong(e->e.nativeStatus()!=null?e.nativeStatus().duration():e.status().duration()).min().orElse(2);
        nextRenew=Math.addExact(now,Math.max(1,shortest/2));
    }
    public void retry(long now){nextRenew=Math.addExact(now,20);}
}
