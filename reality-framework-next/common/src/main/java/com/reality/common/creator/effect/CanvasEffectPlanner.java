package com.reality.common.creator.effect;

import com.reality.common.creator.content.ObjectStageTarget;
import com.reality.common.creator.media.PlayerMediaTarget;
import com.reality.common.creator.player.PlayerBehaviorTarget;
import com.reality.common.creator.player.PlayerInventoryTarget;
import com.reality.common.creator.player.PlayerDisplayTarget;
import com.reality.common.creator.trigger.CanvasBudgetTarget;
import com.reality.common.creator.trigger.TriggerQuotaTarget;
import com.reality.core.creator.content.CanvasObjectStage;
import com.reality.core.creator.effect.CanvasNativeAttributes;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.rule.CanvasWorldAction;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasTriggerQuota;

import com.reality.core.holder.VariableHolder;
import com.reality.core.holder.TemporaryModifier;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import java.util.*;
import java.util.function.Function;
import com.reality.common.creator.effect.CanvasEffectEngine.Write;
import com.reality.common.creator.effect.CanvasEffectEngine.Holders;

/** Per-event planning state. Produces a complete plan without committing any writes. */
final class CanvasEffectPlanner {
    private record Key(com.reality.core.holder.HolderType type, String holder, String variable) {}
    private final Holders holders;
    private final Function<VariableId, Optional<VariableDefinition>> definitions;
    private final LinkedHashMap<Key,List<CanvasEventProgram.Effect>> effects = new LinkedHashMap<>();
    private final HashMap<Key,VariableHolder> resolved = new HashMap<>();
    private final LinkedHashMap<Key,List<CanvasEventProgram.Effect>> statuses = new LinkedHashMap<>();
    private final HashMap<Key,VariableHolder> statusHolders = new HashMap<>();
    private final LinkedHashMap<Key,List<CanvasEventProgram.Effect>> nativeAttributes = new LinkedHashMap<>();
    private final HashMap<Key,VariableHolder> attributeHolders = new HashMap<>();
    private final LinkedHashMap<Key,List<CanvasEventProgram.Effect>> nativeStatuses = new LinkedHashMap<>();
    private final HashMap<Key,VariableHolder> nativeHolders = new HashMap<>();
    private final LinkedHashMap<String,List<CanvasEventProgram.Effect>> timing = new LinkedHashMap<>();
    private final HashMap<String,CanvasBudgetTarget> timingTargets = new HashMap<>();
    private final ArrayList<CanvasEventProgram.Effect> worldActions = new ArrayList<>();
    private final LinkedHashMap<Key,List<CanvasEventProgram.Effect>> media = new LinkedHashMap<>();
    private final HashMap<Key,VariableHolder> mediaHolders = new HashMap<>();
    private final LinkedHashMap<Key,List<CanvasEventProgram.Effect>> stages = new LinkedHashMap<>();
    private final HashMap<Key,ObjectStageTarget> stageTargets = new HashMap<>();
    private final LinkedHashMap<String,List<CanvasEventProgram.Effect>> quotas = new LinkedHashMap<>();
    private final HashMap<String,TriggerQuotaTarget.Account> quotaAccounts = new HashMap<>();
    private final LinkedHashMap<Key,List<CanvasEventProgram.Effect>> displays = new LinkedHashMap<>();
    private final HashMap<Key,VariableHolder> displayHolders = new HashMap<>();
    private final LinkedHashMap<Key,List<CanvasEventProgram.Effect>> behaviors = new LinkedHashMap<>();
    private final HashMap<Key,VariableHolder> behaviorHolders = new HashMap<>();
    private final LinkedHashMap<Key,List<CanvasEventProgram.Effect>> inventories = new LinkedHashMap<>();
    private final HashMap<Key,VariableHolder> inventoryHolders = new HashMap<>();

    CanvasEffectPlanner(Holders holders, Function<VariableId, Optional<VariableDefinition>> definitions) {
        this.holders = holders;
        this.definitions = definitions;
    }

