package com.reality.neoforge.command;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import com.reality.core.realityobject.CollisionDescriptor;
import com.reality.core.realityobject.InteractionCapability;
import com.reality.core.realityobject.RangePolicy;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.StateScope;
import com.reality.core.realityobject.Vector3d;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.realityobject.NeoForgeRealityObjectService;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/** object command tree and its operations. Root authorization remains centralized. */
final class ObjectCommands {
    private ObjectCommands() {}

    static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> tree() {
        return Commands.literal("object")
                .then(Commands.literal("spawn")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .executes(ctx -> executeObjectSpawn(ctx.getSource(), StringArgumentType.getString(ctx, "id"), null, null, 50.0))
                                .then(Commands.argument("block", StringArgumentType.string())
                                        .executes(ctx -> executeObjectSpawn(ctx.getSource(), StringArgumentType.getString(ctx, "id"), null, StringArgumentType.getString(ctx, "block"), 50.0))
                                        .then(Commands.argument("min_sanity", DoubleArgumentType.doubleArg())
                                                .executes(ctx -> executeObjectSpawn(ctx.getSource(), StringArgumentType.getString(ctx, "id"), null, StringArgumentType.getString(ctx, "block"), DoubleArgumentType.getDouble(ctx, "min_sanity")))
                                        )
                                )
                        )
                )
                .then(Commands.literal("spawn_at")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> executeObjectSpawn(ctx.getSource(), StringArgumentType.getString(ctx, "id"), BlockPosArgument.getLoadedBlockPos(ctx, "pos"), null, 50.0))
                                        .then(Commands.argument("block", StringArgumentType.string())
                                                .executes(ctx -> executeObjectSpawn(ctx.getSource(), StringArgumentType.getString(ctx, "id"), BlockPosArgument.getLoadedBlockPos(ctx, "pos"), StringArgumentType.getString(ctx, "block"), 50.0))
                                                .then(Commands.argument("min_sanity", DoubleArgumentType.doubleArg())
                                                        .executes(ctx -> executeObjectSpawn(ctx.getSource(), StringArgumentType.getString(ctx, "id"), BlockPosArgument.getLoadedBlockPos(ctx, "pos"), StringArgumentType.getString(ctx, "block"), DoubleArgumentType.getDouble(ctx, "min_sanity")))
                                                )
                                        )
                                )
                        )
                )
                .then(Commands.literal("remove")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .executes(ctx -> executeObjectRemove(ctx.getSource(), StringArgumentType.getString(ctx, "id")))
                        )
                )
                .then(Commands.literal("list")
                        .executes(ctx -> executeObjectList(ctx.getSource()))
                )
                .then(Commands.literal("clear")
                        .executes(ctx -> executeObjectClear(ctx.getSource()))
                )
        ;
    }

    private static int executeObjectSpawn(CommandSourceStack source, String rawId, BlockPos explicitPos, String blockRef, double minSanity) {
        BlockPos targetPos;
        ServerPlayer player = source.getPlayer();
        if (explicitPos != null) {
            targetPos = explicitPos;
        } else if (player != null) {
            targetPos = player.blockPosition().relative(player.getDirection(), 2);
        } else {
            source.sendFailure(Component.literal("§c[Reality] 控制台执行必须指定坐标 (使用 spawn_at 指令)"));
            return 0;
        }

        RealityObjectId objId;
        try {
            objId = rawId.contains(":") ? RealityObjectId.parse(rawId) : RealityObjectId.of("reality", rawId);
        } catch (Exception e) {
            source.sendFailure(Component.literal("§c[Reality] 对象 ID 格式无效: " + rawId));
            return 0;
        }

        String dimension = source.getLevel().dimension().location().toString();
        ComparisonCondition condition = minSanity >= 0
                ? new ComparisonCondition(
                        VariableReference.observer(com.reality.core.variable.DefaultVariables.SAN_ID),
                        ComparisonOperator.GREATER_THAN_OR_EQUAL,
                        minSanity
                  )
                : new ComparisonCondition(
                        VariableReference.observer(com.reality.core.variable.DefaultVariables.SAN_ID),
                        ComparisonOperator.LESS_THAN,
                        Math.abs(minSanity)
                  );

        String renderRef = (blockRef != null && !blockRef.isBlank()) ? blockRef : "minecraft:deepslate_bricks";

        RealityObjectDefinition def = RealityObjectDefinition.builder(objId, dimension, new Vector3d(targetPos.getX(), targetPos.getY(), targetPos.getZ()))
                .localBounds(SpatialBounds.of(0, 0, 0, 1, 2, 1))
                .renderDefinitionRef(renderRef)
                .stateScope(StateScope.PLAYER)
                .collisionDescriptor(CollisionDescriptor.custom(SpatialBounds.of(0, 0, 0, 1, 2, 1)))
                .interactionCapability(InteractionCapability.of("USE"))
                .rangePolicy(RangePolicy.of(64.0, 48.0, 16.0, 4.5, 32.0))
                .activationCondition(condition)
                .build();

        if (!NeoForgeRealityObjectService.getInstance().registerObject(def)) {
            source.sendFailure(Component.literal("§c[Reality] 对象未保存，请检查服务端日志")); return 0;
        }

        source.sendSuccess(() -> Component.literal(
                "§a[Reality] 已成功在 (" + targetPos.getX() + ", " + targetPos.getY() + ", " + targetPos.getZ() + ") 创建 Reality 墙体: " + objId
                        + "\n§7- 材质模型: §f" + renderRef
                        + "\n§7- 激活条件: §bSanity " + (minSanity >= 0 ? ">= " : "< ") + Math.abs(minSanity)
        ), true);
        return 1;
    }

    private static int executeObjectRemove(CommandSourceStack source, String rawId) {
        RealityObjectId objId;
        try {
            objId = rawId.contains(":") ? RealityObjectId.parse(rawId) : RealityObjectId.of("reality", rawId);
        } catch (Exception e) {
            source.sendFailure(Component.literal("§c[Reality] 对象 ID 格式无效: " + rawId));
            return 0;
        }

        boolean removed = NeoForgeRealityObjectService.getInstance().removeObject(objId);
        if (removed) {
            source.sendSuccess(() -> Component.literal("§a[Reality] 已成功移除 Reality 对象: " + objId), true);
            return 1;
        } else {
            source.sendFailure(Component.literal("§c[Reality] 对象不存在或保存失败: " + objId));
            return 0;
        }
    }

    private static int executeObjectList(CommandSourceStack source) {
        var all = NeoForgeRealityObjectService.getInstance().getRegistry().all();
        if (all.isEmpty()) {
            source.sendSuccess(() -> Component.literal("§7[Reality] 当前世界没有已注册的 Reality 对象"), false);
            return 1;
        }
        StringBuilder sb = new StringBuilder("§6[Reality 空间对象列表 (" + all.size() + " 个)]:\n");
        for (RealityObjectDefinition def : all) {
            sb.append("§7- §f").append(def.id().asString())
                    .append(" §7@ §e(").append((int) def.position().x()).append(", ").append((int) def.position().y()).append(", ").append((int) def.position().z()).append(")")
                    .append(" §7[").append(def.dimension()).append("]\n");
        }
        source.sendSuccess(() -> Component.literal(sb.toString().trim()), false);
        return all.size();
    }

    private static int executeObjectClear(CommandSourceStack source) {
        int count = NeoForgeRealityObjectService.getInstance().getRegistry().all().size();
        NeoForgeRealityObjectService.getInstance().clear();
        source.sendSuccess(() -> Component.literal("§e[Reality] 已清空所有 Reality 对象 (共清除 " + count + " 个)"), true);
        return count;
    }
}
