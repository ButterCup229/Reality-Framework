package com.reality.neoforge.item.reality;

import com.reality.common.realityitem.DefaultRealityItemRegistry;
import com.reality.common.realityitem.RealityItemRegistry;
import com.reality.common.realityitem.RealityItemResolver;
import com.reality.core.realityitem.RealityItemBehavior;
import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.core.realityitem.RealityItemId;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.storage.NeoForgePlayerStateManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Server-safe service managing Reality Item definitions and executor resolution
 * on NeoForge. Client observer rendering is intentionally kept in the client
 * package, so interaction handling never links Minecraft client classes on a
 * dedicated server.
 */
public final class NeoForgeRealityItemService {

    private static final NeoForgeRealityItemService INSTANCE = new NeoForgeRealityItemService();

    private final RealityItemRegistry registry = new DefaultRealityItemRegistry();
    private final RealityItemResolver resolver = new RealityItemResolver();
    private com.reality.common.realityitem.JsonRealityItemStore itemStore;

    private NeoForgeRealityItemService() {}

    public static NeoForgeRealityItemService getInstance() {
        return INSTANCE;
    }

    public synchronized void initialize(Path itemsDir) {
        registry.resetToDefaultSeeds();
        this.itemStore = new com.reality.common.realityitem.JsonRealityItemStore(itemsDir);
        this.itemStore.initialize();
        reload();
    }

    public synchronized void reload() {
        if (itemStore != null) {
            List<RealityItemDefinition> loaded;
            try { loaded = itemStore.loadAllStrict(); }
            catch (java.io.IOException error) { RealityMod.LOGGER.error("Item reload aborted; previous registry retained",error); return; }
            registry.resetToDefaultSeeds();
            registry.registerAll(loaded);
            RealityMod.LOGGER.info("[RealityFramework] Loaded {} custom reality items from JSON store (total: {})",
                    loaded.size(), registry.all().size());
        }
    }

    public synchronized void reloadAndSync(MinecraftServer server) {
        reload();
        if (server != null) {
            com.reality.neoforge.network.NeoForgeNetworkHandler.broadcastSyncRealityItems(registry.all());
        }
    }

    public void syncToPlayer(ServerPlayer player) {
        com.reality.neoforge.network.NeoForgeNetworkHandler.sendSyncRealityItems(player, registry.all());
    }

    public com.reality.common.realityitem.JsonRealityItemStore getItemStore() {
        return itemStore;
    }

    public RealityItemRegistry getRegistry() {
        return registry;
    }

    public RealityItemResolver getResolver() {
        return resolver;
    }

    /**
     * Resolves the functional behavior for an executor (player using the item on server).
     */
    public Optional<RealityItemBehavior> resolveBehaviorForExecutor(ItemStack stack, ServerPlayer player) {
        Optional<RealityItemId> idOpt = RealityItemData.getRealityItemId(stack);
        if (idOpt.isEmpty()) return Optional.empty();

        Optional<RealityItemDefinition> defOpt = registry.find(idOpt.get());
        if (defOpt.isEmpty()) return Optional.empty();

        NeoForgePlayerStateManager stateManager = RealityMod.getInstance().getPlayerStateManager();
        SimpleEvaluationContext.Builder builder = SimpleEvaluationContext.builder(player.getUUID());

        for (var def : stateManager.getVariableRegistry().all()) {
            if (!stateManager.hasVariableValue(player, def)) continue;
            double val = stateManager.getVariableValue(player, def);
            builder.withVariable(VariableReference.observer(def.id()), val);
            builder.withVariable(VariableReference.player(def.id()), val);
            builder.withVariable(VariableReference.executor(def.id()), val);
        }
        builder.withGameTime(player.serverLevel().getGameTime());

        ConditionEvaluationContext context = builder.build();
        return Optional.of(resolver.resolveBehavior(defOpt.get(), context));
    }

    public ItemStack createItemStack(RealityItemId itemId, int count) {
        return createItemStackOrFallback(itemId, count);
    }

    public ItemStack createItemStackOrFallback(RealityItemId itemId, int count) {
        return registry.find(itemId).map(def -> {
            var carrierLoc = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                    def.defaultCarrier().namespace(), def.defaultCarrier().path());
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(carrierLoc);
            if (item == null || item == net.minecraft.world.item.Items.AIR) {
                item = net.minecraft.world.item.Items.STONE;
            }
            ItemStack stack = new ItemStack(item, Math.max(1, count));
            RealityItemData.setRealityItemId(stack, itemId);
            return stack;
        }).orElseGet(() -> {
            ItemStack fallback = new ItemStack(net.minecraft.world.item.Items.STONE, Math.max(1, count));
            RealityItemData.setRealityItemId(fallback, itemId);
            return fallback;
        });
    }
}
