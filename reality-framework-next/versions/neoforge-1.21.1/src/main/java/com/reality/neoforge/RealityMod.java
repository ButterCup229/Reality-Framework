package com.reality.neoforge;

import com.reality.core.path.ClientPaths;
import com.reality.core.metadata.RealityVersions;
import com.reality.core.path.WorldPaths;
import com.reality.neoforge.path.NeoForgePathProvider;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

/**
 * Main entrypoint for the Reality Framework NeoForge 1.21.1 adapter.
 */
@Mod(RealityMod.MOD_ID)
public class RealityMod {
    public static final String MOD_ID = "reality";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static RealityMod INSTANCE;

    private final NeoForgePathProvider pathProvider;
    private final com.reality.neoforge.storage.NeoForgePlayerStateManager playerStateManager;
    private final com.reality.neoforge.rule.NeoForgeRuleLifecycleManager ruleLifecycleManager;
    private final com.reality.neoforge.placed.PlacedRealityObjectManager placedRealityObjectManager;

    // T18 (Gate 2.5) Subsystems
    private final com.reality.common.holder.VariableHolderService variableHolderService;
    private final com.reality.neoforge.holder.NeoForgeHolderBridge holderBridge;
    private final com.reality.common.event.EventDispatcher eventDispatcher;
    private final com.reality.common.scheduler.GlobalSchedulerService globalScheduler;
    private final com.reality.neoforge.action.NeoForgeActionExecutor actionExecutor;
    private final com.reality.neoforge.event.NeoForgeEventBridge eventBridge;

    // Stage B (T18 Gate 2.5) Lifecycle and Storage Services
    private com.reality.common.event.store.EventRuleStore eventRuleStore;
    private com.reality.common.event.publish.EventRulePublishService eventRulePublishService;
    private com.reality.common.world.JsonWorldVariableStorage worldVariableStorage;
    private com.reality.common.scheduler.JsonSchedulerStorage schedulerStorage;

    private net.minecraft.server.MinecraftServer currentServer;

    public static final net.neoforged.neoforge.registries.DeferredRegister.Items ITEMS =
            net.neoforged.neoforge.registries.DeferredRegister.createItems(MOD_ID);

