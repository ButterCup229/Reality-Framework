package com.reality.neoforge.container;

import com.reality.common.container.DefaultPersonalContainerRegistry;
import com.reality.common.container.JsonPersonalContainerStorage;
import com.reality.common.container.PersonalContainerManager;
import com.reality.common.container.PersonalContainerRegistry;
import com.reality.core.container.ContainerId;
import com.reality.core.container.ContainerLocation;
import com.reality.core.container.PersonalContainerDefinition;
import com.reality.core.container.PersonalInventoryState;
import com.reality.core.path.WorldPaths;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import com.reality.neoforge.container.adapter.StorageBlockAdapter;
import com.reality.neoforge.container.adapter.StorageBlockAdapterRegistry;
import com.reality.neoforge.container.adapter.impl.ChestStorageAdapter;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import com.reality.core.container.ConditionalContainerBranch;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.context.EvaluationContextHelper;

/**
 * Server-authoritative singleton service managing Personal Containers in NeoForge.
 */
public final class NeoForgePersonalContainerService {

    private static final NeoForgePersonalContainerService INSTANCE = new NeoForgePersonalContainerService();

    private DefaultPersonalContainerRegistry registry;
    private JsonPersonalContainerStorage storage;
    private PersonalContainerManager manager;
    private boolean initialized = false;

    private NeoForgePersonalContainerService() {
        this.registry = new DefaultPersonalContainerRegistry();
    }

    public static NeoForgePersonalContainerService getInstance() {
        return INSTANCE;
    }

    public synchronized void initialize(MinecraftServer server) {
        Objects.requireNonNull(server, "server must not be null");
        initialized = false;
        WorldPaths worldPaths = RealityMod.getInstance().getPathProvider().resolveWorldPaths(server);
        Path containerDataDir = worldPaths.dataDir().resolve("containers");

        this.registry = new DefaultPersonalContainerRegistry();
        this.storage = new JsonPersonalContainerStorage(containerDataDir);
        this.manager = new PersonalContainerManager(registry, storage);

        try {
            manager.initialize();
            initialized = true;
            System.out.println("[Reality] PersonalContainerService initialized. Loaded " + registry.getAll().size() + " container definitions.");
        } catch (IOException e) {
            System.err.println("[Reality] Failed to initialize PersonalContainerService: " + e.getMessage());
        }
    }

    public synchronized void shutdown() {
        if (initialized) {
            flushAll();
            if (manager != null) {
                manager.clearCache();
            }
            if (registry != null) {
                registry.clear();
            }
            initialized = false;
        }
    }

    public synchronized void flushAll() {
        if (!initialized || manager == null || registry == null) return;
        manager.flushAll();
        try {
            manager.saveDefinitions();
        } catch (IOException e) {
            System.err.println("[Reality] Failed to save container definitions on flush: " + e.getMessage());
        }
    }

    public PersonalContainerRegistry getRegistry() {
        return registry;
    }

    public PersonalContainerManager getManager() {
        return manager;
    }

    public boolean isInitialized() {
        return initialized;
    }

    public Optional<PersonalContainerDefinition> getContainerAt(String dimension, BlockPos pos) {
        if (!initialized || registry == null) return Optional.empty();
        return registry.findByLocation(dimension, pos.getX(), pos.getY(), pos.getZ());
    }

    public Optional<PersonalContainerDefinition> getContainerAt(Level level, BlockPos pos) {
        if (!initialized || registry == null || level == null || pos == null) return Optional.empty();
        String dimension = level.dimension().location().toString();
        Optional<PersonalContainerDefinition> direct = registry.findByLocation(dimension, pos.getX(), pos.getY(), pos.getZ());
        if (direct.isPresent()) {
            return direct;
        }

        // Multi-block check: check if adapter defines a connected sibling block
        BlockState state = level.getBlockState(pos);
        Optional<StorageBlockAdapter> adapterOpt = StorageBlockAdapterRegistry.getInstance().findAdapter(level, pos, state);
        if (adapterOpt.isPresent()) {
            Optional<BlockPos> connectedOpt = adapterOpt.get().getConnectedPos(level, pos, state);
            if (connectedOpt.isPresent()) {
                BlockPos connectedPos = connectedOpt.get();
                return registry.findByLocation(dimension, connectedPos.getX(), connectedPos.getY(), connectedPos.getZ());
            }
        }

        return Optional.empty();
    }

