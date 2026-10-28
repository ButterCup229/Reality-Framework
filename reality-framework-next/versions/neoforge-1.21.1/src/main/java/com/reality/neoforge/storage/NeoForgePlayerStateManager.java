package com.reality.neoforge.storage;

import com.reality.common.playerstate.PlayerStateService;
import com.reality.common.playerstate.PlayerVariableState;
import com.reality.common.editor.variable.JsonVariableDefinitionStorage;
import com.reality.common.editor.variable.VariableDefinitionStorageException;
import com.reality.common.editor.variable.VariableEditorService;
import com.reality.common.storage.JsonPlayerStateStorage;
import com.reality.common.storage.PlayerStateStorage;
import com.reality.common.storage.PlayerStateStorageException;
import com.reality.common.storage.migration.PlayerStateMigrationRegistry;
import com.reality.common.variable.DefaultVariableRegistry;
import com.reality.common.variable.VariableRegistry;
import com.reality.core.path.WorldPaths;
import com.reality.core.variable.VariableDefinition;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.NeoForgeNetworkHandler;
import com.reality.neoforge.path.NeoForgePathProvider;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * NeoForge 1.21.1 platform manager binding server lifecycle and player events to {@link PlayerStateService}.
 */
public class NeoForgePlayerStateManager {

    public static final String PLAYERS_DIR_NAME = "players";

    private final NeoForgePathProvider pathProvider;
    private final VariableRegistry variableRegistry;
    private final PlayerStateMigrationRegistry migrationRegistry;
    private PlayerStateService playerStateService;
    private JsonVariableDefinitionStorage definitionStorage;
    private MinecraftServer server;
    private final Map<UUID,Long> statusDeadlines=new java.util.HashMap<>();
    private PlayerVariableState timed(PlayerVariableState state){state.clock(()->server==null?0:server.overworld().getGameTime());return state;}
    private void scheduleStatuses(PlayerVariableState state){
        long next=state.modifiers().stream().mapToLong(com.reality.core.holder.TemporaryModifier::expiresAt).min().orElse(Long.MAX_VALUE);
        if(next==Long.MAX_VALUE)statusDeadlines.remove(state.getPlayerId());else statusDeadlines.put(state.getPlayerId(),next);
    }
    public void syncStatuses(ServerPlayer player,java.util.List<com.reality.core.holder.TemporaryModifier> before){
        var state=requireActiveState(player);var ids=new java.util.HashSet<com.reality.core.id.VariableId>();
        for(var e:before)ids.add(com.reality.core.id.VariableId.parse(e.variable()));
        for(var e:state.modifiers())ids.add(com.reality.core.id.VariableId.parse(e.variable()));
        for(var id:ids){var value=state.effectiveRaw(id);if(value.isPresent())NeoForgeNetworkHandler.sendUpdate(player,id,value.getAsDouble());else NeoForgeNetworkHandler.sendRemoval(player,id);}
        scheduleStatuses(state);
    }
    @SubscribeEvent public void tickStatuses(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event){
        expireStatuses();
    }
    /** Settle past expirations before changing event subscriptions; new rules do not receive old expiries. */
    public void expireStatuses(){
        if(server==null||statusDeadlines.isEmpty()||playerStateService==null)return;
        long now=server.overworld().getGameTime();var due=new java.util.ArrayList<UUID>();
        statusDeadlines.forEach((id,at)->{if(at<=now)due.add(id);});
        for(var id:due){statusDeadlines.remove(id);var state=playerStateService.get(id).orElse(null);if(state==null)continue;
            var before=state.modifiers();state.expireModifiers();
            var player=server.getPlayerList().getPlayer(id);if(player!=null)syncStatuses(player,before);else scheduleStatuses(state);
        }
    }

    /** Revoke only obsolete rule contributions; base values and unrelated states stay intact. */
    public void retainRuleStatuses(java.util.function.Predicate<com.reality.core.holder.RuleEffectSource> active){
        if(server==null||playerStateService==null)return;
        for(var state:playerStateService.getActiveStates()){
            var before=state.modifiers();var after=before.stream().filter(m->active.test(m.source())).toList();
            if(after.equals(before))continue;
            state.modifiers(after);var player=server.getPlayerList().getPlayer(state.getPlayerId());
            if(player!=null)syncStatuses(player,before);else scheduleStatuses(state);
        }
    }

