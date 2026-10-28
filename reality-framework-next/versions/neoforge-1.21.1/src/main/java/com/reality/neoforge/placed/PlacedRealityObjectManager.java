package com.reality.neoforge.placed;

import com.reality.common.placedobject.PlacedRealityObject;
import com.reality.common.placedobject.PlacedRealityObjectStore;
import com.reality.common.reality.resolve.BlockVisualResolver;
import com.reality.core.path.WorldPaths;
import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.core.realityitem.RealityItemId;
import com.reality.core.realityitem.RealityItemRule;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetScope;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.target.BlockTargetIdentity;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.reality.NeoForgeRealityItemService;
import com.reality.neoforge.network.NeoForgeNetworkHandler;
import com.reality.neoforge.path.NeoForgePathProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Server-side manager for placed Reality Objects in the physical Minecraft world.
 * Ensures placed blocks retain their Reality identity, multi-stage visual mimic rules,
 * and restore their original Reality Item when broken.
 */
public class PlacedRealityObjectManager {

    private static PlacedRealityObjectManager instance;

    private final NeoForgePathProvider pathProvider;
    private PlacedRealityObjectStore store;
    private MinecraftServer server;

    public PlacedRealityObjectManager(NeoForgePathProvider pathProvider) {
        this.pathProvider = Objects.requireNonNull(pathProvider, "pathProvider must not be null");
        instance = this;
    }

    public static PlacedRealityObjectManager getInstance() {
        return instance;
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        this.server = event.getServer();
        try {
            WorldPaths worldPaths = pathProvider.resolveWorldPaths(server);
            pathProvider.ensureWorldDirectoriesExist(worldPaths);
            Path placedFile = worldPaths.dataDir().resolve("placed_objects.json");
            this.store = new PlacedRealityObjectStore(placedFile);
            this.store.load();
            RealityMod.LOGGER.info("[RealityFramework] Loaded {} placed Reality Objects from {}",
                    store.size(), placedFile);

        } catch (IOException e) {
            this.store = null;
            RealityMod.LOGGER.error("[RealityFramework] Failed to initialize PlacedRealityObjectManager", e);
        }
    }

    @SubscribeEvent
    public void onServerStarted(net.neoforged.neoforge.event.server.ServerStartedEvent event) {
        // Every ServerStarting listener (including the item definitions) has completed now.
        if (store != null) for (PlacedRealityObject placed : store.all()) {
            publishRulesForPlacedObject(placed.dimension(),new BlockPos(placed.x(),placed.y(),placed.z()),placed.itemId());
        }
    }

    @SubscribeEvent
    public void onLevelSave(LevelEvent.Save event) {
        saveStore();
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        saveStore();
    }

    private synchronized void saveStore() {
        if (store != null) {
            try {
                store.save();
            } catch (IOException e) {
                RealityMod.LOGGER.error("[RealityFramework] Failed to save placed reality objects", e);
            }
        }
    }

    public boolean placeObject(Level level, BlockPos pos, RealityItemId itemId, UUID placedBy, String instanceData) {
        if (level.isClientSide() || store == null) return false;
        String dimension = level.dimension().location().toString();
        PlacedRealityObject placed = new PlacedRealityObject(
                dimension, pos.getX(), pos.getY(), pos.getZ(),
                itemId, placedBy, level.getGameTime(), instanceData
        );
        try { store.putAndSave(placed); }
        catch (IOException error) { RealityMod.LOGGER.error("Placed identity save failed",error); return false; }

        publishRulesForPlacedObject(dimension, pos, itemId);
        return true;
    }

    public Optional<PlacedRealityObject> removeObject(Level level, BlockPos pos) {
        if (level.isClientSide() || store == null) return Optional.empty();
        String dimension = level.dimension().location().toString();
        PlacedRealityObject removed;
        try { removed = store.removeAndSave(dimension, pos.getX(), pos.getY(), pos.getZ()); }
        catch (IOException error) { throw new java.io.UncheckedIOException(error); }
        if (removed != null) {
            cleanupRulesForPosition(dimension, pos);
        }
        return Optional.ofNullable(removed);
    }

    public Optional<PlacedRealityObject> getPlacedObject(Level level, BlockPos pos) {
        if (store == null) return Optional.empty();
        String dimension = level.dimension().location().toString();
        return Optional.ofNullable(store.get(dimension, pos.getX(), pos.getY(), pos.getZ()));
    }

