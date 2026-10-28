package com.reality.neoforge.interaction.realityobject;

import com.reality.core.action.ActionDefinition;
import com.reality.core.event.EventContext;
import com.reality.core.event.EventType;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.Vector3d;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.realityobject.ServerboundInteractRealityObjectPayload;
import com.reality.neoforge.realityobject.NeoForgeRealityObjectService;
import com.reality.core.realityobject.CollisionDescriptor;
import com.reality.core.realityobject.InteractionCapability;
import com.reality.core.realityobject.RangePolicy;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.StateScope;
import com.reality.core.variable.DefaultVariables;
import com.reality.neoforge.item.reality.RealityItemData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerPlayer;

import java.util.Objects;
import java.util.Optional;

/**
 * Authoritative server-side validator and executor for Reality Object interactions.
 * Enforces the 5-point validation pipeline required by Milestone 5 / Task 13.
 */
public final class RealityObjectInteractionHandler {

    public enum ValidationStatus {
        SUCCESS,
        OBJECT_NOT_FOUND,
        OUT_OF_RANGE,
        OBJECT_INACTIVE,
        ACTION_DISALLOWED
    }

    public record InteractionValidationResult(
            boolean success,
            ValidationStatus status,
            Optional<RealityObjectDefinition> object
    ) {
        public static InteractionValidationResult ok(RealityObjectDefinition object) {
            return new InteractionValidationResult(true, ValidationStatus.SUCCESS, Optional.of(object));
        }

        public static InteractionValidationResult fail(ValidationStatus status) {
            return new InteractionValidationResult(false, status, Optional.empty());
        }
    }

    private RealityObjectInteractionHandler() {}

    /**
     * Pure validation logic decoupled from platform ServerPlayer, allowing comprehensive unit testing.
     */
    public static InteractionValidationResult validate(
            Optional<RealityObjectDefinition> defOpt,
            String playerDimension,
            Vector3d playerPos,
            ConditionEvaluationContext context,
            ServerboundInteractRealityObjectPayload payload
    ) {
        Objects.requireNonNull(playerDimension, "playerDimension must not be null");
        Objects.requireNonNull(playerPos, "playerPos must not be null");
        Objects.requireNonNull(context, "context must not be null");
        Objects.requireNonNull(payload, "payload must not be null");

        // 1. Verify object exists
        if (defOpt == null || defOpt.isEmpty()) {
            return InteractionValidationResult.fail(ValidationStatus.OBJECT_NOT_FOUND);
        }
        RealityObjectDefinition def = defOpt.get();

        // Check dimension alignment
        if (!playerDimension.equals(def.dimension())) {
            return InteractionValidationResult.fail(ValidationStatus.OUT_OF_RANGE);
        }

        // 2. Verify interaction range
        double dist = playerPos.distanceTo(def.position());
        double maxRange = def.rangePolicy().interactionRange() + 1.0; // small latency tolerance margin
        if (dist > maxRange) {
            return InteractionValidationResult.fail(ValidationStatus.OUT_OF_RANGE);
        }

        // 3. Verify object is active for this player reality context
        if (!def.isActive(context)) {
            return InteractionValidationResult.fail(ValidationStatus.OBJECT_INACTIVE);
        }

        // 4. Verify interaction capability allows action
        if (!def.interactionCapability().canInteract() || !("USE".equals(payload.interactionType()) || "ATTACK".equals(payload.interactionType()))) {
            return InteractionValidationResult.fail(ValidationStatus.ACTION_DISALLOWED);
        }

        return InteractionValidationResult.ok(def);
    }

    /**
     * Re-validates the interaction request authoritatively against server state.
     */
    public static InteractionValidationResult validateInteraction(
            ServerPlayer player,
            ServerboundInteractRealityObjectPayload payload
    ) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(payload, "payload must not be null");

        Optional<RealityObjectDefinition> defOpt = NeoForgeRealityObjectService.getInstance().getObject(payload.objectId());
        String playerDim = player.serverLevel().dimension().location().toString();
        Vector3d playerPos = new Vector3d(player.getX(), player.getY(), player.getZ());
        ConditionEvaluationContext context = buildPlayerContext(player);