    List<Write> plan(List<CanvasEventProgram.Effect> collected) {
        collect(collected);
        var writes = new ArrayList<Write>();
        planStages(writes);
        planQuotas(writes);
        planTiming(writes);
        planValues(writes);
        planStatuses(writes);
        planNativeStatuses(writes);
        planWorld(writes);
        planDisplays(writes);
        planBehaviors(writes);
        planInventories(writes);
        planMedia(writes);
        planNativeAttributes(writes);
        writes.addAll(rotations);
        return List.copyOf(writes);
    }

    private void collect(List<CanvasEventProgram.Effect> collected) {
        var recipients = new CanvasEffectRecipients(holders);
        for (var effect : CanvasEffectSelection.unique(collected)) {
            for (var receiver : recipients.resolve(effect)) {
                collect(effect, receiver);
            }
        }
    }

    private final List<Write> rotations = new ArrayList<>();

    private void collect(CanvasEventProgram.Effect effect, Holders receiver) {
            if (effect.rotation() != null) {
                var holder = receiver.resolve(effect.subject());
                if (!(holder instanceof PlayerRotationTarget player)) throw new IllegalArgumentException("转向需要实际触发玩家");
                var change = player.planRotation(effect.rotation());
                rotations.add(new Write(holder,null,null,null,null,null,List.of(),null,false,change,null));
                return;
            }
            if(effect.operation().equals("object_stage")){
                var holder=receiver.resolve(effect.subject());if(!(holder instanceof ObjectStageTarget target))throw new IllegalArgumentException("事件缺少可切换阶段的实际对象");
                effect.target().require(holder.type());
                var stage=CanvasObjectStage.parse(effect.variable());var key=new Key(holder.type(),holder.holderId(),stage.flow().toString());
                stages.computeIfAbsent(key,k->new ArrayList<>()).add(effect);stageTargets.putIfAbsent(key,target);return;
            }
            if(effect.quotaAction()){
                var holder=receiver.resolve(effect.subject());if(!(holder instanceof TriggerQuotaTarget target))throw new IllegalArgumentException("触发次数缺少实际玩家或世界来源");
                var account=target.triggerQuota(CanvasTriggerQuota.parse(effect.variable()));quotaAccounts.putIfAbsent(account.identity(),account);quotas.computeIfAbsent(account.identity(),k->new ArrayList<>()).add(effect);return;
            }
            if(effect.mediaAction()!=null){var holder=receiver.resolve(effect.subject());if(!(holder instanceof PlayerMediaTarget))throw new IllegalArgumentException("媒体播放缺少实际玩家");var key=new Key(holder.type(),holder.holderId(),"");mediaHolders.putIfAbsent(key,holder);media.computeIfAbsent(key,k->new ArrayList<>()).add(effect);return;}
            if(effect.inventoryAction()!=null){var holder=receiver.resolve(effect.subject());if(!(holder instanceof PlayerInventoryTarget))throw new IllegalArgumentException("背包切换缺少实际玩家");var key=new Key(holder.type(),holder.holderId(),"");inventoryHolders.put(key,holder);inventories.computeIfAbsent(key,k->new ArrayList<>()).add(effect);return;}
            if(effect.behaviorAction()!=null){var holder=receiver.resolve(effect.subject());if(!(holder instanceof PlayerBehaviorTarget))throw new IllegalArgumentException("定时行为缺少实际玩家");var key=new Key(holder.type(),holder.holderId(),"");behaviorHolders.put(key,holder);behaviors.computeIfAbsent(key,k->new ArrayList<>()).add(effect);return;}
            if(effect.displayAction()!=null){var holder=receiver.resolve(effect.subject());if(!(holder instanceof PlayerDisplayTarget))throw new IllegalArgumentException("事件显示缺少实际玩家");var key=new Key(holder.type(),holder.holderId(),"");displayHolders.put(key,holder);displays.computeIfAbsent(key,k->new ArrayList<>()).add(effect);return;}
            if(effect.worldAction()!=null){worldActions.add(effect);return;}
            if(effect.timingValue()){
                var target=receiver.budget(effect.subject(),VariableId.parse(effect.variable()));
                if(target==null)throw new IllegalArgumentException("当前对象没有绑定此计时数值或缺少其实际玩家："+effect.variable());
                timingTargets.putIfAbsent(target.identity(),target);timing.computeIfAbsent(target.identity(),k->new ArrayList<>()).add(effect);return;
            }
            if(effect.nativeAttribute()){var holder=receiver.nativeTarget(effect.subject());if(!(holder instanceof NativeAttributeTarget))throw new IllegalArgumentException("事件缺少可修改原版属性的实际生物目标："+effect.subject());var key=new Key(holder.type(),holder.holderId(),"");attributeHolders.putIfAbsent(key,holder);nativeAttributes.computeIfAbsent(key,k->new ArrayList<>()).add(effect);return;}
            if(effect.nativeStatus()!=null){var holder=receiver.nativeTarget(effect.subject());if(!(holder instanceof NativeStatusTarget))throw new IllegalArgumentException("事件缺少可接受药水状态的生物目标："+effect.subject());var key=new Key(holder.type(),holder.holderId(),effect.nativeStatus().id());nativeHolders.putIfAbsent(key,holder);nativeStatuses.computeIfAbsent(key,k->new ArrayList<>()).add(effect);return;}
            var holder=receiver.resolve(effect.subject());if(holder==null)throw new IllegalArgumentException("事件缺少目标："+effect.subject());effect.target().require(holder.type());
            if(effect.status()!=null){var key=new Key(holder.type(),holder.holderId(),effect.status().id());statusHolders.putIfAbsent(key,holder);statuses.computeIfAbsent(key,k->new ArrayList<>()).add(effect);return;}
            var key=new Key(holder.type(),holder.holderId(),effect.variable());resolved.putIfAbsent(key,holder);effects.computeIfAbsent(key,k->new ArrayList<>()).add(effect);
    }