    public NeoForgePlayerStateManager(NeoForgePathProvider pathProvider) {
        this(pathProvider, new DefaultVariableRegistry(), new PlayerStateMigrationRegistry());
    }

    public NeoForgePlayerStateManager(
            NeoForgePathProvider pathProvider,
            VariableRegistry variableRegistry,
            PlayerStateMigrationRegistry migrationRegistry
    ) {
        this.pathProvider = Objects.requireNonNull(pathProvider, "pathProvider must not be null");
        this.variableRegistry = Objects.requireNonNull(variableRegistry, "variableRegistry must not be null");
        this.migrationRegistry = Objects.requireNonNull(migrationRegistry, "migrationRegistry must not be null");
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        try {
            WorldPaths worldPaths = pathProvider.resolveWorldPaths(event.getServer());
            pathProvider.ensureWorldDirectoriesExist(worldPaths);

            Path playersDir = worldPaths.dataDir().resolve(PLAYERS_DIR_NAME).normalize();
            pathProvider.getPathService().validatePathSafety(playersDir, worldPaths.dataDir(), null);
            Files.createDirectories(playersDir);

            this.definitionStorage = new JsonVariableDefinitionStorage(worldPaths.dataDir(), pathProvider.getPathService());
            for (VariableDefinition definition : definitionStorage.load()) {
                variableRegistry.register(definition);
            }
            PlayerStateStorage storage = new JsonPlayerStateStorage(playersDir, pathProvider.getPathService(), migrationRegistry);
            this.playerStateService = new PlayerStateService(storage, variableRegistry);
            this.server = event.getServer();

            RealityMod.LOGGER.info("[RealityFramework] Initialized PlayerStateService at: {} with {} variable definitions",
                    playersDir, variableRegistry.all().size());
        } catch (IOException e) {
            RealityMod.LOGGER.error("[RealityFramework] Failed to initialize PlayerStateService", e);
        }
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (playerStateService == null) {
            return;
        }

        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            UUID playerId = serverPlayer.getUUID();
            try {
                PlayerVariableState state = timed(playerStateService.getOrCreate(playerId));
                state.modifiers(state.modifiers().stream().filter(e->e.expiresAt()>state.gameTime()&&com.reality.neoforge.creator.rule.ExternalRuleService.statusSourceActive(e.source())).toList());scheduleStatuses(state);
                NeoForgeNetworkHandler.sendDefinitions(serverPlayer, variableRegistry.all());
                NeoForgeNetworkHandler.sendCreatorPermission(serverPlayer,
                        serverPlayer.hasPermissions(VariableEditorService.CREATOR_PERMISSION_LEVEL));
                NeoForgeNetworkHandler.sendSnapshot(serverPlayer, state, variableRegistry.all());
                RealityMod.LOGGER.debug("[RealityFramework] Loaded and sent variable definitions & snapshot for player {}", playerId);
            } catch (PlayerStateStorageException e) {
                RealityMod.LOGGER.error("[RealityFramework] Failed to load/sync variable state for player " + playerId, e);
            }
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (playerStateService == null) {
            return;
        }

        UUID playerId = event.getEntity().getUUID();
        statusDeadlines.remove(playerId);
        try {
            playerStateService.unload(playerId);
            RealityMod.LOGGER.debug("[RealityFramework] Saved and unloaded variable state for player {}", playerId);
        } catch (PlayerStateStorageException e) {
            RealityMod.LOGGER.error("[RealityFramework] Failed to save variable state on logout for player " + playerId, e);
        }
    }

