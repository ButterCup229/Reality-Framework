package com.reality.neoforge.holder;

import com.reality.common.creator.effect.ReversibleChange;
import com.reality.core.creator.effect.CanvasNativeAttributes;
import com.reality.core.creator.effect.TimedAttributeState;
import com.reality.core.holder.RuleEffectSource;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import net.minecraft.nbt.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import java.util.*;

/** Attribute base and its recovery ledger are saved together in the recipient's native NBT. */
@net.neoforged.fml.common.EventBusSubscriber(modid="reality")
public final class TimedNativeAttributes {
    static final String KEY="reality:timed_attributes";
    private static long nextWarning;
    private record Write(String key,AttributeInstance attribute,double before,TimedAttributeState after){}
    static ReversibleChange plan(LivingEntity target,List<CanvasNativeAttributes.Action> actions,RuleEffectSource source){
        CompoundTag before=target.getPersistentData().contains(KEY)?target.getPersistentData().getCompound(KEY).copy():null;
        var document=before==null?new CompoundTag():before.copy();
        var writes=new LinkedHashMap<String,Write>();
        for(var action:actions){
            var attribute=target.getAttribute(NativeAttributeEffects.ATTRIBUTES.get(action.attribute()));
            if(attribute==null)throw new IllegalArgumentException("此目标没有原版属性："+action.attribute());
            var previous=writes.get(action.attribute());
            var state=previous!=null?previous.after():read(document,action.attribute(),attribute.getBaseValue());
            state=state.advance(CanvasNativeAttributes.ATTRIBUTES.get(action.attribute()),ExternalRuleService::statusSourceActive,false).add(action,source);
            writes.put(action.attribute(),new Write(action.attribute(),attribute,previous==null?attribute.getBaseValue():previous.before(),state));
            put(document,action.attribute(),state);
        }
        return new ReversibleChange(){
            boolean attempted;
            public void apply(){
                if(!Objects.equals(before,snapshot(target)))throw new IllegalStateException("提交前限时属性记录已改变");
                for(var write:writes.values())if(Double.compare(write.attribute().getBaseValue(),write.before())!=0)throw new IllegalStateException("提交前基础属性已改变");
                attempted=true;
                for(var write:writes.values())write.attribute().setBaseValue(write.after().applied());
                install(target,document);
            }
            public void restore(){if(!attempted)return;for(var write:writes.values())write.attribute().setBaseValue(write.before());install(target,before);}
        };
    }
    static CompoundTag snapshot(LivingEntity target){return target.getPersistentData().contains(KEY)?target.getPersistentData().getCompound(KEY).copy():null;}
    private static TimedAttributeState read(CompoundTag root,String key,double actual){
        if(!root.contains(key))return TimedAttributeState.baseline(actual);
        var entry=root.getCompound(key);
        if(entry.getInt("format")!=1||!entry.contains("base",Tag.TAG_DOUBLE)||!entry.contains("applied",Tag.TAG_DOUBLE)||!entry.contains("layers",Tag.TAG_LIST))throw new IllegalArgumentException("限时属性记录损坏，保留原记录");
        var list=entry.getList("layers",Tag.TAG_COMPOUND);
        if(list.isEmpty()||list.size()>64)throw new IllegalArgumentException("限时属性层为空或过多");
        var layers=new ArrayList<TimedAttributeState.Layer>();
        for(var raw:list){var layer=(CompoundTag)raw;RuleEffectSource source=null;
            if(!layer.contains("key",Tag.TAG_STRING)||!layer.contains("operation",Tag.TAG_STRING)||!layer.contains("value",Tag.TAG_DOUBLE)||!layer.contains("remaining",Tag.TAG_INT))throw new IllegalArgumentException("限时属性层字段损坏");
            if(layer.contains("rule")){if(!layer.hasUUID("rule")||!layer.contains("generation",Tag.TAG_LONG))throw new IllegalArgumentException("限时属性来源损坏");source=new RuleEffectSource(layer.getUUID("rule"),layer.getLong("generation"));}
            layers.add(new TimedAttributeState.Layer(layer.getString("key"),layer.getString("operation"),layer.getDouble("value"),layer.getInt("remaining"),source));
        }
        return new TimedAttributeState(entry.getDouble("base"),entry.getDouble("applied"),layers).reconcile(actual);
    }
    private static void put(CompoundTag root,String key,TimedAttributeState state){
        if(state.layers().isEmpty()){root.remove(key);return;}
        var entry=new CompoundTag();entry.putInt("format",1);entry.putDouble("base",state.base());entry.putDouble("applied",state.applied());var list=new ListTag();
        for(var layer:state.layers()){
            var row=new CompoundTag();row.putString("key",layer.key());row.putString("operation",layer.operation());row.putDouble("value",layer.value());row.putInt("remaining",layer.remaining());
            if(layer.source()!=null){row.putUUID("rule",layer.source().rule());row.putLong("generation",layer.source().generation());}list.add(row);
        }
        entry.put("layers",list);root.put(key,entry);
    }
    private static void install(LivingEntity target,CompoundTag value){if(value==null||value.isEmpty())target.getPersistentData().remove(KEY);else target.getPersistentData().put(KEY,value.copy());}
    /** Main-thread explicit clear restores only bases still owned by our timed ledger. */
    public static ReversibleChange planClear(LivingEntity target){
        var root=snapshot(target);var actions=new ArrayList<CanvasNativeAttributes.Action>();
        if(root!=null)for(String key:root.getAllKeys()){
            var holder=NativeAttributeEffects.ATTRIBUTES.get(key);
            var attribute=holder==null?null:target.getAttribute(holder);
            if(attribute==null)throw new IllegalArgumentException("无法清理未知限时属性："+key);
            actions.add(new CanvasNativeAttributes.Action("attribute_set",key,read(root,key,attribute.getBaseValue()).base()));
        }
        return plan(target,actions,null);
    }

