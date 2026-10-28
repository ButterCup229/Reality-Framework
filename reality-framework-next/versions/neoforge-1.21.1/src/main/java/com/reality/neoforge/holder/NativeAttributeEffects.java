package com.reality.neoforge.holder;

import com.reality.common.creator.effect.ReversibleChange;
import com.reality.core.creator.effect.CanvasNativeAttributes;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import java.util.*;

/** One-shot base-attribute changes and native hurt/heal calls. No potion or periodic renewal. */
public final class NativeAttributeEffects {
    private static final Map<String,Holder<Attribute>> ATTRIBUTES=Map.ofEntries(
            Map.entry("max_health",Attributes.MAX_HEALTH),Map.entry("attack_damage",Attributes.ATTACK_DAMAGE),
            Map.entry("attack_speed",Attributes.ATTACK_SPEED),Map.entry("armor",Attributes.ARMOR),
            Map.entry("armor_toughness",Attributes.ARMOR_TOUGHNESS),Map.entry("knockback_resistance",Attributes.KNOCKBACK_RESISTANCE),
            Map.entry("entity_interaction_range",Attributes.ENTITY_INTERACTION_RANGE),Map.entry("block_interaction_range",Attributes.BLOCK_INTERACTION_RANGE),
            Map.entry("movement_speed",Attributes.MOVEMENT_SPEED),Map.entry("block_break_speed",Attributes.BLOCK_BREAK_SPEED));
    private record Write(AttributeInstance attribute,double before,double after){}
    public static ReversibleChange plan(Entity entity,List<CanvasNativeAttributes.Action> actions){
        if(!(entity instanceof LivingEntity target)||target.level().isClientSide()||!target.isAlive()||target.isRemoved())throw new IllegalArgumentException("属性效果需要仍存活、已加载的服务端玩家／生物");
        var writes=new ArrayList<Write>();var life=new ArrayList<CanvasNativeAttributes.Action>();
        var food=new ArrayList<CanvasNativeAttributes.Action>();
        for(var a:actions){
            CanvasNativeAttributes.validate(a.operation(),a.attribute(),a.value());
            if(a.operation().startsWith("food_")){if(!(target instanceof net.minecraft.world.entity.player.Player))throw new IllegalArgumentException("饥饿度只能修改玩家");food.add(a);continue;}
            if(a.operation().equals("damage")||a.operation().equals("heal")){life.add(a);continue;}
            var attribute=target.getAttribute(ATTRIBUTES.get(a.attribute()));
            if(attribute==null)throw new IllegalArgumentException("此目标没有原版属性："+a.attribute());
            double before=attribute.getBaseValue(),after=a.operation().equals("attribute_set")?a.value():before+a.value();
            if(!CanvasNativeAttributes.ATTRIBUTES.get(a.attribute()).accepts(after))throw new IllegalArgumentException("修改后属性超出原版范围："+a.attribute()+"；本次未执行");
            writes.add(new Write(attribute,before,after));
        }
        return new ReversibleChange(){
            boolean applied,nativeAttempted;float healthBefore,saturationBefore;int foodBefore;
            public void apply(){
                if(target.getServer()==null||!target.getServer().isSameThread()||!target.isAlive()||target.isRemoved())throw new IllegalStateException("属性目标已离开或不可用");
                for(var w:writes)if(Double.compare(w.attribute().getBaseValue(),w.before())!=0)throw new IllegalStateException("提交前基础属性已改变");
                healthBefore=target.getHealth();
                if(!food.isEmpty()){var data=((net.minecraft.world.entity.player.Player)target).getFoodData();foodBefore=data.getFoodLevel();saturationBefore=data.getSaturationLevel();}
                applied=true;
                for(var w:writes)w.attribute().setBaseValue(w.after());
                // Existing form rules retain their own modifiers and precedence over this baseline.
                if(target instanceof net.minecraft.server.level.ServerPlayer player&&!writes.isEmpty())com.reality.neoforge.creator.player.PlayerObjectRuntime.update(player);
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
                for(var w:writes)w.attribute().setBaseValue(w.before());
                if(target instanceof net.minecraft.server.level.ServerPlayer player&&!writes.isEmpty())com.reality.neoforge.creator.player.PlayerObjectRuntime.update(player);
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