    private void planStages(List<Write> writes) {
        for(var entry:stages.entrySet()){
            var group=entry.getValue();int priority=group.stream().mapToInt(CanvasEventProgram.Effect::priority).max().orElseThrow();
            var top=group.stream().filter(e->e.priority()==priority).toList();var chosen=top.getFirst();
            if(top.stream().anyMatch(e->!e.variable().equals(chosen.variable())))throw new IllegalArgumentException("同优先级对象变化冲突");
            var change=stageTargets.get(entry.getKey()).planObjectStage(CanvasObjectStage.parse(chosen.variable()));
            writes.add(new Write(null,null,null,null,null,null,List.of(),null,false,change,null));
        }
    }

    private void planQuotas(List<Write> writes) {
        for(var entry:quotas.entrySet()){
            var group=entry.getValue();boolean consume=group.stream().anyMatch(e->e.operation().equals("quota_use")),full=group.stream().anyMatch(e->e.operation().equals("quota_reset"));
            long restored=group.stream().filter(e->e.operation().equals("quota_restore")).mapToLong(e->(long)e.value()).sum();
            var change=quotaAccounts.get(entry.getKey()).plan(consume,(int)Math.min(Integer.MAX_VALUE,restored),full);
            writes.add(new Write(null,null,null,null,null,null,List.of(),null,false,change,null));
        }
    }

    private void planTiming(List<Write> writes) {
        for(var entry:timing.entrySet()){
            var group=entry.getValue();String operation;double value;
            if(group.stream().allMatch(e->e.operation().equals("add"))){
                operation="add";value=group.stream().map(e->java.math.BigDecimal.valueOf(e.value())).reduce(java.math.BigDecimal.ZERO,java.math.BigDecimal::add).doubleValue();
                if(!Double.isFinite(value))throw new IllegalArgumentException("计时数值增量溢出");
            }else{
                int priority=group.stream().mapToInt(CanvasEventProgram.Effect::priority).max().orElseThrow();
                var top=group.stream().filter(e->e.priority()==priority).toList();var first=top.getFirst();
                if(top.stream().anyMatch(e->!e.operation().equals(first.operation())||Double.compare(e.value(),first.value())!=0))throw new IllegalArgumentException("同优先级计时效果冲突："+first.variable());
                operation=first.operation();value=first.value();
            }
            writes.add(new Write(null,null,null,null,null,null,List.of(),null,false,null,timingTargets.get(entry.getKey()).plan(operation,value)));
        }
    }

