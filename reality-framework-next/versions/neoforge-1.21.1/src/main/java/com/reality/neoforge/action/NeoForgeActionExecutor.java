package com.reality.neoforge.action;

import com.reality.common.event.EventDispatcher;
import com.reality.core.action.ActionDefinition;
import com.reality.core.event.EventContext;
import com.reality.core.holder.VariableHolder;
import com.reality.neoforge.holder.NeoForgeItemStackVariableHolder;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Executes server-side gameplay actions in NeoForge / Minecraft.
 * Fulfills T18 Section 20, 21, 29, 31, 36 requirements.
 */
public class NeoForgeActionExecutor implements EventDispatcher.ActionExecutionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger("RealityFramework-ActionExecutor");

    private final Supplier<MinecraftServer> serverSupplier;

    public NeoForgeActionExecutor(Supplier<MinecraftServer> serverSupplier) {
        this.serverSupplier = serverSupplier;
    }

    @Override
    public void onServerAction(ActionDefinition action, VariableHolder targetHolder, EventContext context) {
        MinecraftServer server = serverSupplier.get();
        if (server == null) return;

        server.execute(() -> {
            try {
                switch (action.type()) {
                    case PLAY_ITEM_ANIMATION -> {
                        ServerPlayer player = resolvePlayer(targetHolder, server);
                        if (player == null) throw new IllegalArgumentException("物品动画的目标必须是玩家");
                        var hand = "offhand".equals(action.key()) ? net.minecraft.world.InteractionHand.OFF_HAND : net.minecraft.world.InteractionHand.MAIN_HAND;
                        com.reality.neoforge.item.animation.ItemAnimationService.play(player, hand, action.textValue());
                    }
                    case POTION_BUFF -> applyPotionBuff(action, targetHolder, server);
                    case DAMAGE -> applyDamage(action, targetHolder, server);
                    case HEAL -> applyHeal(action, targetHolder, server);
                    case KILL -> applyKill(action, targetHolder, server);
                    case ENCHANTMENT -> applyEnchantment(action, targetHolder, server);
                    case ADD_VARIABLE -> applyAddVariable(action, targetHolder, server);
                    case SET_VARIABLE -> applySetVariable(action, targetHolder, server);
                    case REMOVE_VARIABLE -> applyRemoveVariable(action, targetHolder, server);
                    default -> {}
                }
            } catch (Exception e) {
                LOGGER.error("[RealityFramework] Error executing server action: {}", action, e);
            }
        });
    }

    private void applyAddVariable(ActionDefinition action, VariableHolder targetHolder, MinecraftServer server) {
        if (action.key() == null || action.key().isEmpty()) return;
        ServerPlayer player = resolvePlayer(targetHolder, server);
        if (player == null) return;
        com.reality.neoforge.RealityMod mod = com.reality.neoforge.RealityMod.getInstance();
        if (mod == null) return;
        var stateManager = mod.getPlayerStateManager();
        if (stateManager == null) return;

        com.reality.core.id.VariableId varId = action.key().contains(":")
                ? com.reality.core.id.VariableId.parse(action.key())
                : com.reality.core.id.VariableId.of("reality", action.key());
        com.reality.core.variable.VariableDefinition def = stateManager.getVariableRegistry().find(varId)
                .orElseGet(() -> new com.reality.core.variable.VariableDefinition(
                        varId, varId.path(), com.reality.core.variable.VariableType.FLOAT,
                        -999999.0, 999999.0, 0.0, "Dynamic variable"));
        stateManager.addAndSyncVariable(player, def, action.numberValue());
        LOGGER.debug("[RealityFramework] Added {} to variable {} for player {}", action.numberValue(), varId, player.getName().getString());
    }

    private void applySetVariable(ActionDefinition action, VariableHolder targetHolder, MinecraftServer server) {
        if (action.key() == null || action.key().isEmpty()) return;
        ServerPlayer player = resolvePlayer(targetHolder, server);
        if (player == null) return;
        com.reality.neoforge.RealityMod mod = com.reality.neoforge.RealityMod.getInstance();
        if (mod == null) return;
        var stateManager = mod.getPlayerStateManager();
        if (stateManager == null) return;

        com.reality.core.id.VariableId varId = action.key().contains(":")
                ? com.reality.core.id.VariableId.parse(action.key())
                : com.reality.core.id.VariableId.of("reality", action.key());
        com.reality.core.variable.VariableDefinition def = stateManager.getVariableRegistry().find(varId)
                .orElseGet(() -> new com.reality.core.variable.VariableDefinition(
                        varId, varId.path(), com.reality.core.variable.VariableType.FLOAT,
                        -999999.0, 999999.0, 0.0, "Dynamic variable"));
        stateManager.setAndSyncVariable(player, def, action.numberValue());
        LOGGER.debug("[RealityFramework] Set variable {} to {} for player {}", varId, action.numberValue(), player.getName().getString());
    }

    private void applyRemoveVariable(ActionDefinition action, VariableHolder targetHolder, MinecraftServer server) {
        if (action.key() == null || action.key().isEmpty()) return;
        ServerPlayer player = resolvePlayer(targetHolder, server);
        if (player == null) return;
        com.reality.neoforge.RealityMod mod = com.reality.neoforge.RealityMod.getInstance();
        if (mod == null) return;
        var stateManager = mod.getPlayerStateManager();
        if (stateManager == null) return;

        com.reality.core.id.VariableId varId = action.key().contains(":")
                ? com.reality.core.id.VariableId.parse(action.key())
                : com.reality.core.id.VariableId.of("reality", action.key());
        stateManager.removeAndSyncVariable(player, varId);
        LOGGER.debug("[RealityFramework] Removed variable {} from player {}", varId, player.getName().getString());
    }

    @Override
    public void onVisualAction(ActionDefinition action, VariableHolder targetHolder, EventContext context) {
        LOGGER.debug("[RealityFramework] Visual action queued for client rendering (M3): {} on {}", action, targetHolder);
    }

    private void applyPotionBuff(ActionDefinition action, VariableHolder targetHolder, MinecraftServer server) {
        if (action.key() == null || action.key().isEmpty()) return;
        LivingEntity living = resolveLivingEntity(targetHolder, server);
        if (living == null) return;

        ResourceLocation loc = ResourceLocation.parse(action.key());
        Optional<Holder.Reference<MobEffect>> effectOpt = BuiltInRegistries.MOB_EFFECT.getHolder(loc);
        if (effectOpt.isPresent()) {
            int duration = (int) Math.max(1, action.numberValue());
            int amplifier = 0;
            if (action.textValue() != null) {
                try {
                    amplifier = Integer.parseInt(action.textValue());
                } catch (NumberFormatException ignored) {}
            }
            living.addEffect(new MobEffectInstance(effectOpt.get(), duration, amplifier));
            LOGGER.debug("[RealityFramework] Applied potion effect {} to {}", loc, living.getName().getString());
        }
    }

    private void applyDamage(ActionDefinition action, VariableHolder targetHolder, MinecraftServer server) {
        LivingEntity living = resolveLivingEntity(targetHolder, server);
        if (living != null) {
            float amount = (float) action.numberValue();
            living.hurt(living.damageSources().generic(), amount);
            LOGGER.debug("[RealityFramework] Dealt {} damage to {}", amount, living.getName().getString());
        }
    }

    private void applyHeal(ActionDefinition action, VariableHolder targetHolder, MinecraftServer server) {
        LivingEntity living = resolveLivingEntity(targetHolder, server);
        if (living != null) {
            float amount = (float) action.numberValue();
            living.heal(amount);
            LOGGER.debug("[RealityFramework] Healthed {} to {}", amount, living.getName().getString());
        }
    }

    private void applyKill(ActionDefinition action, VariableHolder targetHolder, MinecraftServer server) {
        LivingEntity living = resolveLivingEntity(targetHolder, server);
        if (living != null) {
            living.kill();
            LOGGER.debug("[RealityFramework] Killed {}", living.getName().getString());
        }
    }

    private void applyEnchantment(ActionDefinition action, VariableHolder targetHolder, MinecraftServer server) {
        if (action.key() == null || action.key().isEmpty()) return;
        ItemStack stack = targetHolder instanceof NeoForgeItemStackVariableHolder itemHolder
                ? itemHolder.itemStack()
                : resolveMainHandItem(targetHolder, server);
        if (stack.isEmpty()) return;

        ResourceLocation loc = ResourceLocation.parse(action.key());
        ResourceKey<Enchantment> enchKey = ResourceKey.create(Registries.ENCHANTMENT, loc);

        ServerLevel level = resolveActionLevel(targetHolder, server);
        if (level == null) return;
        level.registryAccess().lookup(Registries.ENCHANTMENT).flatMap(reg -> reg.get(enchKey)).ifPresent(holder -> {
            int lvl = (int) Math.max(1, action.numberValue());
            stack.enchant(holder, lvl);
            LOGGER.debug("[RealityFramework] Enchanted {} with {} lvl {}", stack, loc, lvl);
        });
    }

    private LivingEntity resolveLivingEntity(VariableHolder targetHolder, MinecraftServer server) {
        if (targetHolder == null) return null;
        ServerPlayer player = resolvePlayer(targetHolder, server);
        if (player != null) return player;

        try {
            UUID entityUuid = UUID.fromString(targetHolder.holderId());
            for (ServerLevel level : server.getAllLevels()) {
                Entity entity = level.getEntity(entityUuid);
                if (entity instanceof LivingEntity living) {
                    return living;
                }
            }
        } catch (IllegalArgumentException ignored) {}
        return null;
    }

    private ServerPlayer resolvePlayer(VariableHolder targetHolder, MinecraftServer server) {
        if (targetHolder == null) return null;
        try {
            UUID uuid = UUID.fromString(targetHolder.holderId());
            return server.getPlayerList().getPlayer(uuid);
        } catch (IllegalArgumentException e) {
            return server.getPlayerList().getPlayerByName(targetHolder.holderId());
        }
    }

    private ItemStack resolveMainHandItem(VariableHolder targetHolder, MinecraftServer server) {
        ServerPlayer player = resolvePlayer(targetHolder, server);
        return player != null ? player.getMainHandItem() : ItemStack.EMPTY;
    }

    private ServerLevel resolveActionLevel(VariableHolder targetHolder, MinecraftServer server) {
        if (targetHolder instanceof NeoForgeItemStackVariableHolder) {
            return server.overworld();
        }
        ServerPlayer player = resolvePlayer(targetHolder, server);
        return player != null ? player.serverLevel() : server.overworld();
    }
}
