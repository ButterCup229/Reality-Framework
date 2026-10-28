package com.reality.neoforge.client.render.block;

import com.reality.common.reality.resolve.BlockVisualResolver;
import com.reality.core.id.VariableId;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RuleSet;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetScope;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.client.refresh.BlockVisualRefreshService;
import com.reality.neoforge.client.state.ClientObserverStateCache;
import com.reality.neoforge.client.state.ClientPublishedRuleCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Manages active block visual overrides on the client.
 * Pre-computes and caches BlockState lookups so chunk section meshing
 * can resolve visual blocks in O(1) time without evaluating rule expressions.
 */
public class ClientBlockVisualManager {

    private static final BlockVisualSnapshot<BlockState> EMPTY = new BlockVisualSnapshot<>(Map.of(), Map.of());
    private static final ClientBlockVisualManager INSTANCE = new ClientBlockVisualManager();

    private final BlockVisualResolver resolver = new BlockVisualResolver();
    private volatile BlockVisualSnapshot<BlockState> active = EMPTY;
    private ClientLevel world;

    private ClientBlockVisualManager() {}

    public static ClientBlockVisualManager getInstance() {
        return INSTANCE;
    }

    public boolean hasAnyOverrides() {
        return !active.isEmpty();
    }
    public Set<ResourceLocation> activeTypes(){return active.types().keySet();}
    public void relightPositions(int x,int z){
        active.forEachNearChunk(x,z,NativeVisualLighting::enqueue);
    }

    public boolean isPositionOverridden(BlockPos pos) {
        return pos != null && active.positions().containsKey(pos);
    }

    /**
     * Resolves the visual BlockState for a given position and state.
     * Checks coordinate-specific instance overrides first (highest priority),
     * then type overrides, and falls back to originalState.
     */
    public BlockState getVisualBlockState(BlockPos pos, BlockState originalState) {
        if(pos!=null&&originalState!=null&&originalState.getBlock() instanceof com.reality.neoforge.item.blueprint.BlueprintBlock){var result=ClientBlueprintBlocks.visual(pos);if(result!=null)return result;}
        var snapshot = active;
        if (snapshot.isEmpty() || originalState == null) {
            return originalState;
        }
        if (pos != null) {
            BlockState posOverride = snapshot.positions().get(pos);
            if (posOverride != null) {
                return posOverride;
            }
        }
        if (snapshot.types().isEmpty()) return originalState;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(originalState.getBlock());
        BlockState override = snapshot.types().get(id);
        return override != null ? override : originalState;
    }

    /**
     * Resolves the visual BlockState for a given state (type-only).
     */
    public BlockState getVisualBlockState(BlockState originalState) {
        return getVisualBlockState(null, originalState);
    }