    public PersonalContainerDefinition bindContainer(ContainerId id, String dimension, BlockPos pos, String title, int slotCount) throws IOException {
        ContainerLocation loc = ContainerLocation.of(dimension, pos.getX(), pos.getY(), pos.getZ());
        PersonalContainerDefinition def = PersonalContainerDefinition.builder(id)
                .title(title != null && !title.isBlank() ? title : PersonalContainerDefinition.DEFAULT_TITLE)
                .slotCount(slotCount > 0 ? slotCount : PersonalContainerDefinition.DEFAULT_SLOT_COUNT)
                .location(loc)
                .personal(true)
                .build();

        requireInitialized();
        manager.registerDefinition(def);
        return def;
    }

    public boolean unbindContainer(ContainerId id) throws IOException {
        requireInitialized();
        return manager.unregisterDefinition(id);
    }

    public boolean unbindAt(String dimension, BlockPos pos) throws IOException {
        Optional<PersonalContainerDefinition> def = getContainerAt(dimension, pos);
        if (def.isPresent()) {
            return unbindContainer(def.get().id());
        }
        return false;
    }

    public boolean openPersonalContainer(ServerPlayer player, ContainerId containerId, BlockPos physicalPos) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(containerId, "containerId must not be null");
        if (!initialized) return false;

        Optional<PersonalContainerDefinition> defOpt = registry.get(containerId);
        ConditionEvaluationContext context = EvaluationContextHelper.buildPlayerContext(player);

        ContainerId effectiveId = defOpt.map(d -> d.resolveEffectiveContainerId(context)).orElse(containerId);
        int baseSlotCount = defOpt.map(d -> d.resolveEffectiveSlotCount(context)).orElse(PersonalContainerDefinition.DEFAULT_SLOT_COUNT);
        String title = defOpt.map(d -> d.resolveEffectiveTitle(context)).orElse(PersonalContainerDefinition.DEFAULT_TITLE);

        int slotCount = baseSlotCount;
        StorageBlockAdapter adapter = null;
        if (physicalPos != null) {
            BlockState state = player.level().getBlockState(physicalPos);
            adapter = StorageBlockAdapterRegistry.getInstance().getAdapterOrDefault(player.level(), physicalPos, state);
            slotCount = adapter.getSlotCount(player.level(), physicalPos, state);
        }

