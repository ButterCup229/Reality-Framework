package com.reality.neoforge.entity;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.EntityResolutionCache;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.holder.TemporaryModifierData;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import java.util.*;

/** Server selection is observer-relative; spawning, movement, health ratio and death are native. */
@EventBusSubscriber(modid=RealityMod.MOD_ID)
public final class BlueprintEntityRuntime {
    public static final String ID="reality:entity_blueprint",INITIALIZED="reality:entity_initialized";
    public record View(EntityBlueprint definition,ItemBlueprint.Resolved selected,EntityBlueprint.Properties properties){}
    private static final EntityResolutionCache SELECTIONS=new EntityResolutionCache(128,128);
    private static final Map<LivingEntity,Long> WARNINGS=new WeakHashMap<>();
    public static long evaluations(){return SELECTIONS.evaluations();}
    public static void clearViews(){SELECTIONS.clear();WARNINGS.clear();BlueprintEntityEvents.clear();}
    public static EntityBlueprint definition(LivingEntity entity){
        if(entity.level().isClientSide()||entity instanceof net.minecraft.world.entity.player.Player)return null;
        var id=templateId(entity);
        return id==null?null:BlueprintEntityOverrides.resolve(entity.getServer(),entity.getUUID(),id).orElse(null);
    }
    /** Identity lookup only: reading an editor target must not initialize or rewrite its NBT. */
    public static UUID templateId(LivingEntity entity){
        var data=entity.getPersistentData();UUID id=data.hasUUID(ID)?data.getUUID(ID):null;
        if(id==null)for(var tag:entity.getTags())if(tag.startsWith("reality:external/"))try{var candidate=UUID.fromString(tag.substring("reality:external/".length()));if(id!=null&&!id.equals(candidate))return null;id=candidate;}catch(IllegalArgumentException ignored){}
        return id;
    }
    static boolean hasBlueprintReference(LivingEntity entity){
        if(entity.getPersistentData().hasUUID(ID))return true;
        for(var tag:entity.getTags())if(tag.startsWith("reality:external/"))return true;
        return false;
    }
    public static View view(LivingEntity entity,ServerPlayer viewer){
        var definition=definition(entity);if(definition==null)return null;
        try{return select(entity,viewer,definition);}catch(RuntimeException error){warn(entity,"表现读取",error);var fallback=new ItemBlueprint.Resolved(null,"配置错误",definition.name(),definition.baseType(),"",ItemBlueprint.Capabilities.empty(),List.of());return new View(definition,fallback,definition.properties(fallback));}
    }
    private static View select(LivingEntity entity,ServerPlayer viewer,EntityBlueprint definition){
        return select(entity,viewer,definition,null);
    }
    /** Peek-only facts: never initialize, apply a body, or alter the ordinary selection cache. */
    public static View preview(LivingEntity entity,ServerPlayer viewer,Map<com.reality.core.rule.model.VariableReference,Double> overrides){
        if(viewer==null||viewer.level()!=entity.level())throw new IllegalArgumentException("窥视目标与观察者必须处于同一世界");
        var definition=definition(entity);if(definition==null)return null;
        Objects.requireNonNull(overrides);for(var value:overrides.values())if(value==null||!Double.isFinite(value))throw new IllegalArgumentException("窥视覆盖数值需要有限值");
        return select(entity,viewer,definition,Map.copyOf(overrides));
    }
    private static View select(LivingEntity entity,ServerPlayer viewer,EntityBlueprint definition,Map<com.reality.core.rule.model.VariableReference,Double> overrides){
        var refs=overrides==null?SELECTIONS.references(definition):definition.canvas().references();
        var common=new BlueprintContext(ItemStack.EMPTY,entity.level(),viewer,refs);var data=entity.getPersistentData();var variables=data.getCompound("reality:variables");
        var own=new HashMap<VariableId,Double>();var modifiers=TemporaryModifierData.read(data);
        for(var ref:refs)if(ref.source()==VariableDomain.ENTITY&&ref.kind()==StudioDataInput.Kind.VARIABLE){var id=VariableId.parse(ref.key());if(variables.contains(id.toString(),Tag.TAG_ANY_NUMERIC)){double base=variables.getDouble(id.toString());if(Double.isFinite(base))own.put(id,com.reality.core.holder.TemporaryModifier.value(modifiers,id,base,entity.level().getGameTime()));}}
        var context=new StudioDataInput.Context(){
            public boolean available(VariableDomain d){return d==VariableDomain.ENTITY||common.available(d);}
            public boolean available(StudioDataInput.Subject s){return s.role()!=StudioDataInput.Role.TARGET&&(s.domain()==VariableDomain.ENTITY||common.available(s));}
            public OptionalDouble variable(VariableDomain d,VariableId id){
                if(overrides!=null){
                    var keys=switch(d){
                        case PLAYER->List.of(com.reality.core.rule.model.VariableReference.observer(id),com.reality.core.rule.model.VariableReference.player(id));
                        case WORLD->List.of(com.reality.core.rule.model.VariableReference.world(id),com.reality.core.rule.model.VariableReference.global(id));
                        case ENTITY->List.of(com.reality.core.rule.model.VariableReference.target(id),com.reality.core.rule.model.VariableReference.of(com.reality.core.rule.model.VariableTargetType.HOLDER,id));
                        default->List.<com.reality.core.rule.model.VariableReference>of();
                    };
                    for(var key:keys)if(overrides.containsKey(key))return OptionalDouble.of(overrides.get(key));
                }
                if(d!=VariableDomain.ENTITY)return common.variable(d,id);var value=own.get(id);return value==null?OptionalDouble.empty():OptionalDouble.of(value);
            }
            public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return available(s)?variable(s.domain(),id):OptionalDouble.empty();}
            public OptionalDouble builtin(VariableDomain d,String key){return common.builtin(d,key);}
            public OptionalDouble builtin(StudioDataInput.Subject s,String key){return available(s)?builtin(s.domain(),key):OptionalDouble.empty();}
            public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){return BlueprintEntityEvents.timerValue(entity,s.role()==StudioDataInput.Role.OBSERVER?new StudioDataInput.Subject(s.domain(),null):s,id,viewer,viewer);}
        };
        var selected=overrides==null?SELECTIONS.resolve(definition,context):definition.canvas().resolve(definition.name(),"",context);return new View(definition,selected,definition.properties(selected));
    }
    public static void initialize(LivingEntity entity){
        if(entity.getPersistentData().getBoolean(INITIALIZED))return;var definition=definition(entity);if(definition==null)return;
        var root=entity.getPersistentData();var values=root.getCompound("reality:variables").copy();
        for(var e:definition.initialValues().entrySet())if(!values.contains(e.getKey(),Tag.TAG_ANY_NUMERIC)){
            var d=RealityMod.getInstance().getPlayerStateManager().getVariableRegistry().find(VariableId.parse(e.getKey())).orElseThrow(()->new IllegalArgumentException("生物初始数值缺少定义"));
            if(d.domain()!=VariableDomain.ENTITY)throw new IllegalArgumentException("生物初始数值分区不符");values.putDouble(e.getKey(),d.set(e.getValue()));
        }
        if(!values.isEmpty())root.put("reality:variables",values);root.putUUID(ID,definition.id());root.putBoolean(INITIALIZED,true);
    }
    private static void warn(LivingEntity entity,String operation,RuntimeException error){long now=entity.level().getGameTime();if(now>=WARNINGS.getOrDefault(entity,Long.MIN_VALUE)){WARNINGS.put(entity,now+100);RealityMod.LOGGER.warn("生物 {} {}失败，原数据保留",entity.getUUID(),operation,error);}}
    private static void safeInitialize(LivingEntity entity){try{initialize(entity);}catch(RuntimeException error){warn(entity,"初始化",error);}}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void joined(EntityJoinLevelEvent event){if(!event.getLevel().isClientSide()&&event.getEntity() instanceof LivingEntity living)safeInitialize(living);}
    @SubscribeEvent public static void tick(EntityTickEvent.Pre event){if(!event.getEntity().level().isClientSide()&&event.getEntity() instanceof LivingEntity living&&!(living instanceof net.minecraft.world.entity.player.Player)&&!living.getPersistentData().getBoolean(INITIALIZED)&&hasBlueprintReference(living))safeInitialize(living);}
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event){clearViews();}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void attack(net.neoforged.neoforge.event.entity.player.AttackEntityEvent event){if(event.getEntity() instanceof ServerPlayer player&&event.getTarget() instanceof LivingEntity target){var view=view(target,player);if(view!=null&&!view.properties().interactable())event.setCanceled(true);}}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void incoming(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent event){if(event.getSource().getEntity() instanceof ServerPlayer player){var view=view(event.getEntity(),player);if(view!=null&&!view.properties().interactable())event.setCanceled(true);}}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void drops(LivingDropsEvent event){
        var entity=event.getEntity();if(entity.level().isClientSide())return;var viewer=event.getSource().getEntity() instanceof ServerPlayer p?p:null;
        var view=view(entity,viewer);if(view==null||view.properties().drop().equals("inherit"))return;
        var replacement=view.properties().drop().equals("none")?ItemStack.EMPTY:new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(view.properties().drop())));
        // One real death produces one loot settlement, never one set for every observer.
        event.getDrops().clear();if(!replacement.isEmpty())event.getDrops().add(new net.minecraft.world.entity.item.ItemEntity(entity.level(),entity.getX(),entity.getY(),entity.getZ(),replacement));
    }
    public static void validate(EntityBlueprint definition,ServerLevel level){
        if(definition.sharedAbilities()!=null){
            var body=BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(definition.baseType())).create(level);
            if(!(body instanceof LivingEntity living))throw new IllegalArgumentException("共享生物能力需要真实生物实体");
            if(definition.sharedAbilities().ai()!=null&&!(living instanceof Mob))throw new IllegalArgumentException("AI 子卡需要具有原生寻路能力的生物，不能用于盔甲架等实体");
            var attributes=definition.sharedAbilities().attributes();
            if(attributes!=null&&attributes.followRangeBonus()!=0&&living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE)==null)throw new IllegalArgumentException("此生物没有原生追踪范围属性");
            if(attributes!=null&&attributes.movementMultiplier()!=1&&living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)==null)throw new IllegalArgumentException("此生物没有原生移动速度属性");
            if(attributes!=null&&attributes.armorBonus()!=0&&living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR)==null)throw new IllegalArgumentException("此生物没有原生护甲属性");
            if(attributes!=null&&attributes.toughnessBonus()!=0&&living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS)==null)throw new IllegalArgumentException("此生物没有原生护甲韧性属性");
            if(attributes!=null&&attributes.knockbackResistanceBonus()!=0&&living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE)==null)throw new IllegalArgumentException("此生物没有原生击退抗性属性");
        }
        for(var event:definition.events())for(var node:event.program().nodes())if(node.effect()!=null&&node.effect().nativeStatus()!=null){var nativeType=com.reality.neoforge.holder.NativeStatusEffects.validate(node.effect().nativeStatus());if(event.program().event()==com.reality.core.event.EventType.CONDITION_SUSTAINED&&nativeType.value().isInstantenous())throw new IllegalArgumentException("瞬时药水不能作为持续状态续期，请使用明确事件或间隔 tick");}
        for(var node:definition.canvas().nodes())if(node.object()){
            var key=ResourceLocation.parse(node.appearance());if(!BuiltInRegistries.ENTITY_TYPE.containsKey(key)||!(BuiltInRegistries.ENTITY_TYPE.get(key).create(level) instanceof LivingEntity))throw new IllegalArgumentException("外观需要已注册生物："+key);
            var p=definition.properties().get(node.id());var visual=p.visual();
            if(p.interaction()!=null)for(var offer:p.interaction().offers())for(String id:List.of(offer.cost(),offer.result()))
                if(!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id)))throw new IllegalArgumentException("交易物品未注册："+id);
            if(!Float.isFinite((float)visual.scale()))throw new IllegalArgumentException("外观尺寸超过原版渲染精度，未自动缩小");
            if(!BuiltInRegistries.VILLAGER_TYPE.containsKey(ResourceLocation.parse(visual.biome()))||!BuiltInRegistries.VILLAGER_PROFESSION.containsKey(ResourceLocation.parse(visual.profession())))throw new IllegalArgumentException("村民地域或职业不存在");
            for(var gear:visual.equipment().values())if(!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(gear)))throw new IllegalArgumentException("外观装备不存在："+gear);
            if(!Set.of("inherit","none").contains(p.drop())&&(!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(p.drop()))||BuiltInRegistries.ITEM.get(ResourceLocation.parse(p.drop()))==Items.AIR))throw new IllegalArgumentException("掉落物不存在："+p.drop());
        }
    }
    private BlueprintEntityRuntime(){}
}
