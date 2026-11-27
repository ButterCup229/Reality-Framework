package com.reality.neoforge.entity;

import com.reality.common.entity.EntityRuleResolver;
import com.reality.core.entity.SharedEntityHealth;
import com.reality.neoforge.RealityMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/** Native health/death remains authoritative. Only damage units are converted. */
@EventBusSubscriber(modid = RealityMod.MOD_ID)
public final class EntityCombatHooks {
    @SubscribeEvent
    public static void outgoing(LivingIncomingDamageEvent event) {
        if(event.getEntity() instanceof ServerPlayer player && event.getSource().getEntity() instanceof net.minecraft.world.entity.Mob mob
                && EntityAttitudeHooks.protectedPlayer(mob,player)){event.setCanceled(true);return;}
        if(!event.getEntity().level().isClientSide()&&event.getSource().getEntity() instanceof LivingEntity source&&!(source instanceof Player)){
            var view=BlueprintEntityRuntime.view(source,event.getEntity() instanceof ServerPlayer p?p:null);
            if(view!=null&&view.properties().damage()!=null){event.setAmount(finiteDamage(view.properties().damage()));return;}
        }
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !(event.getSource().getEntity() instanceof LivingEntity attacker) || attacker instanceof Player) return;
        double multiplier = EntityRuleResolver.damageMultiplier(EntityRealityService.resolve(attacker, player));
        event.setAmount(finiteDamage(event.getAmount() * multiplier));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void incoming(LivingDamageEvent.Pre event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide() || entity instanceof Player
                || !(event.getSource().getEntity() instanceof ServerPlayer attacker)) return;
        var properties = EntityRealityService.resolve(entity, attacker);
        if (!properties.containsKey(EntityRuleResolver.MAX_HEALTH)) return;
        double max = EntityRuleResolver.maxHealth(properties, entity.getMaxHealth());
        event.setNewDamage(finiteDamage(SharedEntityHealth.toNativeDamage(
                event.getNewDamage(), entity.getMaxHealth(), max)));
    }

    static float finiteDamage(double damage) {
        return Double.isNaN(damage) || damage <= 0 ? 0 : (float)Math.min(damage, Float.MAX_VALUE);
    }
}
