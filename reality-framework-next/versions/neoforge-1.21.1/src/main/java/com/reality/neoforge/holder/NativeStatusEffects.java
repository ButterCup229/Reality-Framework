package com.reality.neoforge.holder;

import com.reality.common.creator.effect.NativeStatusTarget;
import com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus;
import com.reality.core.creator.content.ItemBlueprint;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import java.util.List;
import java.util.Objects;

/** Delegate merge, ticking, persistence, attribute changes and networking to the native engine. */
public final class NativeStatusEffects {
    public static Holder<MobEffect> validate(NativeStatus status){
        var id=ResourceLocation.parse(status.id());
        var effect=BuiltInRegistries.MOB_EFFECT.getHolder(id).orElseThrow(()->new IllegalArgumentException("游戏未注册药水效果："+id));
        if(status.enabled()&&effect.value().isInstantenous()&&status.duration()!=1)throw new IllegalArgumentException("瞬时药水效果请设置持续 1 tick，避免每 tick 重复治疗或伤害："+id);
        return effect;
    }
    public static void validate(ItemBlueprint item){for(var p:item.events())for(var n:p.nodes())if(n.effect()!=null&&n.effect().nativeStatus()!=null)validate(n.effect().nativeStatus());}
    private static CompoundTag snapshot(LivingEntity target,Holder<MobEffect> effect){var current=target.getEffect(effect);return current==null?null:(CompoundTag)current.save();}
    static Entity source(com.reality.core.holder.VariableHolder holder){return holder instanceof NeoForgePlayerVariableHolder p?p.nativeEntity():holder instanceof NeoForgeEntityVariableHolder e?e.nativeEntity():null;}
    public static NativeStatusTarget.Change plan(Entity entity,List<NativeStatus> statuses){
        return plan(entity,statuses,null);
    }
    public static NativeStatusTarget.Change plan(Entity entity,List<NativeStatus> statuses,Entity actor){
        return plan(entity,statuses,actor,null);
    }
    public static NativeStatusTarget.Change plan(Entity entity,List<NativeStatus> statuses,Entity actor,com.reality.core.holder.RuleEffectSource source){
        if(!(entity instanceof LivingEntity target)||target.level().isClientSide||target.isRemoved())throw new IllegalArgumentException("药水状态需要已加载的服务端生物");
        if(statuses.isEmpty())throw new IllegalArgumentException("缺少药水状态");
        var first=statuses.getFirst();var effect=validate(first);
        for(var s:statuses){validate(s);com.reality.neoforge.creator.script.ExternalJavaScriptRuntime.validateNativeStatusInCurrentCascade(s);if(!s.id().equals(first.id())||s.enabled()!=first.enabled())throw new IllegalArgumentException("不同药水状态不能作为一组提交");}
        // Copy constructor drops hidden effects. NBT retains the complete native chain and cures.
        var before=snapshot(target,effect);var ownership=NativeRuleStatuses.snapshot(target);float health=target.getHealth(),absorption=target.getAbsorptionAmount();
        return new NativeStatusTarget.Change(){
            boolean attempted,failed;
            public void apply(){
                attempted=true;
                try{
                    if(target.isRemoved())throw new IllegalStateException("药水目标已卸载");
                    if(!first.enabled())target.removeEffect(effect); // Includes every source and hidden weaker instance.
                    else for(var s:statuses)NativeRuleStatuses.add(target,new MobEffectInstance(effect,s.duration(),s.level()-1),actor,source,s.presentation());
                    // A false add result can mean unchanged/hidden, immunity or a mod veto, not an error.
                }catch(RuntimeException error){failed=true;throw error;}
            }
            public void restore(){
                if(!attempted)return;
                NativeRuleStatuses.restore(target,ownership,()->{
                if(!Objects.equals(before,snapshot(target,effect))){
                    if(before==null)target.removeEffect(effect);
                    else {var saved=MobEffectInstance.load(before.copy());if(saved==null)throw new IllegalStateException("无法还原药水状态");target.forceAddEffect(saved,actor);}
                    if(!Objects.equals(before,snapshot(target,effect)))throw new IllegalStateException("其他模组阻止药水状态回滚；禁止自动重放本次效果");
                }
                target.setHealth(health);target.setAbsorptionAmount(absorption);
                });
                // Mod hooks may have arbitrary external side effects. Never claim exact rollback after a hook throws.
                if(failed)throw new IllegalStateException("药水回调异常：状态链已尝试恢复，但第三方副作用无法保证回滚；请人工核对，禁止自动重放");
            }
        };
    }
    private NativeStatusEffects(){}
}
