package com.reality.neoforge.entity;

import com.reality.core.creator.content.EntitySharedAbilities;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.*;

/** One body, one AI and only owned transient attribute modifiers. No native base values are saved/replaced. */
@EventBusSubscriber(modid = RealityMod.MOD_ID)
public final class EntitySharedAbilityRuntime {
    private static final Set<LivingEntity> TOUCHED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<String, Holder<Attribute>> ATTRIBUTES = Map.of(
            "movement_speed", Attributes.MOVEMENT_SPEED, "armor", Attributes.ARMOR,
            "armor_toughness", Attributes.ARMOR_TOUGHNESS, "knockback_resistance", Attributes.KNOCKBACK_RESISTANCE,
            "follow_range", Attributes.FOLLOW_RANGE);
    private static final Map<String, ResourceLocation> MODIFIER_IDS = ATTRIBUTES.keySet().stream().collect(
            java.util.stream.Collectors.toUnmodifiableMap(key -> key, key -> ResourceLocation.fromNamespaceAndPath("reality", "entity_shared/" + key)));

    static EntitySharedAbilities.Ai ai(Mob mob) {
        if (!BlueprintEntityRuntime.hasBlueprintReference(mob)) return null;
        var definition = BlueprintEntityRuntime.definition(mob);
        return definition == null || definition.sharedAbilities() == null ? null : definition.sharedAbilities().ai();
    }

    static boolean controlsMovement(Mob mob) {
        var config = ai(mob);
        return config != null && config.controlsMovement();
    }

    @SubscribeEvent public static void tick(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof LivingEntity living) || living instanceof Player || living.level().isClientSide()) return;
        if (!BlueprintEntityRuntime.hasBlueprintReference(living) && !TOUCHED.contains(living)) return;
        // Attribute writes are idempotent; no recurring base-value rewrite or healing.
        var definition = BlueprintEntityRuntime.definition(living);
        var config = definition == null ? null : definition.sharedAbilities();
        if (config != null && config.attributes() != null || TOUCHED.contains(living))
            applyAttributes(living, config == null ? null : config.attributes());
        if(living instanceof Mob controlled && config!=null && config.ai()!=null)NpcRouteGoal.capture(controlled,config.ai());
        if (living instanceof Mob mob && config != null && config.ai() != null && config.ai().controlsMovement()) {
            if (mob.getTarget() != null) mob.setTarget(null);
            if (mob.getBrain().checkMemory(MemoryModuleType.ATTACK_TARGET, MemoryStatus.REGISTERED))
                mob.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
        }
    }

    static void applyAttributes(LivingEntity entity, EntitySharedAbilities.Attributes config) {
        for (var entry : ATTRIBUTES.entrySet()) {
            var instance = entity.getAttribute(entry.getValue());
            if (instance == null) continue;
            var id = MODIFIER_IDS.get(entry.getKey());
            var previous = instance.getModifier(id);
            double amount = config == null ? 0 : switch (entry.getKey()) {
                case "movement_speed" -> config.movementMultiplier() - 1;
                case "armor" -> config.armorBonus();
                case "armor_toughness" -> config.toughnessBonus();
                case "knockback_resistance" -> config.knockbackResistanceBonus();
                default -> config.followRangeBonus();
            };
            var operation = entry.getKey().equals("movement_speed") ? AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL : AttributeModifier.Operation.ADD_VALUE;
            if (amount == 0) {
                if (previous != null) instance.removeModifier(id);
            } else if (previous == null || previous.amount() != amount || previous.operation() != operation) {
                if (previous != null) instance.removeModifier(id);
                instance.addTransientModifier(new AttributeModifier(id, amount, operation));
            }
        }
        if (config == null) TOUCHED.remove(entity); else TOUCHED.add(entity);
    }

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof LivingEntity living && TOUCHED.contains(living))
            applyAttributes(living, null);
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        for (var entity : List.copyOf(TOUCHED)) applyAttributes(entity, null);
        TOUCHED.clear();
    }

    /** Goal-based navigation only: no teleport, world edit or replacement of a third-party Brain. */
    static final class SharedMovementGoal extends Goal {
        private final Mob mob;
        private EntitySharedAbilities.Ai selected;
        private ServerPlayer player;
        private int nextSearch, nextPath;

        SharedMovementGoal(Mob mob) {
            this.mob = mob;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.TARGET));
        }

        private boolean eligible(ServerPlayer candidate, EntitySharedAbilities.Ai config) {
            return candidate != null && candidate.isAlive() && !candidate.isSpectator()
                    && candidate.level() == mob.level() && mob.distanceToSqr(candidate) <= config.range() * config.range();
        }

        @Override public boolean canUse() {
            if (mob.isNoAi() || mob.tickCount < nextSearch) return false;
            nextSearch = mob.tickCount + 10;
            selected = ai(mob);
            if (selected == null || !selected.controlsMovement()) return false;
            if (selected.mode().equals("stationary")) return true;
            player = mob.level().players().stream().filter(ServerPlayer.class::isInstance).map(ServerPlayer.class::cast)
                    .filter(p -> eligible(p, selected)).filter(p -> mob.getSensing().hasLineOfSight(p))
                    .min(Comparator.comparingDouble(mob::distanceToSqr)).orElse(null);
            return player != null;
        }

        @Override public boolean canContinueToUse() {
            return !mob.isNoAi() && selected != null && selected.equals(ai(mob))
                    && (selected.mode().equals("stationary") || eligible(player, selected));
        }

        @Override public void start() { nextPath = 0; mob.getNavigation().stop(); }
        @Override public void stop() { mob.getNavigation().stop(); player = null; selected = null; }
        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override public void tick() {
            if (selected == null) return;
            if (selected.mode().equals("stationary")) {
                mob.getNavigation().stop();
                mob.getMoveControl().setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0);
                return; // Gravity, knockback and the native float goal remain intact.
            }
            if (!eligible(player, selected)) return;
            mob.getLookControl().setLookAt(player, 30, 30);
            if (selected.mode().equals("follow") && mob.distanceToSqr(player) <= selected.stopDistance() * selected.stopDistance()) {
                mob.getNavigation().stop();
                return;
            }
            if (mob.tickCount < nextPath) return;
            nextPath = mob.tickCount + 10;
            if (selected.mode().equals("follow")) mob.getNavigation().moveTo(player, selected.speedMultiplier());
            else {
                Vec3 away = mob instanceof PathfinderMob pathfinder ? DefaultRandomPos.getPosAway(pathfinder, 16, 7, player.position()) : null;
                if (away == null) {
                    var direction = mob.position().subtract(player.position());
                    if (direction.horizontalDistanceSqr() < 0.0001) direction = new Vec3(1, 0, 0);
                    away = mob.position().add(new Vec3(direction.x, 0, direction.z).normalize().scale(12));
                }
                mob.getNavigation().moveTo(away.x, away.y, away.z, selected.speedMultiplier());
            }
        }
    }

    private EntitySharedAbilityRuntime() {}
}