    @SubscribeEvent
    public void onLevelSave(LevelEvent.Save event) {
        if (playerStateService == null) {
            return;
        }

        // Only trigger global player save when the primary overworld level saves
        if (event.getLevel() instanceof ServerLevel serverLevel && serverLevel.dimension() == Level.OVERWORLD) {
            try {
                playerStateService.saveAll();
                RealityMod.LOGGER.debug("[RealityFramework] Saved all active player variable states on level save");
            } catch (PlayerStateStorageException e) {
                RealityMod.LOGGER.error("[RealityFramework] Failed to save player variable states during level save", e);
            }
        }
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        try {
            if (playerStateService != null) {
                playerStateService.unloadAll();
                RealityMod.LOGGER.info("[RealityFramework] Flushed and unloaded all player variable states on server shutdown");
            }
        } catch (PlayerStateStorageException e) {
            RealityMod.LOGGER.error("[RealityFramework] Failed to flush player states during server stop", e);
        } finally {
            this.server = null;
            statusDeadlines.clear();
            this.definitionStorage = null;
        }
    }

    /**
     * Persists a creator edit before making it visible in the live registry.
     * This prevents a successful UI action from becoming an in-memory-only
     * definition that vanishes at the next server restart.
     */
    public void saveDefinition(VariableDefinition definition) throws VariableDefinitionStorageException {
        Objects.requireNonNull(definition, "definition must not be null");
        if (definitionStorage == null) {
            throw new IllegalStateException("Variable definition storage has not been initialized");
        }
        var previous = variableRegistry.find(definition.id());
        if (previous.isPresent() && previous.get().domain() != definition.domain())
            throw new IllegalStateException("已有数值不能直接改变归属分区；请新建数值并显式迁移");

        Map<com.reality.core.id.VariableId, VariableDefinition> nextDefinitions = new LinkedHashMap<>();
        for (VariableDefinition existing : variableRegistry.all()) {
            nextDefinitions.put(existing.id(), existing);
        }
        nextDefinitions.put(definition.id(), definition);

        // Disk first: if this fails, connected clients and in-memory state stay unchanged.
        definitionStorage.save(nextDefinitions.values());
        variableRegistry.register(definition);
        reconcileActiveDefinition(definition);
    }

    /** Atomic additive import. Existing definitions and all holder values are preserved. */
    public void ensureDefinitions(java.util.Collection<VariableDefinition> definitions) throws VariableDefinitionStorageException {
        importDefinitions(definitions, false);
    }

    /** Explicit publication updates definitions, without granting values or resetting them to defaults. */
    public void publishDefinitions(java.util.Collection<VariableDefinition> definitions) throws VariableDefinitionStorageException {
        importDefinitions(definitions, true);
    }

    private void importDefinitions(java.util.Collection<VariableDefinition> definitions, boolean updateExisting) throws VariableDefinitionStorageException {
        if(definitionStorage==null)throw new IllegalStateException("数值库尚未就绪");
        var next=new LinkedHashMap<com.reality.core.id.VariableId,VariableDefinition>();
        for(var d:variableRegistry.all())next.put(d.id(),d);
        var changed=new LinkedHashMap<com.reality.core.id.VariableId,VariableDefinition>();
        for(var d:definitions){
            var old=next.putIfAbsent(d.id(),d);
            if(old==null)changed.put(d.id(),d);
            else {
                if(old.domain()!=d.domain()||old.type()!=d.type())throw new IllegalArgumentException("数值分区或类型冲突："+d.id());
                if(updateExisting&&!old.equals(d)){
                    next.put(d.id(),d);changed.put(d.id(),d);
                }
            }
        }
        if(changed.isEmpty())return;
        definitionStorage.save(next.values());
        var rangeChanges=changed.values().stream().filter(d->variableRegistry.find(d.id()).map(old->old.min()!=d.min()||old.max()!=d.max()).orElse(false)).toList();
        changed.values().forEach(variableRegistry::register);
        rangeChanges.forEach(this::reconcileActiveDefinition);
    }