    private void planValues(List<Write> writes) {
        for(var entry:effects.entrySet()){
            var key=entry.getKey();var group=entry.getValue();var holder=resolved.get(key);
            var id=VariableId.parse(key.variable());var definition=definitions.apply(id).orElseThrow(()->new IllegalArgumentException("缺少数值定义："+id));definition.domain().require(holder.type());
            var raw=holder.getRaw(id);Double before=raw.isPresent()?raw.getAsDouble():null,after=before;
            String beforeSource=holder.grantSource(id),afterSource=beforeSource;
            List<CanvasEventProgram.Effect> chosen;
            if(group.stream().allMatch(e->e.operation().equals("add")))chosen=group;
            else{int priority=group.stream().mapToInt(CanvasEventProgram.Effect::priority).max().orElseThrow();var top=group.stream().filter(e->e.priority()==priority).toList();var first=top.getFirst();
                if(top.stream().anyMatch(e->!e.operation().equals(first.operation())||Double.compare(e.value(),first.value())!=0||!Objects.equals(e.grantSource(),first.grantSource())))throw new IllegalArgumentException("同优先级效果冲突："+id);chosen=List.of(first);}
            for(var effect:chosen){switch(effect.operation()){
                case "remove"->{after=null;afterSource=null;}
                case "revoke"->{if(Objects.equals(effect.grantSource(),afterSource)){after=null;afterSource=null;}}
                case "grant"->{if(after==null){after=definition.set(effect.value());afterSource=effect.grantSource();}}
                case "set"->{if(after==null)throw new IllegalArgumentException("尚未绑定数值："+id);after=definition.set(effect.value());}
                case "add"->{if(after==null)throw new IllegalArgumentException("尚未绑定数值："+id);if(!Double.isFinite(after+effect.value()))throw new IllegalArgumentException("数值计算溢出");after=definition.add(after,effect.value());}
                default->throw new IllegalArgumentException("未知效果");
            }}
            if(!Objects.equals(before,after)||!Objects.equals(beforeSource,afterSource))writes.add(new Write(holder,id,before,after,beforeSource,afterSource));
        }
    }

    private void planStatuses(List<Write> writes) {
        var nextStatuses=new LinkedHashMap<Key,TreeMap<String,TemporaryModifier>>();var changedHolders=new HashMap<Key,VariableHolder>();
        for(var entry:statuses.entrySet()){
            var holder=statusHolders.get(entry.getKey());var holderKey=new Key(holder.type(),holder.holderId(),"");
            changedHolders.putIfAbsent(holderKey,holder);
            var next=nextStatuses.computeIfAbsent(holderKey,k->{var result=new TreeMap<String,TemporaryModifier>();for(var m:holder.modifiers())if(m.expiresAt()>holder.gameTime())result.put(m.id(),m);return result;});
            var group=entry.getValue();int priority=group.stream().mapToInt(CanvasEventProgram.Effect::priority).max().orElseThrow();var top=group.stream().filter(e->e.priority()==priority).toList();var effect=top.getFirst();
            if(top.stream().anyMatch(e->!e.variable().equals(effect.variable())||Double.compare(e.value(),effect.value())!=0||e.status().duration()!=effect.status().duration()||e.status().enabled()!=effect.status().enabled()))throw new IllegalArgumentException("同优先级状态冲突："+effect.status().id());
            var id=VariableId.parse(effect.variable());var definition=definitions.apply(id).orElseThrow(()->new IllegalArgumentException("缺少数值定义："+id));definition.domain().require(holder.type());
            boolean removed=writes.stream().anyMatch(w->w.holder()!=null&&sameHolder(w.holder(),holder)&&w.variable().equals(id)&&w.after()==null);
            if(effect.status().enabled()){
                if(holder.getRaw(id).isEmpty()||removed)throw new IllegalArgumentException("状态需要已绑定数值："+id);
                next.put(effect.status().id(),new TemporaryModifier(effect.status().id(),id.toString(),effect.value(),Math.addExact(holder.gameTime(),effect.status().duration()),holders.statusSource(),effect.status().presentation()));
            }else next.remove(effect.status().id());
        }
        for(var entry:nextStatuses.entrySet()){
            var holder=changedHolders.get(entry.getKey());var next=entry.getValue();
            for(var w:writes)if(w.holder()!=null&&sameHolder(w.holder(),holder)&&w.after()==null)next.values().removeIf(m->m.variable().equals(w.variable().toString()));
            var after=List.copyOf(next.values());if(!holder.modifiers().equals(after))writes.add(new Write(holder,null,null,null,null,null,holder.modifiers(),after,true));
        }
    }