        try {
        PersonalInventoryState state = manager.getOrCreateInventory(effectiveId, player.getUUID(), slotCount);
        PersonalContainerInventory inventory = new PersonalContainerInventory(
                effectiveId,
                player,
                manager,
                state,
                player.level(),
                physicalPos
        );

        final StorageBlockAdapter finalAdapter = adapter != null ? adapter : new ChestStorageAdapter();
        final int effectiveSlots = slotCount;
        player.openMenu(new SimpleMenuProvider(
                (windowId, playerInventory, p) -> finalAdapter.createMenu(windowId, playerInventory, inventory, Component.literal(title), effectiveSlots),
                Component.literal(title)
        ));

        return true;
        } catch (RuntimeException error) {
            RealityMod.LOGGER.error("Personal inventory open failed for {} / {}", effectiveId, player.getUUID(), error);
            player.sendSystemMessage(Component.literal("§c[Reality] 容器无法安全读取，未打开、未覆盖原数据。请检查日志或恢复原容器大小。"));
            return false;
        }
    }

    public PersonalContainerDefinition bindSanityContainer(
            ContainerId baseId,
            String dimension,
            BlockPos pos,
            double threshold,
            String highSanTitle,
            String lowSanTitle
    ) throws IOException {
        return bindSanityContainer(baseId, dimension, pos, threshold, highSanTitle, lowSanTitle, 27);
    }

    public PersonalContainerDefinition bindSanityContainer(
            ContainerId baseId,
            String dimension,
            BlockPos pos,
            double threshold,
            String highSanTitle,
            String lowSanTitle,
            int slotCount
    ) throws IOException {
        VariableId sanId = VariableId.of("reality", "san");
        ComparisonCondition cond = new ComparisonCondition(
                VariableReference.player(sanId),
                ComparisonOperator.LESS_THAN,
                threshold
        );

        return bindConditionalContainer(baseId, dimension, pos, cond, highSanTitle, lowSanTitle, slotCount);
    }

    public PersonalContainerDefinition bindConditionalContainer(ContainerId baseId, String dimension, BlockPos pos,
            ComparisonCondition cond, String highSanTitle, String lowSanTitle, int slotCount) throws IOException {
        requireInitialized();
        ContainerLocation loc = ContainerLocation.of(dimension, pos.getX(), pos.getY(), pos.getZ());
        // Keep the old suffix for existing inventories; the condition is fully generic.
        ContainerId abyssId = ContainerId.of(baseId.namespace(), baseId.path() + "_low_san");

        int actualSlots = slotCount > 0 ? slotCount : 27;

        PersonalContainerDefinition def = PersonalContainerDefinition.builder(baseId)
                .title(highSanTitle != null && !highSanTitle.isBlank() ? highSanTitle : "§a神圣宝箱")
                .slotCount(actualSlots)
                .location(loc)
                .personal(true)
                .branch(ConditionalContainerBranch.of(
                        cond,
                        abyssId,
                        lowSanTitle != null && !lowSanTitle.isBlank() ? lowSanTitle : "§c深渊魔盒",
                        actualSlots
                ))
                .build();

        manager.registerDefinition(def);
        return def;
    }

    public PersonalContainerDefinition addBranch(
            ContainerId baseId,
            ConditionalContainerBranch branch
    ) throws IOException {
        Optional<PersonalContainerDefinition> currentOpt = registry.get(baseId);
        if (currentOpt.isEmpty()) {
            throw new IllegalArgumentException("Container " + baseId + " is not registered");
        }
        PersonalContainerDefinition current = currentOpt.get();
        List<ConditionalContainerBranch> newBranches = new ArrayList<>(current.branches());
        newBranches.add(branch);

        PersonalContainerDefinition updated = PersonalContainerDefinition.builder(current.id())
                .personal(current.personal())
                .slotCount(current.slotCount())
                .title(current.title())
                .location(current.location().orElse(null))
                .branches(newBranches)
                .build();

        requireInitialized();
        manager.registerDefinition(updated);
        return updated;
    }

    public Optional<PersonalContainerDefinition> rebindLocation(ContainerId id, String dimension, BlockPos newPos, int slotCount) throws IOException {
        Optional<PersonalContainerDefinition> currentOpt = registry.get(id);
        if (currentOpt.isEmpty()) return Optional.empty();
        PersonalContainerDefinition current = currentOpt.get();
        ContainerLocation newLoc = ContainerLocation.of(dimension, newPos.getX(), newPos.getY(), newPos.getZ());
        int targetSlots = slotCount > 0 ? slotCount : current.slotCount();

        List<ConditionalContainerBranch> updatedBranches = new ArrayList<>();
        for (ConditionalContainerBranch b : current.branches()) {
            updatedBranches.add(ConditionalContainerBranch.of(
                    b.condition(),
                    b.targetContainerId(),
                    b.title(),
                    targetSlots
            ));
        }

        PersonalContainerDefinition updated = PersonalContainerDefinition.builder(current.id())
                .personal(current.personal())
                .slotCount(targetSlots)
                .title(current.title())
                .location(newLoc)
                .branches(updatedBranches)
                .build();
        requireInitialized();
        manager.registerDefinition(updated);
        return Optional.of(updated);
    }

    public Optional<PersonalContainerDefinition> rebindLocation(ContainerId id, String dimension, BlockPos newPos) throws IOException {
        return rebindLocation(id, dimension, newPos, -1);
    }

    private void requireInitialized() {
        if (!initialized) throw new IllegalStateException("容器服务未初始化，拒绝修改存档");
    }
}
