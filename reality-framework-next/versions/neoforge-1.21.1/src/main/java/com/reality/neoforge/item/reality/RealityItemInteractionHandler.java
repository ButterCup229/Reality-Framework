package com.reality.neoforge.item.reality;

import com.reality.core.action.ActionDefinition;
import com.reality.core.event.EventContext;
import com.reality.core.event.EventType;
import com.reality.core.realityitem.RealityItemBehavior;
import com.reality.core.realityitem.RealityItemUseType;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.variable.DefaultVariables;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.storage.NeoForgePlayerStateManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.List;
import java.util.Optional;

/**
 * Handles server-side interaction behaviors for items carrying a RealityItemId.
 */
public class RealityItemInteractionHandler {

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        ItemStack stack = event.getItemStack();
        if (!RealityItemData.hasRealityItemId(stack)) return;

        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        Optional<RealityItemBehavior> behaviorOpt =
                NeoForgeRealityItemService.getInstance().resolveBehaviorForExecutor(stack, player);
        if (behaviorOpt.isEmpty()) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
            return;
        }

        RealityItemBehavior behavior = behaviorOpt.get();
        switch (behavior.useType()) {
            case PLACE_BLOCK -> {
                if (behavior.placementBlock().isEmpty()) {
                    event.setCancellationResult(InteractionResult.FAIL);
                    event.setCanceled(true);
                    return;
                }

                TargetKey blockKey = behavior.placementBlock().get();

                if (blockKey.asString().equals("reality:reality_wall")) {
                    Level level = event.getLevel();
                    BlockPos targetPos = event.getPos().relative(event.getFace());
                    if (!canPlace(player, targetPos, event.getFace(), stack)) { event.setCanceled(true); event.setCancellationResult(InteractionResult.FAIL); return; }
                    BlockState currentState = level.getBlockState(targetPos);
                    if (currentState.canBeReplaced()) {
                        com.reality.core.realityobject.RealityObjectId objId =
                                com.reality.core.realityobject.RealityObjectId.of("reality", "wall_" + java.util.UUID.nameUUIDFromBytes((level.dimension().location() + ":" + targetPos.toShortString()).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                        String dimension = player.serverLevel().dimension().location().toString();
                        com.reality.core.realityobject.RealityObjectDefinition def =
                                com.reality.core.realityobject.RealityObjectDefinition.builder(
                                        objId, dimension, new com.reality.core.realityobject.Vector3d(targetPos.getX(), targetPos.getY(), targetPos.getZ()))
                                .localBounds(com.reality.core.realityobject.SpatialBounds.of(0, 0, 0, 1, 1, 1))
                                .renderDefinitionRef("minecraft:deepslate_bricks")
                                .stateScope(com.reality.core.realityobject.StateScope.PLAYER)
                                .collisionDescriptor(com.reality.core.realityobject.CollisionDescriptor.custom(com.reality.core.realityobject.SpatialBounds.of(0, 0, 0, 1, 1, 1)))
                                .interactionCapability(com.reality.core.realityobject.InteractionCapability.of("USE"))
                                .rangePolicy(com.reality.core.realityobject.RangePolicy.of(64.0, 48.0, 16.0, 4.5, 32.0))
                                .activationCondition(new com.reality.core.rule.condition.ComparisonCondition(
                                        com.reality.core.rule.model.VariableReference.observer(DefaultVariables.SAN_ID),
                                        com.reality.core.rule.condition.ComparisonOperator.GREATER_THAN_OR_EQUAL,
                                        50.0
                                ))
                                .build();

                        var objects = com.reality.neoforge.realityobject.NeoForgeRealityObjectService.getInstance();
                        boolean occupied = objects.getRegistry().all().stream().anyMatch(o -> o.dimension().equals(dimension) && o.position().equals(def.position()));
                        if (occupied || !objects.registerObject(def)) {
                            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("§c[Reality] 该位置已有对象，或保存失败；未消耗物品"));
                            event.setCanceled(true); event.setCancellationResult(InteractionResult.FAIL); return;
                        }

                        SoundType soundType = Blocks.DEEPSLATE_BRICKS.defaultBlockState().getSoundType(level, targetPos, player);
                        level.playSound(null, targetPos, soundType.getPlaceSound(), SoundSource.BLOCKS,
                                (soundType.getVolume() + 1.0F) / 2.0F, soundType.getPitch() * 0.8F);

                        if (!player.isCreative()) {
                            stack.shrink(1);
                        }
                        player.swing(event.getHand(), true);

                        event.setCancellationResult(InteractionResult.SUCCESS);
                        event.setCanceled(true);
                        return;
                    } else {
                        event.setCancellationResult(InteractionResult.FAIL);
                        event.setCanceled(true);
                        return;
                    }
                }

                ResourceLocation blockLoc = ResourceLocation.fromNamespaceAndPath(blockKey.namespace(), blockKey.path());
                Block targetBlock = BuiltInRegistries.BLOCK.get(blockLoc);
                if (targetBlock == null || targetBlock == Blocks.AIR) {
                    event.setCancellationResult(InteractionResult.FAIL);
                    event.setCanceled(true);
                    return;
                }

                Level level = event.getLevel();
                BlockPos targetPos = event.getPos().relative(event.getFace());
                if (!canPlace(player, targetPos, event.getFace(), stack)) { event.setCanceled(true); event.setCancellationResult(InteractionResult.FAIL); return; }
                BlockState currentState = level.getBlockState(targetPos);
                if (currentState.canBeReplaced()) {
                    BlockState placeState = targetBlock.defaultBlockState();
                    if (!placeState.canSurvive(level,targetPos) || !level.isUnobstructed(placeState,targetPos,net.minecraft.world.phys.shapes.CollisionContext.of(player))) {
                        event.setCanceled(true); event.setCancellationResult(InteractionResult.FAIL); return;
                    }
                    var before = net.neoforged.neoforge.common.util.BlockSnapshot.create(level.dimension(),level,targetPos);
                    boolean placed = level.setBlock(targetPos, placeState, 3);
                    if (placed) {
                        if (net.neoforged.neoforge.event.EventHooks.onBlockPlace(player,before,event.getFace())) {
                            before.restore(); event.setCanceled(true); event.setCancellationResult(InteractionResult.FAIL); return;
                        }
                        var placedManager = com.reality.neoforge.placed.PlacedRealityObjectManager.getInstance();
                        var logicalId = RealityItemData.getRealityItemId(stack).orElseThrow();
                        if (placedManager == null || !placedManager.placeObject(level,targetPos,logicalId,player.getUUID(),"")) {
                            before.restore(); player.sendSystemMessage(net.minecraft.network.chat.Component.literal("§c[Reality] 放置存档未就绪或写入失败，未消耗物品"));
                            event.setCanceled(true); event.setCancellationResult(InteractionResult.FAIL); return;
                        }
                        SoundType soundType = placeState.getSoundType(level, targetPos, player);
                        level.playSound(null, targetPos, soundType.getPlaceSound(), SoundSource.BLOCKS,
                                (soundType.getVolume() + 1.0F) / 2.0F, soundType.getPitch() * 0.8F);

                        if (!player.isCreative()) {
                            stack.shrink(1);
                        }
                        player.swing(event.getHand(), true);

                        event.setCancellationResult(InteractionResult.SUCCESS);
                        event.setCanceled(true);
                    } else {
                        event.setCancellationResult(InteractionResult.FAIL);
                        event.setCanceled(true);
                    }
                } else {
                    event.setCancellationResult(InteractionResult.FAIL);
                    event.setCanceled(true);
                }
            }
            case CONSUME -> {
                // If player is right clicking a block with a CONSUME item, initiate eating
                player.startUsingItem(event.getHand());
                event.setCancellationResult(InteractionResult.CONSUME);
                event.setCanceled(true);
            }
            case SPAWN_ENTITY -> {
                boolean spawned = RealityEntitySpawner.spawn(player, stack, behavior.spawnEntity().orElse(null),
                        net.minecraft.world.phys.Vec3.atBottomCenterOf(event.getPos().relative(event.getFace())), event.getHand());
                event.setCancellationResult(spawned ? InteractionResult.SUCCESS : InteractionResult.FAIL);
                event.setCanceled(true);
            }
            case CUSTOM -> {
                executeItemActions(player, stack, behavior.onUseActions());
                if (!player.isCreative()) {
                    stack.shrink(1);
                }
                player.swing(event.getHand(), true);
                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
            }
            case NONE -> {
                // Explicitly cancel to prevent carrier block placement or vanilla behavior
                event.setCancellationResult(InteractionResult.FAIL);
                event.setCanceled(true);
            }
        }
    }

    public static boolean canPlace(ServerPlayer player, BlockPos pos, net.minecraft.core.Direction face, ItemStack stack) {
        var level = player.serverLevel();
        return player.mayBuild() && !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.mayInteract(player,pos) && player.mayUseItemAt(pos,face,stack) && level.hasChunkAt(pos);
    }

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        ItemStack stack = event.getItemStack();
        if (!RealityItemData.hasRealityItemId(stack)) return;

        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        Optional<RealityItemBehavior> behaviorOpt =
                NeoForgeRealityItemService.getInstance().resolveBehaviorForExecutor(stack, player);
        if (behaviorOpt.isEmpty()) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
            return;
        }

        RealityItemBehavior behavior = behaviorOpt.get();
        switch (behavior.useType()) {
            case NONE, PLACE_BLOCK -> {
                event.setCancellationResult(InteractionResult.FAIL);
                event.setCanceled(true);
            }
            case SPAWN_ENTITY -> {
                boolean spawned = RealityEntitySpawner.spawn(player, stack, behavior.spawnEntity().orElse(null),
                        player.position().add(player.getLookAngle().scale(2)).add(0, 0.5, 0), event.getHand());
                event.setCancellationResult(spawned ? InteractionResult.SUCCESS : InteractionResult.FAIL);
                event.setCanceled(true);
            }
            case CUSTOM -> {
                executeItemActions(player, stack, behavior.onUseActions());
                if (!player.isCreative()) {
                    stack.shrink(1);
                }
                player.swing(event.getHand(), true);
                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
            }
            case CONSUME -> {
                player.startUsingItem(event.getHand());
                event.setCancellationResult(InteractionResult.CONSUME);
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onUseItemStart(LivingEntityUseItemEvent.Start event) {
        ItemStack stack = event.getItem();
        if (!RealityItemData.hasRealityItemId(stack)) return;

        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        Optional<RealityItemBehavior> behaviorOpt =
                NeoForgeRealityItemService.getInstance().resolveBehaviorForExecutor(stack, player);
        if (behaviorOpt.isEmpty()) {
            event.setCanceled(true);
            return;
        }

        RealityItemBehavior behavior = behaviorOpt.get();
        if (behavior.useType() != RealityItemUseType.CONSUME) {
            // Suppress any vanilla eating/drinking/using attempt for non-CONSUME items
            event.setCanceled(true);
        } else {
            // Ensure minimum eating duration if carrier duration is 0
            if (event.getDuration() <= 0) {
                event.setDuration(32);
            }
        }
    }

    @SubscribeEvent
    public static void onUseItemStop(LivingEntityUseItemEvent.Stop event) {
        ItemStack stack = event.getItem();
        if (!RealityItemData.hasRealityItemId(stack)) return;

        if (!(event.getEntity() instanceof ServerPlayer)) {
            return;
        }
        // Defensive: item use was aborted before completion.
        // Guarantee no variable mutation, no action execution, and zero stack reduction.
    }

    @SubscribeEvent
    public static void onUseItemFinish(LivingEntityUseItemEvent.Finish event) {
        ItemStack stack = event.getItem();
        if (!RealityItemData.hasRealityItemId(stack)) return;

        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        Optional<RealityItemBehavior> behaviorOpt =
                NeoForgeRealityItemService.getInstance().resolveBehaviorForExecutor(stack, player);
        if (behaviorOpt.isEmpty()) return;

        RealityItemBehavior behavior = behaviorOpt.get();
        if (behavior.useType() == RealityItemUseType.CONSUME) {
            // 1. Authoritative variable settlement on server
            if (behavior.consumptionSanityDelta() != 0.0) {
                NeoForgePlayerStateManager stateManager = RealityMod.getInstance().getPlayerStateManager();
                if (stateManager != null) {
                    // Legacy examples may not recreate a removed database variable.
                    stateManager.getVariableRegistry().find(DefaultVariables.SAN_ID).ifPresent(definition ->
                            stateManager.addAndSyncVariable(player, definition, behavior.consumptionSanityDelta()));
                }
            }

            // 2. Execute on-use actions
            executeItemActions(player, stack, behavior.onUseActions());

            // 3. Settle item stack: bypass carrier's vanilla finishUsingItem effects
            ItemStack resultStack = stack.copy();
            if (!player.isCreative()) {
                resultStack.shrink(1);
            }
            event.setResultStack(resultStack);
        }
    }

    private static void executeItemActions(ServerPlayer player, ItemStack stack, List<ActionDefinition> actions) {
        if (actions == null || actions.isEmpty()) return;
        RealityMod mod = RealityMod.getInstance();
        if (mod == null) return;
        var actionExecutor = mod.getActionExecutor();
        if (actionExecutor == null) return;
        var holderBridge = mod.getHolderBridge();
        if (holderBridge == null) return;

        var targetHolder = holderBridge.ofPlayer(player);
        String itemId = RealityItemData.getRealityItemId(stack)
                .map(id -> id.namespace() + ":" + id.path())
                .orElse("");

        EventContext context = EventContext.builder(EventType.ON_USE_COMPLETE, itemId)
                .withObserver(targetHolder)
                .withExecutor(targetHolder)
                .withHeldItem(holderBridge.ofItemStack(stack))
                .withWorld(holderBridge.ofLevel(player.level()))
                .withGameTime(player.level().getGameTime())
                .build();

        for (ActionDefinition action : actions) {
            actionExecutor.onServerAction(action, targetHolder, context);
        }
    }
}
