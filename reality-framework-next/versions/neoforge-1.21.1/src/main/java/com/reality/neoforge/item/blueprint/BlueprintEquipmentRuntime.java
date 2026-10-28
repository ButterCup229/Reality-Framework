package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ItemResolutionCache;

import com.reality.core.event.EventType;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import java.util.*;

/** Server-authoritative equipment. Invalid slots suspend abilities without moving the item. */
@EventBusSubscriber(modid="reality")
public final class BlueprintEquipmentRuntime {
    private static final EquipmentSlot[] SLOTS={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET,EquipmentSlot.MAINHAND,EquipmentSlot.OFFHAND};
    private static final ThreadLocal<ItemResolutionCache> SELECTIONS=ThreadLocal.withInitial(()->new ItemResolutionCache(128,64));
    private static final Map<LivingEntity,EnumMap<EquipmentSlot,ItemBlueprint.Equipment>> APPLIED=new WeakHashMap<>();
    private static final Map<LivingEntity,Long> TICKS=new WeakHashMap<>();
    private static long modifierChanges;
    private static long blocks;
    public static long modifierChanges(){return modifierChanges;}
    public static ItemBlueprint.Resolved resolve(ItemStack stack,LivingEntity wearer){
        if(stack.isEmpty()||!(stack.getItem() instanceof BlueprintItem))return null;
        var definition=BlueprintItem.definition(stack,wearer.level()).orElse(null);if(definition==null)return null;
        var cache=SELECTIONS.get();return cache.resolve(definition,new BlueprintContext(stack,wearer.level(),wearer instanceof Player player?player:null,cache.references(definition,ItemBlueprint.Form.HELD)));
    }
    public static ItemBlueprint.Equipment equipment(ItemStack stack,LivingEntity wearer){var resolved=resolve(stack,wearer);return resolved==null?null:resolved.capabilities().equipment();}
    public static EquipmentSlot slot(ItemStack stack,LivingEntity wearer){var e=equipment(stack,wearer);return e==null?EquipmentSlot.MAINHAND:EquipmentSlot.byName(e.slot());}
    public static boolean activeShield(LivingEntity wearer,ItemStack stack){var e=equipment(stack,wearer);return stack.getCount()==1&&wearer.getOffhandItem()==stack&&e!=null&&e.shield();}
    @SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.EntityTickEvent.Post event){
        if(event.getEntity() instanceof LivingEntity living&&!living.level().isClientSide())refresh(living,true);
    }
    public static void refresh(LivingEntity wearer,boolean events){
        if(wearer.level().isClientSide())return;
        var previous=APPLIED.get(wearer);boolean once=events&&wearer.isAlive()&&!wearer.isSpectator()&&!Objects.equals(TICKS.get(wearer),wearer.level().getGameTime());
        boolean hasAny=false;
        for(var slot:SLOTS){
            var stack=wearer.getItemBySlot(slot);var equip=wearer.isAlive()&&stack.getCount()==1?equipment(stack,wearer):null;
            if(equip!=null&&!equip.activeIn(slot.getName()))equip=null;
            var old=previous==null?null:previous.get(slot);
            if(!Objects.equals(old,equip)){
                update(wearer,slot,Attributes.ARMOR,equip==null?0:equip.armor());update(wearer,slot,Attributes.ARMOR_TOUGHNESS,equip==null?0:equip.toughness());update(wearer,slot,Attributes.KNOCKBACK_RESISTANCE,equip==null?0:equip.knockbackResistance());
                if(equip!=null){if(previous==null){previous=new EnumMap<>(EquipmentSlot.class);APPLIED.put(wearer,previous);}previous.put(slot,equip);}else if(previous!=null)previous.remove(slot);
            }
            // Actual occupied native slots also drive global rules. Invalid blueprint
            // equipment remains suspended; no local subscription is required to emit.
            if(equip!=null||!stack.isEmpty()&&!(stack.getItem() instanceof BlueprintItem)){
                hasAny=true;if(once&&wearer instanceof ServerPlayer player)BlueprintFunctionRuntime.event(wearer.level(),player,stack,EventType.ON_EQUIPMENT_TICK,"equipped:"+player.getStringUUID()+":"+slot.getName()+":"+wearer.level().getGameTime());
            }
        }
        if(previous!=null&&previous.isEmpty())APPLIED.remove(wearer);if(hasAny&&events)TICKS.put(wearer,wearer.level().getGameTime());
    }
    private static void update(LivingEntity wearer,EquipmentSlot slot,Holder<Attribute> attribute,double amount){
        var instance=wearer.getAttribute(attribute);if(instance==null)return;var id=ResourceLocation.fromNamespaceAndPath("reality","blueprint_equipment/"+slot.getName());
        var old=instance.getModifier(id);if(old!=null&&Double.compare(old.amount(),amount)==0)return;if(old!=null){instance.removeModifier(id);modifierChanges++;}
        if(amount!=0){instance.addTransientModifier(new AttributeModifier(id,amount,AttributeModifier.Operation.ADD_VALUE));modifierChanges++;}
    }
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    public static void block(net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent event){
        var wearer=event.getEntity();if(wearer.level().isClientSide())return;refresh(wearer,false);
        var stack=wearer.getUseItem();if(!(stack.getItem() instanceof BlueprintItem)||!BlueprintItem.shielding(stack))return;
        if(!activeShield(wearer,stack)){event.setBlocked(false);return;}
        if(!event.getBlocked())return;var e=equipment(stack,wearer);
        // NeoForge's native block contract limits effective blocked damage to [0, incoming].
        // Keep the authored number intact; don't rewrite a user's numeric configuration.
        double blocked=event.getOriginalBlockedDamage()*e.reduction();
        event.setBlockedDamage((float)Math.max(0,Math.min(event.getOriginalBlockedDamage(),blocked)));event.setShieldDamage(0);
    }
    /** Called only after NeoForge accepted the block, not while a cancellable event is pending. */
    public static void settledBlock(net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent event){
        // The event getter is capped by remaining damage, which is already reduced here
        // (zero for a full block). Read the accepted amount recorded in the container.
        if(!event.getBlocked()||event.getDamageContainer().getBlockedDamage()<=0||!(event.getEntity() instanceof ServerPlayer player))return;
        var stack=player.getUseItem();if(stack.isEmpty())return;
        if(!(stack.getItem() instanceof BlueprintItem)){
            com.reality.neoforge.creator.rule.ExternalRuleService.nativePlayerEvent(EventType.ON_BLOCK,player,"shield:"+player.getStringUUID()+":"+(++blocks));return;
        }
        if(!activeShield(player,stack))return;var selected=resolve(stack,player);var e=selected.capabilities().equipment();
        BlueprintFunctionRuntime.event(player.level(),player,stack,EventType.ON_BLOCK,"shield:"+player.getStringUUID()+":"+(++blocks));
        BlueprintFunctionRuntime.spendDurability(stack,player.level(),player,selected.capabilities().durability(),e.durabilityCost());
    }
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event){APPLIED.clear();TICKS.clear();SELECTIONS.remove();modifierChanges=0;}
    private BlueprintEquipmentRuntime(){}
}