    /**
     * Updates active visual overrides using the current client observer state and published rules.
     * If the mapping changes, queues affected chunk sections for rebuild.
     */
    public synchronized void updateVisualOverrides() {
        resetWorldIfChanged();
        ClientPublishedRuleCache ruleCache = ClientPublishedRuleCache.getInstance();
        RuleSet ruleSet = ruleCache.getPublishedRules();
        BlockVisualRefreshService.getInstance().replaceTrackedBlockTypes(
                collectTrackedSourceBlockTypes(ruleSet)
        );

        ClientObserverStateCache observerCache = ClientObserverStateCache.getInstance();
        UUID observerId = observerCache.getObservedPlayerId();
        if (observerId == null) {
            if (Minecraft.getInstance().player != null) {
                observerId = Minecraft.getInstance().player.getUUID();
            } else {
                observerId = UUID.randomUUID();
            }
        }

        // Build evaluation context
        SimpleEvaluationContext.Builder builder = SimpleEvaluationContext.builder(observerId);
        Map<VariableId, Double> snapshot = observerCache.getSnapshot();
        for (Map.Entry<VariableId, Double> entry : snapshot.entrySet()) {
            builder.withVariable(VariableReference.observer(entry.getKey()), entry.getValue());
            builder.withVariable(VariableReference.player(entry.getKey()), entry.getValue());
        }
        if (Minecraft.getInstance().level != null) {
            builder.withGameTime(Minecraft.getInstance().level.getGameTime());
        }
        ConditionEvaluationContext context = builder.build();

        // 1. Resolve TYPE visual mapping
        Map<TargetKey, TargetKey> visualMap = resolver.computeVisualMap(ruleSet.rules(), context);

        Map<ResourceLocation, BlockState> newOverrides = new HashMap<>();
        for (Map.Entry<TargetKey, TargetKey> entry : visualMap.entrySet()) {
            ResourceLocation sourceLoc = ResourceLocation.fromNamespaceAndPath(
                    entry.getKey().namespace(), entry.getKey().path());
            ResourceLocation targetLoc = ResourceLocation.fromNamespaceAndPath(
                    entry.getValue().namespace(), entry.getValue().path());

            Block targetBlock = BuiltInRegistries.BLOCK.get(targetLoc);
            if (targetBlock != null && targetBlock != Blocks.AIR) {
                newOverrides.put(sourceLoc, targetBlock.defaultBlockState());
            }
        }

        // 2. Resolve INSTANCE (Position-specific) visual mapping
        Map<com.reality.core.target.BlockTargetIdentity, TargetKey> instanceMap =
                resolver.computeInstanceVisualMap(ruleSet.rules(), context);
        Map<BlockPos, BlockState> newPositionOverrides = new HashMap<>();

        String currentDimension = "";
        if (Minecraft.getInstance().level != null) {
            currentDimension = Minecraft.getInstance().level.dimension().location().toString();
        }

        for (Map.Entry<com.reality.core.target.BlockTargetIdentity, TargetKey> entry : instanceMap.entrySet()) {
            com.reality.core.target.BlockTargetIdentity identity = entry.getKey();
            String identityDim = identity.dimensionNamespace() + ":" + identity.dimensionPath();
            if (currentDimension.equals(identityDim)) {
                ResourceLocation targetLoc = ResourceLocation.fromNamespaceAndPath(
                        entry.getValue().namespace(), entry.getValue().path());
                Block targetBlock = BuiltInRegistries.BLOCK.get(targetLoc);
                if (targetBlock != null && targetBlock != Blocks.AIR) {
                    newPositionOverrides.put(new BlockPos(identity.x(), identity.y(), identity.z()), targetBlock.defaultBlockState());
                }
            }
        }

        var previous = active;
        var activePositionOverrides = previous.positions();
        var activeOverrides = previous.types();
        // Detect changed positions
        Set<BlockPos> changedPositions = new HashSet<>();
        for (BlockPos pos : activePositionOverrides.keySet()) {
            if (!newPositionOverrides.containsKey(pos) || !Objects.equals(activePositionOverrides.get(pos), newPositionOverrides.get(pos))) {
                changedPositions.add(pos);
            }
        }
        for (BlockPos pos : newPositionOverrides.keySet()) {
            if (!activePositionOverrides.containsKey(pos)) {
                changedPositions.add(pos);
            }
        }

        // Detect changed block types
        Set<ResourceLocation> changedBlocks = new HashSet<>();
        for (ResourceLocation loc : activeOverrides.keySet()) {
            if (!newOverrides.containsKey(loc) || !Objects.equals(activeOverrides.get(loc), newOverrides.get(loc))) {
                changedBlocks.add(loc);
            }
        }
        for (ResourceLocation loc : newOverrides.keySet()) {
            if (!activeOverrides.containsKey(loc)) {
                changedBlocks.add(loc);
            }
        }

        if (changedBlocks.isEmpty() && changedPositions.isEmpty()) return;
        active = new BlockVisualSnapshot<>(newOverrides, newPositionOverrides);

        // Publish before invalidation. Both the light engine and terrain workers see a complete pair.
        for (BlockPos pos : changedPositions) {
            BlockVisualRefreshService.getInstance().enqueueBlockChange(pos);
            NativeVisualLighting.enqueue(pos);
        }

        // If any block visual mapping changed, queue chunk section rebuilds
        if (!changedBlocks.isEmpty()) {
            BlockVisualRefreshService.getInstance().queueChangedBlocks(changedBlocks);
        }
    }

    /** A dimension transfer does not necessarily publish rules or change a watched variable. */
    public synchronized void syncLevel() {
        if (resetWorldIfChanged() && world != null) updateVisualOverrides();
    }

    private boolean resetWorldIfChanged() {
        var minecraft = Minecraft.getInstance();
        var next = minecraft == null ? null : minecraft.level;
        if (next == world) return false;
        ClientBlueprintBlocks.syncLevel();
        world = next;
        active = EMPTY;
        return true;
    }

    public synchronized void clear() {
        active = EMPTY;
        world = null;
    }

    private static Set<ResourceLocation> collectTrackedSourceBlockTypes(RuleSet ruleSet) {
        Set<ResourceLocation> sourceTypes = new HashSet<>();
        for (RuleDefinition rule : ruleSet.rules()) {
            if (!rule.enabled()
                    || !rule.propertyOverrides().containsKey(BlockVisualResolver.VISUAL_BLOCK_PROPERTY)
                    || rule.target().scope() != TargetScope.TYPE
                    || rule.target().key() == null) {
                continue;
            }
            sourceTypes.add(ResourceLocation.fromNamespaceAndPath(
                    rule.target().key().namespace(), rule.target().key().path()
            ));
        }
        return sourceTypes;
    }
}
