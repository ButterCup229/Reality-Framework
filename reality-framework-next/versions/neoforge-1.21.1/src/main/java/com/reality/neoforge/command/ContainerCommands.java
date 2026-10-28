package com.reality.neoforge.command;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.reality.core.id.VariableId;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.model.VariableReference;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import com.reality.neoforge.container.adapter.StorageBlockAdapter;
import com.reality.neoforge.container.adapter.StorageBlockAdapterRegistry;
import net.minecraft.world.level.block.state.BlockState;
import com.reality.core.container.ConditionalContainerBranch;
import com.reality.core.container.ContainerId;
import com.reality.neoforge.container.NeoForgePersonalContainerService;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.BlockHitResult;
import java.io.IOException;

/** container command tree and its operations. Root authorization remains centralized. */
final class ContainerCommands {
    private ContainerCommands() {}

    static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> tree() {
        return Commands.literal("container")
                .then(Commands.literal("bind")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .executes(ctx -> executeContainerBind(ctx.getSource(), StringArgumentType.getString(ctx, "id"), null, 27))
                                .then(Commands.argument("title", StringArgumentType.string())
                                        .executes(ctx -> executeContainerBind(ctx.getSource(), StringArgumentType.getString(ctx, "id"), StringArgumentType.getString(ctx, "title"), 27))
                                )
                        )
                )
                .then(Commands.literal("unbind")
                        .executes(ctx -> executeContainerUnbind(ctx.getSource()))
                )
                .then(Commands.literal("open")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .executes(ctx -> executeContainerOpen(ctx.getSource(), StringArgumentType.getString(ctx, "id")))
                        )
                )
                .then(Commands.literal("list")
                        .executes(ctx -> executeContainerList(ctx.getSource()))
                )
                .then(Commands.literal("bind_sanity")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .then(Commands.argument("threshold", DoubleArgumentType.doubleArg())
                                        .executes(ctx -> executeContainerBindSanity(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                DoubleArgumentType.getDouble(ctx, "threshold"),
                                                null,
                                                null
                                        ))
                                        .then(Commands.argument("high_title", StringArgumentType.string())
                                                .then(Commands.argument("low_title", StringArgumentType.string())
                                                        .executes(ctx -> executeContainerBindSanity(
                                                                ctx.getSource(),
                                                                StringArgumentType.getString(ctx, "id"),
                                                                DoubleArgumentType.getDouble(ctx, "threshold"),
                                                                StringArgumentType.getString(ctx, "high_title"),
                                                                StringArgumentType.getString(ctx, "low_title")
                                                        ))
                                                )
                                        )
                                )
                        )
                )
                .then(Commands.literal("branch")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .then(Commands.argument("var", StringArgumentType.string())
                                        .then(Commands.argument("op", StringArgumentType.string())
                                                .then(Commands.argument("threshold", DoubleArgumentType.doubleArg())
                                                        .then(Commands.argument("target_id", StringArgumentType.string())
                                                                .executes(ctx -> executeContainerAddBranch(
                                                                        ctx.getSource(),
                                                                        StringArgumentType.getString(ctx, "id"),
                                                                        StringArgumentType.getString(ctx, "var"),
                                                                        StringArgumentType.getString(ctx, "op"),
                                                                        DoubleArgumentType.getDouble(ctx, "threshold"),
                                                                        StringArgumentType.getString(ctx, "target_id"),
                                                                        null
                                                                ))
                                                                .then(Commands.argument("title", StringArgumentType.string())
                                                                        .executes(ctx -> executeContainerAddBranch(
                                                                                ctx.getSource(),
                                                                                StringArgumentType.getString(ctx, "id"),
                                                                                StringArgumentType.getString(ctx, "var"),
                                                                                StringArgumentType.getString(ctx, "op"),
                                                                                DoubleArgumentType.getDouble(ctx, "threshold"),
                                                                                StringArgumentType.getString(ctx, "target_id"),
                                                                                StringArgumentType.getString(ctx, "title")
                                                                        ))
                                                                )
                                                        )
                                                )
                                        )
                                )
                        )
                )
                .then(Commands.literal("clear")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> executeContainerClear(ctx.getSource(), StringArgumentType.getString(ctx, "id"), EntityArgument.getPlayer(ctx, "player")))
                                )
                        )
                )
        ;
    }

    private static int executeContainerBind(CommandSourceStack source, String rawId, String title, int slotCount) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("§c[Reality] 该命令只能由游戏内玩家执行"));
            return 0;
        }

        ContainerId containerId;
        try {
            containerId = ContainerId.parse(rawId);
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal("§c[Reality] 容器 ID 格式无效: " + rawId));
            return 0;
        }

        HitResult hit = player.pick(5.0D, 0.0F, false);
        if (hit.getType() != HitResult.Type.BLOCK) {
            source.sendFailure(Component.literal("§c[Reality] 请看向一个有效的物理方块（如箱子、木桶等）"));
            return 0;
        }

        BlockHitResult blockHit = (BlockHitResult) hit;
        BlockPos pos = blockHit.getBlockPos();
        String dimension = player.serverLevel().dimension().location().toString();

        BlockState state = player.serverLevel().getBlockState(pos);
        StorageBlockAdapter adapter = StorageBlockAdapterRegistry.getInstance().getAdapterOrDefault(player.serverLevel(), pos, state);
        int naturalCapacity = adapter.getSlotCount(player.serverLevel(), pos, state);
        int effectiveSlots = (slotCount > 0 && slotCount != 27) ? slotCount : naturalCapacity;
        String blockName = state.getBlock().getName().getString();

        try {
            var def = NeoForgePersonalContainerService.getInstance().bindContainer(
                    containerId, dimension, pos, title != null ? title : ("Personal " + blockName), effectiveSlots
            );
            source.sendSuccess(() -> Component.literal(
                    "§a[Reality] 成功将【" + blockName + "】 (" + pos.toShortString() + ") 绑定为个人容器: §e" + def.id() + " §7(" + def.title() + ", " + def.slotCount() + "格)"
            ), true);
            return 1;
        } catch (IOException e) {
            source.sendFailure(Component.literal("§c[Reality] 绑定失败: " + e.getMessage()));
            return 0;
        }
    }

    private static int executeContainerUnbind(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("§c[Reality] 该命令只能由游戏内玩家执行"));
            return 0;
        }

        HitResult hit = player.pick(5.0D, 0.0F, false);
        if (hit.getType() != HitResult.Type.BLOCK) {
            source.sendFailure(Component.literal("§c[Reality] 请看向目标方块"));
            return 0;
        }

        BlockHitResult blockHit = (BlockHitResult) hit;
        BlockPos pos = blockHit.getBlockPos();
        String dimension = player.serverLevel().dimension().location().toString();

        try {
            boolean removed = NeoForgePersonalContainerService.getInstance().unbindAt(dimension, pos);
            if (removed) {
                source.sendSuccess(() -> Component.literal("§a[Reality] 已成功解除该位置的个人容器绑定: " + pos.toShortString()), true);
                return 1;
            } else {
                source.sendFailure(Component.literal("§c[Reality] 该方块未绑定任何个人容器"));
                return 0;
            }
        } catch (IOException e) {
            source.sendFailure(Component.literal("§c[Reality] 解除绑定失败: " + e.getMessage()));
            return 0;
        }
    }

    private static int executeContainerOpen(CommandSourceStack source, String rawId) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("§c[Reality] 该命令只能由游戏内玩家执行"));
            return 0;
        }

        ContainerId containerId;
        try {
            containerId = ContainerId.parse(rawId);
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal("§c[Reality] 容器 ID 格式无效: " + rawId));
            return 0;
        }

        boolean opened = NeoForgePersonalContainerService.getInstance().openPersonalContainer(player, containerId, null);
        if (opened) {
            source.sendSuccess(() -> Component.literal("§a[Reality] 成功打开个人容器: " + containerId), false);
            return 1;
        } else {
            source.sendFailure(Component.literal("§c[Reality] 无法打开个人容器: " + containerId));
            return 0;
        }
    }

    private static int executeContainerList(CommandSourceStack source) {
        var defs = NeoForgePersonalContainerService.getInstance().getRegistry().getAll();
        if (defs.isEmpty()) {
            source.sendSuccess(() -> Component.literal("§7[Reality] 当前未注册任何个人容器。"), false);
            return 1;
        }

        StringBuilder sb = new StringBuilder("§6=== 当前已注册的个人容器 (" + defs.size() + ") ===\n");
        for (var def : defs) {
            sb.append("§e- ").append(def.id().asString()).append(" §7(\"").append(def.title()).append("\")");
            def.location().ifPresent(loc -> sb.append(" @ ").append(loc.asKey()));
            sb.append("\n");
        }
        source.sendSuccess(() -> Component.literal(sb.toString().trim()), false);
        return defs.size();
    }

    private static int executeContainerClear(CommandSourceStack source, String rawId, ServerPlayer target) {
        ContainerId containerId;
        try {
            containerId = ContainerId.parse(rawId);
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal("§c[Reality] 容器 ID 格式无效: " + rawId));
            return 0;
        }

        try {
            boolean cleared = NeoForgePersonalContainerService.getInstance().getManager().clearPlayerInventory(containerId, target.getUUID());
            if (cleared) {
                source.sendSuccess(() -> Component.literal("§a[Reality] 已清空玩家 " + target.getScoreboardName() + " 在容器 " + containerId + " 的个人库存"), true);
                return 1;
            } else {
                source.sendFailure(Component.literal("§c[Reality] 未找到玩家 " + target.getScoreboardName() + " 在容器 " + containerId + " 的库存记录"));
                return 0;
            }
        } catch (IOException e) {
            source.sendFailure(Component.literal("§c[Reality] 清除失败: " + e.getMessage()));
            return 0;
        }
    }

    private static int executeContainerBindSanity(CommandSourceStack source, String rawId, double threshold, String highTitle, String lowTitle) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("§c[Reality] 该命令只能由游戏内玩家执行"));
            return 0;
        }

        ContainerId containerId;
        try {
            containerId = ContainerId.parse(rawId);
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal("§c[Reality] 容器 ID 格式无效: " + rawId));
            return 0;
        }

        HitResult hit = player.pick(5.0D, 0.0F, false);
        if (hit.getType() != HitResult.Type.BLOCK) {
            source.sendFailure(Component.literal("§c[Reality] 请看向一个有效的物理方块（如箱子、木桶等）"));
            return 0;
        }

        BlockHitResult blockHit = (BlockHitResult) hit;
        BlockPos pos = blockHit.getBlockPos();
        String dimension = player.serverLevel().dimension().location().toString();

        BlockState state = player.serverLevel().getBlockState(pos);
        StorageBlockAdapter adapter = StorageBlockAdapterRegistry.getInstance().getAdapterOrDefault(player.serverLevel(), pos, state);
        int slots = adapter.getSlotCount(player.serverLevel(), pos, state);
        String blockName = state.getBlock().getName().getString();

        try {
            var def = NeoForgePersonalContainerService.getInstance().bindSanityContainer(
                    containerId, dimension, pos, threshold, highTitle, lowTitle, slots
            );
            source.sendSuccess(() -> Component.literal(
                    "§a§l[Reality] 成功将【" + blockName + "】 " + pos.toShortString() + " 绑定为理智条件容器 (容量: " + slots + "格)！\n" +
                    "§7- 基础容器: §f" + def.id() + " §a(" + def.title() + ")\n" +
                    "§7- 分支条件: §bSanity < " + threshold + " §c(" + (lowTitle != null ? lowTitle : "深渊空间") + ")\n" +
                    "§e右键打开该方块将自动根据您的理智数值切换不同的空间！"
            ), true);
            return 1;
        } catch (IOException e) {
            source.sendFailure(Component.literal("§c[Reality] 绑定失败: " + e.getMessage()));
            return 0;
        }
    }

    private static int executeContainerAddBranch(CommandSourceStack source, String rawBaseId, String rawVar, String rawOp, double threshold, String rawTargetId, String title) {
        ContainerId baseId;
        ContainerId targetId;
        try {
            baseId = ContainerId.parse(rawBaseId);
            targetId = ContainerId.parse(rawTargetId);
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal("§c[Reality] 容器 ID 格式无效: " + e.getMessage()));
            return 0;
        }

        VariableId varId;
        try {
            varId = VariableId.parse(rawVar);
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal("§c[Reality] 变量 ID 格式无效: " + rawVar));
            return 0;
        }

        ComparisonOperator op;
        try {
            op = ComparisonOperator.fromSymbol(rawOp);
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal("§c[Reality] 比较操作符无效（支持 <, <=, ==, >=, >, !=）: " + rawOp));
            return 0;
        }

        ComparisonCondition condition = new ComparisonCondition(
                VariableReference.player(varId),
                op,
                threshold
        );
        ConditionalContainerBranch branch = ConditionalContainerBranch.of(
                condition,
                targetId,
                title != null ? title : "Branch Container",
                27
        );

        try {
            NeoForgePersonalContainerService.getInstance().addBranch(baseId, branch);
            source.sendSuccess(() -> Component.literal(
                    "§a[Reality] 成功为容器 " + baseId + " 添加条件分支: " + varId + " " + op.symbol() + " " + threshold + " -> " + targetId
            ), true);
            return 1;
        } catch (Exception e) {
            source.sendFailure(Component.literal("§c[Reality] 添加分支失败: " + e.getMessage()));
            return 0;
        }
    }
}