        if (player.isSpectator()) return InteractionValidationResult.fail(ValidationStatus.ACTION_DISALLOWED);
        var basic = validate(defOpt, playerDim, playerPos, context, payload);
        if (!basic.success()) return basic;
        // The server independently picks the first active object along the player's view.
        var eye = player.getEyePosition(); var view = player.getLookAngle();
        double reach = Math.min(16,Math.max(player.blockInteractionRange(),player.entityInteractionRange()) + 1);
        var ray = com.reality.common.raycast.Ray3d.of(new Vector3d(eye.x,eye.y,eye.z),new Vector3d(view.x,view.y,view.z),reach);
        var nearest = com.reality.common.raycast.RaycastEngine.raycastSpatialIndex(
                NeoForgeRealityObjectService.getInstance().getSpatialIndex(),playerDim,ray,o -> o.isActive(context));
        if (nearest.isEmpty() || !nearest.get().target().id().equals(payload.objectId())
                || nearest.get().hitFace() != payload.hitFace()
                || nearest.get().hitPoint().distanceTo(payload.hitLocation()) > 0.75)
            return InteractionValidationResult.fail(ValidationStatus.OUT_OF_RANGE);
        var realHit = player.level().clip(new net.minecraft.world.level.ClipContext(eye,eye.add(view.scale(reach)),
                net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.NONE,player));
        if (realHit.getType() != net.minecraft.world.phys.HitResult.Type.MISS && realHit.getLocation().distanceTo(eye) + 0.05 < nearest.get().distance())
            return InteractionValidationResult.fail(ValidationStatus.ACTION_DISALLOWED);
        return basic;
    }

    /**
     * Executes the interaction pipeline upon successful validation.
     */
    public static void handleInteraction(
            ServerPlayer player,
            ServerboundInteractRealityObjectPayload payload
    ) {
        InteractionValidationResult result = validateInteraction(player, payload);

        if (!result.success()) {
            RealityMod.LOGGER.warn("[RealityFramework] Rejected invalid interaction from player {}: reason={}",
                    player.getName().getString(), result.status());
            return;
        }

        RealityObjectDefinition def = result.object().orElseThrow();

        // Handle breaking (ATTACK)
        if ("ATTACK".equals(payload.interactionType())) {
            BlockPos targetPos = BlockPos.containing(def.position().x(), def.position().y(), def.position().z());
            if (!player.mayBuild() || !player.serverLevel().mayInteract(player, targetPos)) return;
            if (!NeoForgeRealityObjectService.getInstance().removeObject(def.id())) {
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal("§c[Reality] 删除对象未保存，未生成掉落")); return;
            }

            BlockState blockState = resolveBlockState(def.renderDefinitionRef());
            BlockPos wallPos = new BlockPos((int) Math.floor(def.position().x()), (int) Math.floor(def.position().y()), (int) Math.floor(def.position().z()));
            SoundType soundType = blockState.getSoundType(player.serverLevel(), wallPos, player);
            player.serverLevel().playSound(null, wallPos, soundType.getBreakSound(), SoundSource.BLOCKS,
                    (soundType.getVolume() + 1.0F) / 2.0F, soundType.getPitch() * 0.8F);
            player.serverLevel().sendParticles(
                    new net.minecraft.core.particles.BlockParticleOption(
                            net.minecraft.core.particles.ParticleTypes.BLOCK,
                            blockState
                    ),
                    wallPos.getX() + 0.5,
                    wallPos.getY() + 0.5,
                    wallPos.getZ() + 0.5,
                    40,
                    0.3, 0.3, 0.3, 0.15
            );

            if (!player.isCreative()) {
                var wallItemId = com.reality.core.realityitem.RealityItemId.of("reality", "reality_wall");
                var carrier = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("minecraft", "deepslate_tile_wall"));
                if (carrier != null && carrier != Items.AIR) {
                    ItemStack drop = new ItemStack(carrier);
                    RealityItemData.setRealityItemId(drop, wallItemId);
                    player.serverLevel().addFreshEntity(new ItemEntity(
                            player.serverLevel(), def.position().x() + 0.5, def.position().y() + 0.5, def.position().z() + 0.5, drop
                    ));
                }
            }
            player.swing(InteractionHand.MAIN_HAND, true);

            RealityMod.LOGGER.info("[RealityFramework] Broken and removed Reality Object {} by player {}",
                    def.id(), player.getName().getString());
            return;
        }

        // Handle right-click interaction / side block placement (USE)
        if ("USE".equals(payload.interactionType())) {
            ItemStack held = player.getMainHandItem();
            if (!held.isEmpty()) {
                Direction dir = Direction.valueOf(payload.hitFace().name());
                BlockPos basePos = new BlockPos((int) Math.floor(def.position().x()), (int) Math.floor(def.position().y()), (int) Math.floor(def.position().z()));
                BlockPos placePos = basePos.relative(dir);
                if (!com.reality.neoforge.item.reality.RealityItemInteractionHandler.canPlace(player,placePos,dir,held)) return;
                BlockState placeState = player.serverLevel().getBlockState(placePos);

                if (placeState.canBeReplaced()) {
                    if (RealityItemData.hasRealityItemId(held)) {
                        var optId = RealityItemData.getRealityItemId(held);
                        if (optId.isPresent() && "reality:reality_wall".equals(optId.get().asString())) {
                            RealityObjectId newId = RealityObjectId.of("reality", "wall_" + java.util.UUID.nameUUIDFromBytes((player.serverLevel().dimension().location() + ":" + placePos.toShortString()).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                            String dimension = player.serverLevel().dimension().location().toString();
                            RealityObjectDefinition newDef = RealityObjectDefinition.builder(
                                    newId, dimension, new Vector3d(placePos.getX(), placePos.getY(), placePos.getZ()))
                                    .localBounds(SpatialBounds.of(0, 0, 0, 1, 1, 1))
                                    .renderDefinitionRef("minecraft:deepslate_bricks")
                                    .stateScope(StateScope.PLAYER)
                                    .collisionDescriptor(CollisionDescriptor.custom(SpatialBounds.of(0, 0, 0, 1, 1, 1)))
                                    .interactionCapability(InteractionCapability.of("USE"))
                                    .rangePolicy(RangePolicy.of(64.0, 48.0, 16.0, 4.5, 32.0))
                                    .activationCondition(new com.reality.core.rule.condition.ComparisonCondition(
                                            VariableReference.observer(DefaultVariables.SAN_ID),
                                            com.reality.core.rule.condition.ComparisonOperator.GREATER_THAN_OR_EQUAL,
                                            50.0
                                    ))
                                    .build();

                            var objects = NeoForgeRealityObjectService.getInstance();
                            boolean occupied = objects.getRegistry().all().stream().anyMatch(o -> o.dimension().equals(dimension) && o.position().equals(newDef.position()));
                            if (occupied || !objects.registerObject(newDef)) {
                                player.sendSystemMessage(net.minecraft.network.chat.Component.literal("§c[Reality] 位置已占用或保存失败，未消耗物品")); return;
                            }

                            SoundType soundType = Blocks.DEEPSLATE_BRICKS.defaultBlockState().getSoundType(player.serverLevel(), placePos, player);
                            player.serverLevel().playSound(null, placePos, soundType.getPlaceSound(), SoundSource.BLOCKS,
                                    (soundType.getVolume() + 1.0F) / 2.0F, soundType.getPitch() * 0.8F);

                            if (!player.isCreative()) {
                                held.shrink(1);
                            }
                            player.swing(InteractionHand.MAIN_HAND, true);
                            return;
                        }
                    } else if (held.getItem() instanceof BlockItem blockItem) {
                        BlockState toPlace = blockItem.getBlock().defaultBlockState();
                        if (!toPlace.canSurvive(player.serverLevel(),placePos) || !player.serverLevel().isUnobstructed(toPlace,placePos,net.minecraft.world.phys.shapes.CollisionContext.of(player))) return;
                        var before = net.neoforged.neoforge.common.util.BlockSnapshot.create(player.level().dimension(),player.serverLevel(),placePos);
                        boolean placed = player.serverLevel().setBlock(placePos, toPlace, 3);
                        if (placed) {
                            if (net.neoforged.neoforge.event.EventHooks.onBlockPlace(player,before,dir)) { before.restore(); return; }
                            SoundType soundType = toPlace.getSoundType(player.serverLevel(), placePos, player);
                            player.serverLevel().playSound(null, placePos, soundType.getPlaceSound(), SoundSource.BLOCKS,
                                    (soundType.getVolume() + 1.0F) / 2.0F, soundType.getPitch() * 0.8F);

                            if (!player.isCreative()) {
                                held.shrink(1);
                            }
                            player.swing(InteractionHand.MAIN_HAND, true);
                            return;
                        }
                    }
                }
            }
        }

        // Execute triggered actions
        EventContext eventContext = buildEventContext(player, def, payload);
        for (ActionDefinition action : def.interactionCapability().onInteractActions()) {
            if (RealityMod.getInstance() != null && RealityMod.getInstance().getActionExecutor() != null) {
                var holder = RealityMod.getInstance().getHolderBridge().ofPlayer(player);
                RealityMod.getInstance().getActionExecutor().onServerAction(
                        action,
                        holder,
                        eventContext
                );
            }
        }

        // Dispatch ON_INTERACT game event
        if (RealityMod.getInstance() != null && RealityMod.getInstance().getEventDispatcher() != null) {
            RealityMod.getInstance().getEventDispatcher().dispatch(buildEventContext(player, def, payload));
        }

        RealityMod.LOGGER.info("[RealityFramework] Executed interaction '{}' on object {} for player {}",
                payload.interactionType(), def.id(), player.getName().getString());
    }

    private static ConditionEvaluationContext buildPlayerContext(ServerPlayer player) {
        return com.reality.neoforge.context.EvaluationContextHelper.buildPlayerContext(player);
    }

    private static EventContext buildEventContext(
            ServerPlayer player,
            RealityObjectDefinition def,
            ServerboundInteractRealityObjectPayload payload
    ) {
        var bridge = RealityMod.getInstance().getHolderBridge();
        return EventContext.builder(EventType.ON_INTERACT, def.id().asString())
                .withObserver(bridge.ofPlayer(player))
                .withExecutor(bridge.ofPlayer(player))
                .withWorld(bridge.ofLevel(player.level()))
                .withGameTime(player.level().getGameTime())
                .withAttribute("interaction_type", payload.interactionType())
                .withAttribute("hit_face", payload.hitFace().name())
                .withDeduplicationKey(player.getStringUUID() + ":" + def.id().asString() + ":" + player.level().getGameTime())
                .build();
    }

    public static BlockState resolveBlockState(String renderRef) {
        if (renderRef == null || renderRef.isBlank()) {
            return Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        }
        ResourceLocation loc = ResourceLocation.tryParse(renderRef);
        if (loc != null) {
            var block = BuiltInRegistries.BLOCK.get(loc);
            if (block != null && block != Blocks.AIR) {
                return block.defaultBlockState();
            }
        }
        return Blocks.DEEPSLATE_BRICKS.defaultBlockState();
    }
}