    /** Explicit admin reset uses registered player defaults, retaining equipment/mod modifiers.
     * It intentionally discards our ledger, including damaged rows; it never guesses old values. */
    public static void resetPlayer(net.minecraft.server.level.ServerPlayer player){
        var defaults=net.minecraft.world.entity.ai.attributes.DefaultAttributes.getSupplier(net.minecraft.world.entity.EntityType.PLAYER);
        var writes=new LinkedHashMap<AttributeInstance,Double>();
        for(var holder:NativeAttributeEffects.ATTRIBUTES.values()){
            var attribute=player.getAttribute(holder);
            if(attribute!=null)writes.put(attribute,defaults.getBaseValue(holder));
        }
        writes.forEach(AttributeInstance::setBaseValue);install(player,null);
    }

    /** Vanilla copies attribute bases when replacing a player, but not this recovery ledger.
     * Keep timers on non-death replacement; death drops the timed layer and restores its base. */
    @net.neoforged.bus.api.SubscribeEvent
    public static void cloned(net.neoforged.neoforge.event.entity.player.PlayerEvent.Clone event){
        if(!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer target))return;
        var original=event.getOriginal();var root=snapshot(original);if(root==null)return;
        var retained=new CompoundTag();
        for(String key:root.getAllKeys()){
            var holder=NativeAttributeEffects.ATTRIBUTES.get(key);
            var before=holder==null?null:original.getAttribute(holder);var after=holder==null?null:target.getAttribute(holder);
            if(before==null||after==null||Double.compare(before.getBaseValue(),after.getBaseValue())!=0)continue;
            try{
                var state=read(root,key,before.getBaseValue());
                if(event.isWasDeath())after.setBaseValue(state.base());else put(retained,key,state);
            }catch(RuntimeException error){
                // Carry damaged records forward for diagnosis instead of silently losing recovery data.
                retained.put(key,root.get(key).copy());
                com.reality.neoforge.RealityMod.LOGGER.warn("玩家替换时限时属性记录损坏，保留原记录",error);
            }
        }
        install(target,retained);
        if(target.getHealth()>target.getMaxHealth())target.setHealth(target.getMaxHealth());
    }
    public static void tick(LivingEntity target){update(target,true);}
    public static void retain(LivingEntity target){update(target,false);}
    private static void update(LivingEntity target,boolean tick){
        if(target.level().isClientSide()||!target.getPersistentData().contains(KEY)||!target.isAlive())return;
        try{
            var next=target.getPersistentData().getCompound(KEY).copy();var writes=new ArrayList<Write>();
            for(String key:List.copyOf(next.getAllKeys())){
                var holder=NativeAttributeEffects.ATTRIBUTES.get(key);if(holder==null)throw new IllegalArgumentException("未知限时属性："+key);
                var attribute=target.getAttribute(holder);if(attribute==null)throw new IllegalArgumentException("目标已不具备属性："+key);
                var state=read(next,key,attribute.getBaseValue()).advance(CanvasNativeAttributes.ATTRIBUTES.get(key),ExternalRuleService::statusSourceActive,tick);
                put(next,key,state);writes.add(new Write(key,attribute,attribute.getBaseValue(),state));
            }
            boolean changed=false;
            for(var write:writes)if(Double.compare(write.before(),write.after().applied())!=0){write.attribute().setBaseValue(write.after().applied());changed=true;}
            install(target,next);
            if(changed){
                if(target instanceof net.minecraft.server.level.ServerPlayer player)com.reality.neoforge.creator.player.PlayerObjectRuntime.update(player);
                if(target.getHealth()>target.getMaxHealth())target.setHealth(target.getMaxHealth());
            }
        }catch(RuntimeException error){long now=target.level().getGameTime();if(now>=nextWarning){nextWarning=now+200;com.reality.neoforge.RealityMod.LOGGER.warn("限时属性更新失败，保留原记录；不会猜测恢复值",error);}}
    }
    private TimedNativeAttributes(){}
}
