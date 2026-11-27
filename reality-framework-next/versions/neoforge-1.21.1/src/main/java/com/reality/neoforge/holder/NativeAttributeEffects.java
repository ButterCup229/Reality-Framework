package com.reality.neoforge.holder;

import com.reality.common.creator.effect.ReversibleChange;
import com.reality.core.creator.effect.CanvasNativeAttributes;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import java.util.*;

/** Permanent or timed base-attribute changes; native hurt/heal remain one-shot actions. */
public final class NativeAttributeEffects {
    // 属性增减是基础值的绝对增量，不是百分比；先校验整组结果，再由效果事务提交。
    // 原生 hurt/heal 可能触发死亡和第三方事件，恢复基础属性不能被解释为撤销所有这些副作用。
    static final Map<String,Holder<Attribute>> ATTRIBUTES=Map.ofEntries(
            Map.entry("max_health",Attributes.MAX_HEALTH),Map.entry("attack_damage",Attributes.ATTACK_DAMAGE),
            Map.entry("attack_speed",Attributes.ATTACK_SPEED),Map.entry("armor",Attributes.ARMOR),
            Map.entry("armor_toughness",Attributes.ARMOR_TOUGHNESS),Map.entry("knockback_resistance",Attributes.KNOCKBACK_RESISTANCE),
            Map.entry("entity_interaction_range",Attributes.ENTITY_INTERACTION_RANGE),Map.entry("block_interaction_range",Attributes.BLOCK_INTERACTION_RANGE),
            Map.entry("movement_speed",Attributes.MOVEMENT_SPEED),Map.entry("block_break_speed",Attributes.BLOCK_BREAK_SPEED));
    public static ReversibleChange plan(Entity entity,List<CanvasNativeAttributes.Action> actions){return plan(entity,actions,null);}
    public static ReversibleChange plan(Entity entity,List<CanvasNativeAttributes.Action> actions,com.reality.core.holder.RuleEffectSource source){
        if(!(entity instanceof LivingEntity target)||target.level().isClientSide()||!target.isAlive()||target.isRemoved())throw new IllegalArgumentException("属性效果需要仍存活、已加载的服务端玩家／生物");
        var attributes=new ArrayList<CanvasNativeAttributes.Action>();var life=new ArrayList<CanvasNativeAttributes.Action>();
        var food=new ArrayList<CanvasNativeAttributes.Action>();
        for(var a:actions){
            CanvasNativeAttributes.validate(a.operation(),a.attribute(),a.value());
            if(a.operation().startsWith("food_")){if(!(target instanceof net.minecraft.world.entity.player.Player))throw new IllegalArgumentException("饥饿度只能修改玩家");food.add(a);continue;}
            if(a.operation().equals("damage")||a.operation().equals("heal")){life.add(a);continue;}
            attributes.add(a);
        }
        var attributeChange=TimedNativeAttributes.plan(target,attributes,source);
        return new ReversibleChange(){
            boolean applied,nativeAttempted;float healthBefore,saturationBefore;int foodBefore;
            public void apply(){
                if(target.getServer()==null||!target.getServer().isSameThread()||!target.isAlive()||target.isRemoved())throw new IllegalStateException("属性目标已离开或不可用");
                healthBefore=target.getHealth();
                if(!food.isEmpty()){var data=((net.minecraft.world.entity.player.Player)target).getFoodData();foodBefore=data.getFoodLevel();saturationBefore=data.getSaturationLevel();}
                applied=true;
                attributeChange.apply();
                // Existing form rules retain their own modifiers and precedence over this baseline.
                if(target instanceof net.minecraft.server.level.ServerPlayer player&&!attributes.isEmpty())com.reality.neoforge.creator.player.PlayerObjectRuntime.update(player);
                if(target.getHealth()>target.getMaxHealth())target.setHealth(target.getMaxHealth());
                for(var a:food){var data=((net.minecraft.world.entity.player.Player)target).getFoodData();int next=(int)Math.clamp(a.operation().equals("food_set")?a.value():data.getFoodLevel()+a.value(),0,20);data.setFoodLevel(next);data.setSaturation(Math.min(data.getSaturationLevel(),next));}
                for(var a:life){
                    nativeAttempted=true;
                    if(a.operation().equals("damage"))target.hurt(target.damageSources().generic(),(float)a.value());
                    else target.heal((float)a.value());
                }
            }
            public void restore(){
                if(!applied)return;
                attributeChange.restore();
                if(target instanceof net.minecraft.server.level.ServerPlayer player&&!attributes.isEmpty())com.reality.neoforge.creator.player.PlayerObjectRuntime.update(player);
                // Hurt/heal hooks can kill, drop inventory or invoke third-party rules. Never
                // resurrect or replay them under the claim that restoring HP undoes the event.
                if(!food.isEmpty()){var data=((net.minecraft.world.entity.player.Player)target).getFoodData();data.setFoodLevel(foodBefore);data.setSaturation(saturationBefore);}
                if(nativeAttempted)throw new IllegalStateException("生命事件已提交：第三方回调／死亡副作用无法回滚，禁止自动重放本次效果");
                target.setHealth(Math.min(healthBefore,target.getMaxHealth()));
            }
        };
    }
    private NativeAttributeEffects(){}
}