    public double setAndSyncVariable(ServerPlayer player, VariableDefinition definition, double rawValue) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(definition, "definition must not be null");
        PlayerVariableState state = requireActiveState(player);
        double clamped = state.set(definition, rawValue);
        NeoForgeNetworkHandler.sendUpdate(player, definition.id(), state.get(definition));
        return clamped;
    }

    public double addAndSyncVariable(ServerPlayer player, VariableDefinition definition, double delta) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(definition, "definition must not be null");
        PlayerVariableState state = requireActiveState(player);
        double clamped = state.add(definition, delta);
        NeoForgeNetworkHandler.sendUpdate(player, definition.id(), state.get(definition));
        return clamped;
    }

    public double setAndSyncVariable(ServerPlayer player, com.reality.core.id.VariableId variableId, double value) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");
        VariableDefinition def = variableRegistry.find(variableId)
                .orElseGet(() -> new VariableDefinition(
                        variableId, variableId.path(), com.reality.core.variable.VariableType.FLOAT,
                        -999999.0, 999999.0, 0.0, "Dynamic variable"));
        return setAndSyncVariable(player, def, value);
    }

    public double addAndSyncVariable(ServerPlayer player, com.reality.core.id.VariableId variableId, double delta) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");
        VariableDefinition def = variableRegistry.find(variableId)
                .orElseGet(() -> new VariableDefinition(
                        variableId, variableId.path(), com.reality.core.variable.VariableType.FLOAT,
                        -999999.0, 999999.0, 0.0, "Dynamic variable"));
        return addAndSyncVariable(player, def, delta);
    }

    /** Explicitly removes a variable from a player's active state and syncs to client. */
    public boolean removeAndSyncVariable(ServerPlayer player, com.reality.core.id.VariableId variableId) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");
        PlayerVariableState state = requireActiveState(player);
        boolean removed = state.remove(variableId);
        scheduleStatuses(state);
        // Also clear a phantom default synchronized by an older build, even when
        // the authoritative state never contained an explicit binding.
        NeoForgeNetworkHandler.sendRemoval(player, variableId);
        return removed;
    }

    /** Resets an explicitly stored PLAYER Holder value back to its definition default. */
    public void resetAndSyncVariable(ServerPlayer player, VariableDefinition definition) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(definition, "definition must not be null");
        PlayerVariableState state = requireActiveState(player);
        state.reset(definition);
        scheduleStatuses(state);
        NeoForgeNetworkHandler.sendRemoval(player,definition.id());
    }

    /** Returns the authoritative current value for an online player. */
    public double getVariableValue(ServerPlayer player, VariableDefinition definition) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(definition, "definition must not be null");
        if (playerStateService == null) {
            return definition.defaultValue();
        }
        return playerStateService.get(player.getUUID())
                .map(s -> timed(s).get(definition))
                .orElseGet(() -> {
                    try {
                        return timed(playerStateService.getOrCreate(player.getUUID())).get(definition);
                    } catch (Exception e) {
                        return definition.defaultValue();
                    }
                });
    }

    /** A definition is not a grant, including old unclassified example definitions. */
    public boolean hasVariableValue(ServerPlayer player, VariableDefinition definition) {
        if(!definition.domain().accepts(com.reality.core.holder.HolderType.PLAYER)) return false;
        return requireActiveState(player).has(definition.id());
    }

    private void reconcileActiveDefinition(VariableDefinition definition) {
        if (playerStateService == null || !definition.domain().accepts(com.reality.core.holder.HolderType.PLAYER)) {
            return;
        }
        for (PlayerVariableState state : playerStateService.getActiveStates()) {
            state.getRaw(definition.id()).ifPresent(rawValue -> {
                double clamped = state.set(definition, rawValue);
                if (server != null) {
                    ServerPlayer onlinePlayer = server.getPlayerList().getPlayer(state.getPlayerId());
                    if (onlinePlayer != null) {
                        NeoForgeNetworkHandler.sendUpdate(onlinePlayer, definition.id(), timed(state).get(definition));
                    }
                }
            });
        }
    }

    private PlayerVariableState requireActiveState(ServerPlayer player) {
        if (playerStateService == null) {
            throw new IllegalStateException("Player variable service has not been initialized");
        }
        return timed(playerStateService.get(player.getUUID()).orElseGet(() -> {
            try {
                return playerStateService.getOrCreate(player.getUUID());
            } catch (PlayerStateStorageException e) {
                throw new IllegalStateException("Failed to load or create player state for " + player.getUUID(), e);
            }
        }));
    }

    public PlayerStateService getPlayerStateService() {
        return playerStateService;
    }

    public VariableRegistry getVariableRegistry() {
        return variableRegistry;
    }

    public JsonVariableDefinitionStorage getDefinitionStorage() {
        return definitionStorage;
    }
}