    private void planNativeStatuses(List<Write> writes) {
        // Native changes commit last, after every numerical output has validated successfully.
        for(var entry:nativeStatuses.entrySet()){
            var holder=nativeHolders.get(entry.getKey());var group=entry.getValue();int priority=group.stream().mapToInt(CanvasEventProgram.Effect::priority).max().orElseThrow();
            var top=group.stream().filter(e->e.priority()==priority).map(CanvasEventProgram.Effect::nativeStatus).toList();
            if(top.stream().anyMatch(s->s.enabled()!=top.getFirst().enabled()))throw new IllegalArgumentException("同优先级同时添加与清除药水状态："+entry.getKey().variable());
            // Cosmetic metadata must not turn one native grant into duplicate hook invocations.
            var unique=new LinkedHashMap<List<Object>,CanvasEventProgram.NativeStatus>();for(var s:top)unique.putIfAbsent(List.of(s.id(),s.duration(),s.level(),s.enabled()),s);
            var ordered=unique.values().stream().sorted(Comparator.comparingInt(CanvasEventProgram.NativeStatus::level).thenComparing(Comparator.comparingInt(CanvasEventProgram.NativeStatus::duration).reversed())).toList();
            writes.add(new Write(holder,null,null,null,null,null,holder.modifiers(),null,false,((NativeStatusTarget)holder).planNativeStatus(ordered,holders.resolve(new StudioDataInput.Subject(VariableDomain.PLAYER,StudioDataInput.Role.ACTOR)),holders.statusSource())));
        }
    }

    private void planWorld(List<Write> writes) {
        if(!worldActions.isEmpty()){
            var holder=holders.resolve(new StudioDataInput.Subject(VariableDomain.WORLD,null));
            if(!(holder instanceof WorldActionTarget target))throw new IllegalArgumentException("当前环境不支持世界设置输出");
            for(var change:target.planWorldActions(CanvasWorldAction.resolve(worldActions)))writes.add(new Write(holder,null,null,null,null,null,List.of(),null,false,change,null));
        }
    }

    private void planDisplays(List<Write> writes) {
        for(var entry:displays.entrySet()){var holder=displayHolders.get(entry.getKey());writes.add(new Write(holder,null,null,null,null,null,List.of(),null,false,((PlayerDisplayTarget)holder).planPlayerDisplays(List.copyOf(entry.getValue()),holders.statusSource()),null));}
    }

    private void planInventories(List<Write> writes){
        for(var entry:inventories.entrySet()){var holder=inventoryHolders.get(entry.getKey());writes.add(new Write(holder,null,null,null,null,null,List.of(),null,false,((PlayerInventoryTarget)holder).planPlayerInventory(List.copyOf(entry.getValue()),holders.statusSource()),null));}
    }

    private void planBehaviors(List<Write> writes) {
        for(var entry:behaviors.entrySet()){var holder=behaviorHolders.get(entry.getKey());writes.add(new Write(holder,null,null,null,null,null,List.of(),null,false,((PlayerBehaviorTarget)holder).planPlayerBehaviors(List.copyOf(entry.getValue()),holders.statusSource()),null));}
    }

    private void planMedia(List<Write> writes) {
        for(var entry:media.entrySet()){var holder=mediaHolders.get(entry.getKey());writes.add(new Write(holder,null,null,null,null,null,List.of(),null,false,((PlayerMediaTarget)holder).planMedia(List.copyOf(entry.getValue()),holders.statusSource()),null));}
    }

    private void planNativeAttributes(List<Write> writes) {
        // One-shot health actions are last; validate all recipient plans before mutating any.
        for(var entry:nativeAttributes.entrySet()){var holder=attributeHolders.get(entry.getKey());var actions=CanvasNativeAttributes.resolve(entry.getValue());writes.add(new Write(holder,null,null,null,null,null,List.of(),null,false,((NativeAttributeTarget)holder).planNativeAttributes(actions,holders.statusSource()),null));}
    }

    private static boolean sameHolder(VariableHolder a, VariableHolder b) {
        return a.type() == b.type() && a.holderId().equals(b.holderId());
    }
}