    public static final net.neoforged.neoforge.registries.DeferredItem<com.reality.neoforge.item.tool.CreatorToolItem> CREATOR_TOOL =
            ITEMS.registerItem("creator_tool", com.reality.neoforge.item.tool.CreatorToolItem::new,
                    new net.minecraft.world.item.Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.EPIC));

    public static final net.neoforged.neoforge.registries.DeferredItem<com.reality.neoforge.item.blueprint.BlueprintItem> CRAFTED_ITEM =
            ITEMS.registerItem("crafted_item", com.reality.neoforge.item.blueprint.BlueprintItem::new,
                    new net.minecraft.world.item.Item.Properties().stacksTo(64));

    // Visual carrier for creator-authored rules. Intentionally has no built-in use action.
    public static final net.neoforged.neoforge.registries.DeferredItem<com.reality.neoforge.item.animation.TimepieceItem> TIMEPIECE =
            ITEMS.registerItem("timepiece", com.reality.neoforge.item.animation.TimepieceItem::new, new net.minecraft.world.item.Item.Properties()
                    .stacksTo(1).rarity(net.minecraft.world.item.Rarity.RARE));

    public static RealityMod getInstance() {
        return INSTANCE;
    }

    public RealityMod(IEventBus modEventBus, net.neoforged.fml.ModContainer modContainer) {
        INSTANCE = this;
        com.reality.neoforge.creator.building.BuildingMemoryConfig.register(modContainer);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            com.reality.neoforge.client.refresh.ClientRenderConfig.register(modContainer);
        }
        ITEMS.register(modEventBus);
        com.reality.neoforge.item.blueprint.BlueprintBlocks.register(modEventBus);
        modEventBus.addListener((net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey().equals(net.minecraft.world.item.CreativeModeTabs.TOOLS_AND_UTILITIES)) {
                event.accept(TIMEPIECE);
            }
        });
        this.pathProvider = new NeoForgePathProvider();
        this.playerStateManager = new com.reality.neoforge.storage.NeoForgePlayerStateManager(pathProvider);
        this.ruleLifecycleManager = new com.reality.neoforge.rule.NeoForgeRuleLifecycleManager(pathProvider);
        this.placedRealityObjectManager = new com.reality.neoforge.placed.PlacedRealityObjectManager(pathProvider);

        // Initialize T18 core and adapter services
        this.variableHolderService = new com.reality.common.holder.VariableHolderService(
                variableId -> playerStateManager.getVariableRegistry().find(variableId),
                true
        );
        this.holderBridge = new com.reality.neoforge.holder.NeoForgeHolderBridge(variableHolderService, playerStateManager);
        this.eventDispatcher = new com.reality.common.event.EventDispatcher();
        this.actionExecutor = new com.reality.neoforge.action.NeoForgeActionExecutor(() -> currentServer);
        this.eventDispatcher.setActionExecutionHandler(actionExecutor);
        this.eventDispatcher.setTargetResolver((selector, context) -> {
            if (selector == null) return java.util.List.of();
            return switch (selector.type()) {
                case ALL_PLAYERS_WITH_VARIABLE -> resolveAllPlayersWithVariable(selector);
                case ENTITIES_BY_TYPE -> resolveEntitiesByType(selector, context);
                case ENTITIES_BY_TAG -> resolveEntitiesByTag(selector, context);
                case RADIUS -> resolveEntitiesInRadius(selector, context);
                default -> java.util.List.of();
            };
        });

        this.globalScheduler = new com.reality.common.scheduler.GlobalSchedulerService(
                eventDispatcher,
                playerId -> {
                    if (currentServer != null) {
                        try {
                            net.minecraft.server.level.ServerPlayer p = currentServer.getPlayerList().getPlayer(java.util.UUID.fromString(playerId));
                            return holderBridge.ofPlayer(p);
                        } catch (Exception ignored) {}
                    }
                    return null;
                },
                variableHolderService.getWorldHolder()
        );
        this.eventBridge = new com.reality.neoforge.event.NeoForgeEventBridge(eventDispatcher, globalScheduler, holderBridge);

        provisionClientDirectoriesIfNeeded();

        LOGGER.info("[RealityFramework] Initialized Reality Framework v{} (Program: {}, Data: v{}, Protocol: v{}, Resource: v{}, Adapter: {})",
                RealityVersions.PROGRAM_VERSION,
                RealityVersions.PROGRAM_VERSION,
                RealityVersions.DATA_VERSION,
                RealityVersions.PROTOCOL_VERSION,
                RealityVersions.RESOURCE_FORMAT_VERSION,
                RealityVersions.MC_ADAPTER_VERSION
        );

        modEventBus.addListener(this::onCommonSetup);
        modEventBus.addListener(com.reality.neoforge.network.NeoForgeNetworkHandler::register);

        if (FMLEnvironment.dist == Dist.CLIENT) {
            modEventBus.addListener(com.reality.neoforge.client.resource.ClientPublishedItemAssets::addPack);
            modEventBus.addListener(com.reality.neoforge.client.resource.ClientPublishedItemAssets::registerModels);
            modEventBus.addListener(com.reality.neoforge.client.resource.ClientPublishedItemAssets::baked);
            com.reality.neoforge.client.resource.ClientPublishedItemAssets.initialize();
            modEventBus.addListener(com.reality.neoforge.client.ui.hud.RealityHudOverlay::registerLayers);
            modEventBus.addListener(com.reality.neoforge.client.key.RealityKeyMappings::register);
            modEventBus.addListener(com.reality.neoforge.client.render.block.BlockModelBakingHandler::onModifyBakingResult);
            modEventBus.addListener(com.reality.neoforge.client.render.item.RealityItemModelBakingHandler::onModifyBakingResult);
            NeoForge.EVENT_BUS.addListener(com.reality.neoforge.client.key.RealityKeyMappings::onClientTick);
            NeoForge.EVENT_BUS.addListener(com.reality.neoforge.client.command.RealityClientCommands::register);
            NeoForge.EVENT_BUS.addListener(com.reality.neoforge.client.ui.tooltip.RealityItemTooltipHandler::onItemTooltip);
            NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientTickEvent.Post event) ->
                    com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().onClientTick());
            NeoForge.EVENT_BUS.addListener(
                    com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance()::onChunkLoad);
            NeoForge.EVENT_BUS.addListener(
                    com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance()::onChunkUnload);
            NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientTickEvent.Post event) ->
                    com.reality.neoforge.client.raycast.ClientRealityRaycastService.getInstance().updateTargetPicking(1.0f));

            // Initialize M3 client visual bridge
            com.reality.neoforge.client.state.ClientPublishedRuleCache.getInstance().addListener(() ->
                    com.reality.neoforge.client.render.block.ClientBlockVisualManager.getInstance().updateVisualOverrides());
            com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().addListener((varId, oldVal, newVal) -> {
                if (com.reality.neoforge.client.state.ClientPublishedRuleCache.getInstance()
                        .getDependencyIndex().isThresholdCrossed(varId, oldVal, newVal)) {
                    com.reality.neoforge.client.render.block.ClientBlockVisualManager.getInstance().updateVisualOverrides();
                }
            });

            // Initialize M5 client collision proxy manager
            com.reality.neoforge.client.collision.ClientCollisionManager.getInstance();

            // Initialize Phase 1 client entity visual manager
            com.reality.neoforge.client.render.entity.ClientEntityVisualManager.getInstance();
        }

        NeoForge.EVENT_BUS.addListener(com.reality.neoforge.command.RealityServerCommands::register);
        NeoForge.EVENT_BUS.addListener(com.reality.neoforge.item.animation.ItemAnimationCommands::register);
        NeoForge.EVENT_BUS.register(this);
        NeoForge.EVENT_BUS.register(eventBridge);
        NeoForge.EVENT_BUS.register(playerStateManager);
        NeoForge.EVENT_BUS.register(ruleLifecycleManager);
        NeoForge.EVENT_BUS.register(com.reality.neoforge.item.reality.RealityItemInteractionHandler.class);
        NeoForge.EVENT_BUS.register(com.reality.neoforge.container.PersonalContainerInteractionHandler.class);

        // M6 / T14 Break, Drop, and Place settlement handlers
        NeoForge.EVENT_BUS.register(new com.reality.neoforge.blockbreak.NeoForgeBreakHandler());
        NeoForge.EVENT_BUS.register(new com.reality.neoforge.drop.NeoForgeDropHandler());
        NeoForge.EVENT_BUS.register(new com.reality.neoforge.place.NeoForgePlaceHandler());

        // M7 / T16 Resource distribution manager
        NeoForge.EVENT_BUS.register(com.reality.neoforge.server.resource.NeoForgeServerResourceManager.getInstance());

        // Placed Reality Object Manager
        NeoForge.EVENT_BUS.register(placedRealityObjectManager);
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(com.reality.neoforge.compat.SophisticatedBuildingInventoryCompat::initialize);
        LOGGER.info("[RealityFramework] Common setup complete. Data boundaries verified.");
    }

    private void provisionClientDirectoriesIfNeeded() {
        if (FMLEnvironment.dist != Dist.CLIENT) {
            return;
        }

        try {
            ClientPaths clientPaths = pathProvider.provisionClientDirectories();
            LOGGER.info("[RealityFramework] Provisioned client Reality data directory at: {}", clientPaths.rootDir());
            com.reality.neoforge.client.resource.NeoForgeClientResourceManager.getInstance().initialize(clientPaths.cacheDir());
            try {com.reality.neoforge.client.ui.hud.ClientHudConfig.getInstance().load(net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("reality-hud.json"));}
            catch(java.io.IOException e){LOGGER.error("HUD preferences could not be loaded; original file preserved",e);}
            try {com.reality.neoforge.client.media.ClientMediaSettings.getInstance().load(net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("reality-media.json"));}
            catch(java.io.IOException e){LOGGER.error("Media preferences could not be loaded; original file preserved",e);}
        } catch (IOException exception) {
            LOGGER.error("[RealityFramework] Failed to provision client Reality directory", exception);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onServerStarting(ServerStartingEvent event) {
        this.currentServer = event.getServer();
        if (event.getServer().isSingleplayer()) {
            event.getServer().setUsesAuthentication(false);
            LOGGER.info("[RealityFramework] Configured integrated server online authentication to false for LAN play");
        }
        try {
            WorldPaths worldPaths = pathProvider.resolveWorldPaths(event.getServer());
            pathProvider.ensureWorldDirectoriesExist(worldPaths);
            LOGGER.info("[RealityFramework] Provisioned world Reality data directory at: {}", worldPaths.rootDir());

            // Initialize Stage B event rule and scheduler storage
            java.nio.file.Path dataDir = worldPaths.dataDir();
            com.reality.neoforge.creator.editor.CreatorWorkbenchService.start(event.getServer(),dataDir);
            com.reality.neoforge.creator.editor.ExternalEditorService.start(event.getServer(),dataDir);
            this.eventRuleStore = new com.reality.common.event.store.EventRuleStore(dataDir);
            this.eventRulePublishService = new com.reality.common.event.publish.EventRulePublishService(eventRuleStore);
            this.eventRulePublishService.initializationFailure().ifPresent(error ->
                    LOGGER.error("[RealityFramework] Event-rule storage is unhealthy; editing and publishing are disabled: {}", error)
            );
            this.worldVariableStorage = new com.reality.common.world.JsonWorldVariableStorage(dataDir);
            this.schedulerStorage = new com.reality.common.scheduler.JsonSchedulerStorage(dataDir);

            // 1. Restore world variables
            this.worldVariableStorage.load(variableHolderService.getWorldHolder());

            // 2. Align to vanilla's persisted world clock, then restore both
            // accumulated active time and trigger positions.  The older v1 file
            // is migrated by JsonSchedulerStorage without inventing a trigger.
            this.globalScheduler.setCurrentGameTime(event.getServer().overworld().getGameTime());
            this.globalScheduler.restoreState(this.schedulerStorage.loadState());

            // 3. Load published rules and sync to EventDispatcher & GlobalSchedulerService
            syncPublishedEventRules();

            // 4. Hook publish callback to re-sync
            this.eventRulePublishService.addListener(publishedSet -> syncPublishedEventRules());

            // 5. Initialize M7 Personal Containers
            com.reality.neoforge.container.NeoForgePersonalContainerService.getInstance().initialize(event.getServer());

            // 6. Initialize Reality Object Service (Persistence & Spatial tracking)
            com.reality.neoforge.realityobject.NeoForgeRealityObjectService.getInstance().initialize(event.getServer());

            // 7. Initialize M7 T16 Resource Distribution
            com.reality.neoforge.server.resource.NeoForgeServerResourceManager.getInstance().initialize(worldPaths.assetsDir());

            // 8. Initialize M8 Custom Reality Item Data-Driven Store
            java.nio.file.Path itemDir = worldPaths.dataDir().resolve("items");
            com.reality.neoforge.item.reality.NeoForgeRealityItemService.getInstance().initialize(itemDir);
        } catch (IOException e) {
            LOGGER.error("[RealityFramework] Failed to provision world Reality directory", e);
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
            com.reality.neoforge.item.reality.NeoForgeRealityItemService.getInstance().syncToPlayer(player);
            com.reality.neoforge.creator.editor.CreatorWorkbenchService.syncItems(player);
        }
    }

    public void syncPublishedEventRules() {
        if (eventRuleStore == null) return;
        try {
            com.reality.core.event.PublishedEventRuleSet published = eventRulePublishService != null
                    ? eventRulePublishService.getPublishedRuleSet()
                    : eventRuleStore.loadPublishedRuleSet().orElse(null);
            eventDispatcher.clearRules();
            globalScheduler.clearIntervalEvents();
            if (published != null) {
                for (com.reality.core.event.EventActionRule rule : published.rules()) {
                    if (rule.enabled()) {
                        eventDispatcher.registerRule(rule);
                        if (rule.eventType() == com.reality.core.event.EventType.INTERVAL) {
                            com.reality.core.event.EventDefinition def = com.reality.core.event.EventDefinition.interval(
                                    rule.eventId(),
                                    rule.timeSource(),
                                    rule.intervalTicks(),
                                    rule.ruleId()
                            );
                            globalScheduler.registerIntervalEvent(def);
                        }
                    }
                }
                LOGGER.info("[RealityFramework] Loaded and synced {} published event rules (version {})",
                        published.rules().size(), published.version());
            }
        } catch (Exception e) {
            LOGGER.error("[RealityFramework] Failed to sync published event rules", e);
        }
    }

    @SubscribeEvent
    public void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        com.reality.neoforge.creator.editor.CreatorWorkbenchService.stop();
        com.reality.neoforge.creator.editor.ExternalEditorService.stop();
        if (this.worldVariableStorage != null) {
            try {
                this.worldVariableStorage.save(variableHolderService.getWorldHolder());
            } catch (Exception e) {
                LOGGER.error("[RealityFramework] Failed to save world variables on stopping", e);
            }
        }
        if (this.schedulerStorage != null && this.globalScheduler != null) {
            try {
                this.schedulerStorage.saveState(this.globalScheduler.getStateSnapshot());
            } catch (Exception e) {
                LOGGER.error("[RealityFramework] Failed to save scheduler active times on stopping", e);
            }
        }
        com.reality.neoforge.realityobject.NeoForgeRealityObjectService.getInstance().shutdown();
        com.reality.neoforge.container.NeoForgePersonalContainerService.getInstance().shutdown();
        this.currentServer = null;
    }

    @SubscribeEvent
    public void onLevelSave(net.neoforged.neoforge.event.level.LevelEvent.Save event) {
        com.reality.neoforge.container.NeoForgePersonalContainerService.getInstance().flushAll();
        com.reality.neoforge.realityobject.NeoForgeRealityObjectService.getInstance().flushAll();
    }

    public NeoForgePathProvider getPathProvider() {
        return pathProvider;
    }

    public com.reality.neoforge.storage.NeoForgePlayerStateManager getPlayerStateManager() {
        return playerStateManager;
    }

    public com.reality.neoforge.rule.NeoForgeRuleLifecycleManager getRuleLifecycleManager() {
        return ruleLifecycleManager;
    }

    public com.reality.common.holder.VariableHolderService getVariableHolderService() {
        return variableHolderService;
    }

    public com.reality.common.event.EventDispatcher getEventDispatcher() {
        return eventDispatcher;
    }

    public com.reality.common.scheduler.GlobalSchedulerService getGlobalScheduler() {
        return globalScheduler;
    }

    public com.reality.neoforge.holder.NeoForgeHolderBridge getHolderBridge() {
        return holderBridge;
    }

    public com.reality.neoforge.action.NeoForgeActionExecutor getActionExecutor() {
        return actionExecutor;
    }

    public com.reality.common.event.store.EventRuleStore getEventRuleStore() {
        return eventRuleStore;
    }

    public com.reality.common.event.publish.EventRulePublishService getEventRulePublishService() {
        return eventRulePublishService;
    }

    public com.reality.common.world.JsonWorldVariableStorage getWorldVariableStorage() {
        return worldVariableStorage;
    }

    public com.reality.common.scheduler.JsonSchedulerStorage getSchedulerStorage() {
        return schedulerStorage;
    }

    public com.reality.neoforge.placed.PlacedRealityObjectManager getPlacedRealityObjectManager() {
        return placedRealityObjectManager;
    }

    private static final int SELECTOR_HARD_LIMIT = 64;

    private java.util.List<com.reality.core.holder.VariableHolder> resolveAllPlayersWithVariable(com.reality.core.selector.TargetSelectorDefinition selector) {
        if (selector.argument() == null) return java.util.List.of();
        try {
            com.reality.core.id.VariableId variableId = com.reality.core.id.VariableId.parse(selector.argument());
            if (currentServer != null) {
                return currentServer.getPlayerList().getPlayers().stream()
                        .map(holderBridge::ofPlayer)
                        .filter(holder -> holder != null && holder.has(variableId))
                        .limit(SELECTOR_HARD_LIMIT)
                        .toList();
            }
            return variableHolderService.getHolders(com.reality.core.holder.HolderType.PLAYER).stream()
                    .filter(holder -> holder.has(variableId))
                    .limit(SELECTOR_HARD_LIMIT)
                    .toList();
        } catch (IllegalArgumentException invalidVariableId) {
            LOGGER.warn("[RealityFramework] Ignoring ALL_PLAYERS_WITH_VARIABLE selector with invalid id: {}", selector.argument());
            return java.util.List.of();
        }
    }

    private java.util.List<com.reality.core.holder.VariableHolder> resolveEntitiesByType(com.reality.core.selector.TargetSelectorDefinition selector, com.reality.core.event.EventContext context) {
        if (selector.argument() == null || currentServer == null) return java.util.List.of();
        String targetType = selector.argument().toLowerCase().trim();
        java.util.List<com.reality.core.holder.VariableHolder> results = new java.util.ArrayList<>();

        for (net.minecraft.server.level.ServerLevel level : currentServer.getAllLevels()) {
            for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
                String typeStr = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().toLowerCase();
                if (typeStr.equals(targetType) || typeStr.endsWith(":" + targetType) || entity.getType().getDescriptionId().toLowerCase().contains(targetType)) {
                    results.add(holderBridge.ofEntity(entity));
                    if (results.size() >= SELECTOR_HARD_LIMIT) {
                        return results;
                    }
                }
            }
        }
        return results;
    }

    private java.util.List<com.reality.core.holder.VariableHolder> resolveEntitiesByTag(com.reality.core.selector.TargetSelectorDefinition selector, com.reality.core.event.EventContext context) {
        if (selector.argument() == null || currentServer == null) return java.util.List.of();
        String targetTag = selector.argument().trim();
        java.util.List<com.reality.core.holder.VariableHolder> results = new java.util.ArrayList<>();

        for (net.minecraft.server.level.ServerLevel level : currentServer.getAllLevels()) {
            for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
                if (entity.getTags().contains(targetTag)) {
                    results.add(holderBridge.ofEntity(entity));
                    if (results.size() >= SELECTOR_HARD_LIMIT) {
                        return results;
                    }
                }
            }
        }
        return results;
    }

    private java.util.List<com.reality.core.holder.VariableHolder> resolveEntitiesInRadius(com.reality.core.selector.TargetSelectorDefinition selector, com.reality.core.event.EventContext context) {
        if (currentServer == null) return java.util.List.of();
        double radius = 16.0;
        if (selector.argument() != null && !selector.argument().isBlank()) {
            try {
                radius = Math.max(1.0, Math.min(128.0, Double.parseDouble(selector.argument())));
            } catch (NumberFormatException ignored) {}
        }

        net.minecraft.world.entity.Entity anchorEntity = findAnchorEntity(context);
        if (anchorEntity == null) {
            return java.util.List.of();
        }

        net.minecraft.world.phys.AABB box = anchorEntity.getBoundingBox().inflate(radius);
        java.util.List<net.minecraft.world.entity.Entity> entities = anchorEntity.level().getEntities(anchorEntity, box, e -> true);
        return entities.stream()
                .limit(SELECTOR_HARD_LIMIT)
                .map(holderBridge::ofEntity)
                .toList();
    }

    private net.minecraft.world.entity.Entity findAnchorEntity(com.reality.core.event.EventContext context) {
        if (currentServer == null) return null;
        for (java.util.Optional<com.reality.core.holder.VariableHolder> opt : java.util.List.of(context.observerHolder(), context.executorHolder(), context.targetHolder())) {
            if (opt.isPresent()) {
                String holderId = opt.get().holderId();
                try {
                    java.util.UUID uuid = java.util.UUID.fromString(holderId);
                    net.minecraft.server.level.ServerPlayer player = currentServer.getPlayerList().getPlayer(uuid);
                    if (player != null) return player;
                    for (net.minecraft.server.level.ServerLevel level : currentServer.getAllLevels()) {
                        net.minecraft.world.entity.Entity e = level.getEntity(uuid);
                        if (e != null) return e;
                    }
                } catch (Exception ignored) {}
            }
        }
        return null;
    }
}
