package com.reality.neoforge.entity;

import com.reality.common.entity.EntityRuleResolver;
import com.reality.core.entity.EntityAttitude;
import com.reality.neoforge.RealityMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import java.util.*;

@EventBusSubscriber(modid = RealityMod.MOD_ID)
public final class EntityAttitudeHooks {
    private static final Set<Mob> INSTALLED = Collections.newSetFromMap(new WeakHashMap<>());
    static EntityAttitude attitude(Mob mob, ServerPlayer player) {
        var blueprint=BlueprintEntityRuntime.view(mob,player);
        if(blueprint!=null&&blueprint.properties().attitude()!=null)return switch(blueprint.properties().attitude()){
            case "hostile"->EntityAttitude.HOSTILE;
            case "ignore"->EntityAttitude.IGNORE;
            case "friendly"->EntityAttitude.FRIENDLY;
            case "neutral"->EntityAttitude.NEUTRAL;
            default->EntityAttitude.DEFAULT;
        };
        return EntityRuleResolver.attitude(EntityRealityService.resolve(mob, player));
    }
    static boolean recentlyHurtBy(Mob mob,ServerPlayer player){
        return mob.getLastHurtByMob()==player && mob.tickCount-mob.getLastHurtByMobTimestamp()<=100;
    }
    static boolean acceptsTarget(Mob mob,ServerPlayer player){
        var ai=EntitySharedAbilityRuntime.ai(mob);
        if(ai==null)return true;
        if(!NpcRouteGoal.inTerritory(mob,ai,player.blockPosition()))return false;
        if("attacker".equals(ai.targetPolicy()))return recentlyHurtBy(mob,player);
        return !"player".equals(ai.targetPolicy())||com.reality.core.creator.player.PlayerIdentity.matches(ai.targetPlayer(),player.getUUID(),player.getGameProfile().getName());
    }
    static boolean protectedPlayer(Mob mob,ServerPlayer player){
        var attitude=attitude(mob,player);
        return !acceptsTarget(mob,player)||attitude==EntityAttitude.IGNORE||attitude==EntityAttitude.FRIENDLY
                ||attitude==EntityAttitude.NEUTRAL&&!recentlyHurtBy(mob,player);
    }
    @SubscribeEvent public static void join(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof Mob mob && INSTALLED.add(mob)) {
            // Float (priority 0) and native life-saving behavior can still interrupt pursuit.
            mob.goalSelector.addGoal(1, new PerPlayerHostileGoal(mob));
            mob.goalSelector.addGoal(2, new NpcRouteGoal(mob));
            // Explicit shared movement wins over ordinary wander/panic; native float can still run.
            mob.goalSelector.addGoal(0, new EntitySharedAbilityRuntime.SharedMovementGoal(mob));
        }
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void target(LivingChangeTargetEvent event) {
        if(event.getEntity() instanceof Mob controlled&&!controlled.level().isClientSide()&&EntitySharedAbilityRuntime.controlsMovement(controlled)){
            event.setNewAboutToBeSetTarget(null);return;
        }
        if (event.getEntity() instanceof Mob mob && !mob.level().isClientSide()
                && event.getNewAboutToBeSetTarget() instanceof ServerPlayer player
                && protectedPlayer(mob,player)) event.setNewAboutToBeSetTarget(null);
    }
    @SubscribeEvent public static void tick(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide() || mob.tickCount % 5 != 0) return;
        if (mob.getTarget() instanceof ServerPlayer player && protectedPlayer(mob,player)) {
            mob.setTarget(null);
            mob.getNavigation().stop();
        }
        if (!mob.getBrain().checkMemory(MemoryModuleType.ATTACK_TARGET,
                net.minecraft.world.entity.ai.memory.MemoryStatus.REGISTERED)) return;
        var brainTarget = mob.getBrain().getMemory(MemoryModuleType.ATTACK_TARGET);
        if (brainTarget.orElse(null) instanceof ServerPlayer player
                && protectedPlayer(mob,player)) {
            mob.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
            mob.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            mob.getNavigation().stop();
        }
    }
    private static boolean denied(PlayerInteractEvent event, net.minecraft.world.entity.Entity target) {
        return event.getEntity() instanceof ServerPlayer player && target instanceof LivingEntity living
                && !EntityRuleResolver.interactionAllowed(EntityRealityService.resolve(living, player));
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent.EntityInteract event) {
        if (denied(event, event.getTarget())) { event.setCancellationResult(InteractionResult.FAIL); event.setCanceled(true); }
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interactSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (denied(event, event.getTarget())) { event.setCancellationResult(InteractionResult.FAIL); event.setCanceled(true); }
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { INSTALLED.clear(); }
    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        var mod = RealityMod.getInstance();
        if (mod != null && mod.getHolderBridge() != null) mod.getHolderBridge().getHolderService()
                .removeHolder(com.reality.core.holder.HolderType.ENTITY, event.getEntity().getStringUUID());
    }

    /** One real navigation path, speed and attack cooldown; player-specific eligibility only. */
    static final class PerPlayerHostileGoal extends Goal {
        private final Mob mob;
        private ServerPlayer target;
        private int nextSearch, nextPath, nextAttack;
        PerPlayerHostileGoal(Mob mob) { this.mob = mob; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        private boolean eligible(ServerPlayer player) {
            var ai=EntitySharedAbilityRuntime.ai(mob);double range=ai==null?32:ai.range();
            return player != null && player.isAlive() && !player.isCreative() && !player.isSpectator()
                    && (ai==null||!ai.controlsMovement())&&player.level() == mob.level() && mob.distanceToSqr(player) <= range * range
                    && !mob.isAlliedTo(player) && acceptsTarget(mob,player)
                    && switch(attitude(mob,player)){case HOSTILE->true;case NEUTRAL->recentlyHurtBy(mob,player);default->false;};
        }
        @Override public boolean canUse() {
            if (mob.isNoAi() || mob.tickCount < nextSearch) return false;
            nextSearch = mob.tickCount + 10;
            var blueprint=BlueprintEntityRuntime.definition(mob);
            if ((blueprint==null||!blueprint.hasHostileAttitude())&&EntityRealityService.candidates(mob).isEmpty()) return false;
            var config=EntitySharedAbilityRuntime.ai(mob);
            Comparator<ServerPlayer> order=Comparator.comparingDouble(mob::distanceToSqr);
            if(config!=null&&"lowest_health".equals(config.targetPolicy()))order=Comparator.comparingDouble(ServerPlayer::getHealth).thenComparing(order);
            target = mob.level().players().stream().filter(ServerPlayer.class::isInstance)
                    .map(ServerPlayer.class::cast).filter(this::eligible)
                    .filter(p -> mob.getSensing().hasLineOfSight(p))
                    .min(order.thenComparing(ServerPlayer::getUUID)).orElse(null);
            return target != null;
        }
        @Override public boolean canContinueToUse() { return !mob.isNoAi() && eligible(target); }
        @Override public void start() { mob.setTarget(target); nextPath = 0; }
        @Override public void stop() {
            if (mob.getTarget() == target) mob.setTarget(null);
            mob.getNavigation().stop(); target = null;
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() {
            if (!eligible(target)) return;
            var ai=EntitySharedAbilityRuntime.ai(mob);
            mob.setTarget(target);
            mob.getLookControl().setLookAt(target, 30, 30);
            if (mob.tickCount >= nextPath) {
                mob.getNavigation().moveTo(target, ai==null?1:ai.speedMultiplier()); nextPath = mob.tickCount + 10;
            }
            if (mob.tickCount >= nextAttack && mob.isWithinMeleeAttackRange(target)
                    && mob.getSensing().hasLineOfSight(target)) {
                nextAttack = mob.tickCount + (ai==null?20:ai.attackIntervalTicks());
                mob.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                if (mob.getAttribute(Attributes.ATTACK_DAMAGE) != null) mob.doHurtTarget(target);
                else target.hurt(mob.damageSources().mobAttack(mob), 2.0F);
            }
        }
    }
}