    public void publishRulesForPlacedObject(String dimension, BlockPos pos, RealityItemId itemId) {
        Optional<RealityItemDefinition> defOpt = NeoForgeRealityItemService.getInstance().getRegistry().find(itemId);
        if (defOpt.isEmpty()) {
            return;
        }
        RealityItemDefinition def = defOpt.get();

        if (RealityMod.getInstance() == null || RealityMod.getInstance().getRuleLifecycleManager() == null) {
            return;
        }
        var publishServiceOpt = RealityMod.getInstance().getRuleLifecycleManager().getPublishService();
        if (publishServiceOpt.isEmpty()) {
            return;
        }
        var publishService = publishServiceOpt.get();

        String dimNamespace = dimension.contains(":") ? dimension.split(":")[0] : "minecraft";
        String dimPath = dimension.contains(":") ? dimension.substring(dimension.indexOf(':') + 1) : dimension;

        BlockTargetIdentity identity = BlockTargetIdentity.of(
                dimNamespace, dimPath, pos.getX(), pos.getY(), pos.getZ()
        );
        TargetKey instanceKey = identity.toInstanceKey();
        String rulePrefix = "placed_" + UUID.nameUUIDFromBytes(instanceKey.asString().getBytes(java.nio.charset.StandardCharsets.UTF_8));

        List<RuleDefinition> replacements = new java.util.ArrayList<>();

            int stageIndex = 1;
            for (RealityItemRule itemRule : def.rules()) {
                String visualBlock = null;
                if (itemRule.behaviorOverride().isPresent() && itemRule.behaviorOverride().get().placementBlock().isPresent()) {
                    visualBlock = itemRule.behaviorOverride().get().placementBlock().get().asString();
                } else if (itemRule.visualOverride().isPresent() && itemRule.visualOverride().get().displayCarrier().isPresent()) {
                    visualBlock = itemRule.visualOverride().get().displayCarrier().get().asString();
                }

                if (visualBlock != null && !visualBlock.isBlank()) {
                    var blockId = net.minecraft.resources.ResourceLocation.tryParse(visualBlock);
                    if (blockId == null || !net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(blockId)) continue;
                    RuleId ruleId = RuleId.of("reality", rulePrefix + "_s" + stageIndex);
                    RuleDefinition ruleDef = new RuleDefinition(
                            ruleId,
                            "放置对象异化 " + itemId.path() + " #" + stageIndex,
                            "Placed Reality Object " + itemId.asString(),
                            TargetSelector.instance(instanceKey),
                            itemRule.priority(),
                            stageIndex,
                            1,
                            0,
                            true,
                            itemRule.condition(),
                            Map.of(BlockVisualResolver.VISUAL_BLOCK_PROPERTY, RulePropertyValue.text(visualBlock)),
                            List.of()
                    );
                    replacements.add(ruleDef);
                    stageIndex++;
                }
            }
        var publishResult = publishService.publishScoped(publishService.getPublishedRuleSet().version(),
                r -> ownsPlacedRule(r,instanceKey,pos), replacements,"Placed Reality Object " + itemId.asString());
        if (publishResult.success()) {
            NeoForgeNetworkHandler.broadcastPublishedRules(publishService.getPublishedRuleSet());
        } else RealityMod.LOGGER.warn("Placed visual update refused, preserving rules: {}",publishResult.errors());
    }

    private void cleanupRulesForPosition(String dimension, BlockPos pos) {
        if (RealityMod.getInstance() == null || RealityMod.getInstance().getRuleLifecycleManager() == null) {
            return;
        }
        var publishServiceOpt = RealityMod.getInstance().getRuleLifecycleManager().getPublishService();
        if (publishServiceOpt.isEmpty()) {
            return;
        }
        var publishService = publishServiceOpt.get();

        String dimNamespace = dimension.contains(":") ? dimension.split(":")[0] : "minecraft";
        String dimPath = dimension.contains(":") ? dimension.substring(dimension.indexOf(':') + 1) : dimension;
        BlockTargetIdentity identity = BlockTargetIdentity.of(dimNamespace, dimPath, pos.getX(), pos.getY(), pos.getZ());
        TargetKey instanceKey = identity.toInstanceKey();

        var publishResult = publishService.publishScoped(publishService.getPublishedRuleSet().version(),
                r -> ownsPlacedRule(r,instanceKey,pos),List.of(),"Cleaned up placed object " + pos.toShortString());
        if (publishResult.success()) {
            NeoForgeNetworkHandler.broadcastPublishedRules(publishService.getPublishedRuleSet());
        }
    }

    private static boolean ownsPlacedRule(RuleDefinition r, TargetKey key, BlockPos pos) {
        if (r.target().scope() != TargetScope.INSTANCE || !key.equals(r.target().key()) || !r.id().namespace().equals("reality")) return false;
        String current = "placed_" + UUID.nameUUIDFromBytes(key.asString().getBytes(java.nio.charset.StandardCharsets.UTF_8)) + "_s";
        String legacy = "placed_" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ() + "_s";
        return r.id().path().matches(java.util.regex.Pattern.quote(current) + "[0-9]+") || r.id().path().matches(java.util.regex.Pattern.quote(legacy) + "[0-9]+");
    }
}
