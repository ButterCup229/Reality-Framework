package com.reality.common.creator.effect;

import com.reality.common.creator.trigger.TriggerQuotaTarget;

import com.reality.core.holder.HolderType;
import com.reality.core.id.VariableId;
import java.util.*;

/** Simultaneous selected players keep private writes; identical world outputs commit just once. */
public final class CanvasEffectBatch {
    private CanvasEffectBatch() {}
    private record WorldKey(String holder,VariableId variable){}
    public static List<CanvasEffectEngine.Write> merge(List<List<CanvasEffectEngine.Write>> batches){
        var result=new ArrayList<CanvasEffectEngine.Write>();
        var world=new LinkedHashMap<WorldKey,CanvasEffectEngine.Write>();
        var nativeWorld=new LinkedHashMap<String,CanvasEffectEngine.Write>();
        var triggerCounts=new LinkedHashMap<String,CanvasEffectEngine.Write>();
        for(var batch:batches)for(var write:batch){
            if(write.nativeChange() instanceof TriggerQuotaTarget.QuotaChange change){
                var previous=triggerCounts.putIfAbsent(change.identity(),write);
                if(previous!=null){var old=(TriggerQuotaTarget.QuotaChange)previous.nativeChange();if(old.before()!=change.before()||old.after()!=change.after())throw new IllegalArgumentException("同次触发产生冲突的次数变更；整批未提交");}
                continue;
            }
            if(write.nativeChange() instanceof WorldActionTarget.Change change){
                var previous=nativeWorld.putIfAbsent(change.channel(),write);
                if(previous!=null){var old=(WorldActionTarget.Change)previous.nativeChange();if(!Objects.equals(old.before(),change.before())||!Objects.equals(old.after(),change.after()))throw new IllegalArgumentException("不同玩家产生冲突的世界设置；整批未提交："+change.channel());}
                continue;
            }
            if(write.holder()==null||write.holder().type()!=HolderType.WORLD){result.add(write);continue;}
            var key=new WorldKey(write.holder().holderId(),write.variable());
            var previous=world.putIfAbsent(key,write);
            if(previous!=null&&(!Objects.equals(previous.before(),write.before())||!Objects.equals(previous.after(),write.after())
                    ||!Objects.equals(previous.beforeSource(),write.beforeSource())||!Objects.equals(previous.afterSource(),write.afterSource())
                    ||!Objects.equals(previous.beforeModifiers(),write.beforeModifiers())||!Objects.equals(previous.afterModifiers(),write.afterModifiers())
                    ||previous.statusOnly()!=write.statusOnly()||!Objects.equals(previous.nativeChange(),write.nativeChange())
                    ||!Objects.equals(previous.budgetChange(),write.budgetChange())))
                throw new IllegalArgumentException("不同玩家产生冲突的世界输出；整批未提交");
        }
        // A sibling plan may keep an old modifier while another player removes its binding.
        // Applying those independent snapshots in order would resurrect an invalid status.
        for(var write:world.values())if(write.variable()!=null&&write.after()==null){
            var statuses=world.get(new WorldKey(write.holder().holderId(),null));
            if(statuses!=null&&statuses.statusOnly()&&statuses.afterModifiers().stream()
                    .anyMatch(m->m.variable().equals(write.variable().toString())))
                throw new IllegalArgumentException("不同玩家的世界输出同时移除数值和保留其状态；整批未提交");
        }
        result.addAll(world.values());result.addAll(nativeWorld.values());result.addAll(triggerCounts.values());return List.copyOf(result);
    }
}
