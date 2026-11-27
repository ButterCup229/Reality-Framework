package com.reality.common.creator.effect;

import com.reality.common.creator.trigger.CanvasBudgetTarget;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.CanvasRandomContext;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasSequenceBudget;
import com.reality.core.holder.VariableHolder;
import com.reality.core.holder.TemporaryModifier;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.core.event.EventType;
import java.util.*;
import java.util.function.Function;
/** Plan all outputs from one event snapshot before writing any holder. */
public final class CanvasEffectEngine {
    public record Write(VariableHolder holder,VariableId variable,Double before,Double after,String beforeSource,String afterSource,List<TemporaryModifier> beforeModifiers,List<TemporaryModifier> afterModifiers,boolean statusOnly,ReversibleChange nativeChange,CanvasBudgetTarget.Change budgetChange){
        public Write(VariableHolder holder,VariableId variable,Double before,Double after,String beforeSource,String afterSource,List<TemporaryModifier> beforeModifiers,List<TemporaryModifier> afterModifiers,boolean statusOnly,NativeStatusTarget.Change nativeChange){this(holder,variable,before,after,beforeSource,afterSource,beforeModifiers,afterModifiers,statusOnly,nativeChange,null);}
        public Write(VariableHolder holder,VariableId variable,Double before,Double after,String beforeSource,String afterSource,List<TemporaryModifier> beforeModifiers,List<TemporaryModifier> afterModifiers,boolean statusOnly){this(holder,variable,before,after,beforeSource,afterSource,beforeModifiers,afterModifiers,statusOnly,null);}
        public Write(VariableHolder holder,VariableId variable,Double before,Double after,String beforeSource,String afterSource){this(holder,variable,before,after,beforeSource,afterSource,holder.modifiers(),null,false);}
        public Write(VariableHolder holder,VariableId variable,Double before,Double after){this(holder,variable,before,after,holder.grantSource(variable),after==null?null:holder.grantSource(variable));}
    }
    @FunctionalInterface public interface Holders {
        VariableHolder resolve(StudioDataInput.Subject subject);
        default com.reality.core.holder.RuleEffectSource statusSource(){return null;}
        default CanvasBudgetTarget budget(StudioDataInput.Subject subject,VariableId id){return null;}
        // Native statuses target a living event recipient, not a numerical variable domain.
        default VariableHolder nativeTarget(StudioDataInput.Subject subject){var holder=resolve(subject);return holder!=null||subject.role()!=StudioDataInput.Role.TARGET?holder:resolve(new StudioDataInput.Subject(subject.domain()==VariableDomain.PLAYER?VariableDomain.ENTITY:VariableDomain.PLAYER,subject.role()));}
    }
    /** Old graphs have a single player/actor; never borrow it for an explicit target or observer. */
    public static Holders legacy(Map<VariableDomain,VariableHolder> holders){return s->s.role()==StudioDataInput.Role.DEFAULT||s.role()==StudioDataInput.Role.ACTOR?holders.get(s.domain()):null;}
    public List<Write> plan(ItemBlueprint item,UUID owner,EventType event,StudioDataInput.Context context,Map<VariableDomain,VariableHolder> holders,Function<VariableId,Optional<VariableDefinition>> definitions){
        // This convenience overload has no authoritative clock. Stateful/gated programs
        // require an explicit runtime filter; never treat a missing time as an open window.
        return plan(item,owner,event,context,holders,definitions,p->p.delay()==null&&p.transition()==null&&p.timeWindow()==null&&p.actionInterval()==null
                &&(event!=EventType.INTERVAL||!p.periodicCombination())&&(p.combination()==null||!p.combination().persistent()));
    }
    public List<Write> plan(ItemBlueprint item,UUID owner,EventType event,StudioDataInput.Context context,Map<VariableDomain,VariableHolder> holders,Function<VariableId,Optional<VariableDefinition>> definitions,java.util.function.Predicate<CanvasEventProgram> filter){
        return planForSubjects(item,owner,event,context,legacy(holders),definitions,filter);
    }
    public List<Write> planForSubjects(ItemBlueprint item,UUID owner,EventType event,StudioDataInput.Context context,Holders holders,Function<VariableId,Optional<VariableDefinition>> definitions,java.util.function.Predicate<CanvasEventProgram> filter){
        var random=new CanvasRandomContext.Batch().wrap(context);
        var collected=new ArrayList<CanvasEventProgram.Effect>();
        for(var program:item.events())if(program.owner().equals(owner)&&program.accepts(event)&&filter.test(program)){
            if(program.id()!=null&&item.budgets().containsKey(program.id())||!CanvasSequenceBudget.of(program).isEmpty())throw new IllegalStateException("物品计时要求需要真实动作与服务端储量，不能通过普通效果规划绕过");
            collected.addAll(program.evaluate(random));
        }
        return planEffectsForSubjects(collected,holders,definitions);
    }
    public List<Write> planEffects(List<CanvasEventProgram.Effect> collected,Map<VariableDomain,VariableHolder> holders,Function<VariableId,Optional<VariableDefinition>> definitions){
        return planEffectsForSubjects(collected,legacy(holders),definitions);
    }
    // 每次规划有独立临时状态，全部接收者和写入校验成功后才允许 apply；收集输出时不改游戏。
    // Holders 必须反映真实事件角色，缺失的目标不能借用 actor 或其他玩家顶替。
    public List<Write> planEffectsForSubjects(List<CanvasEventProgram.Effect> collected, Holders holders,
            Function<VariableId,Optional<VariableDefinition>> definitions) {
        return new CanvasEffectPlanner(holders, definitions).plan(collected);
    }

    public void apply(List<Write> writes) { CanvasEffectTransaction.apply(writes); }
    public void restore(List<Write> writes) { CanvasEffectTransaction.restore(writes); }
}
