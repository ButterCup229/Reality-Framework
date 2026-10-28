package com.reality.neoforge.command;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.storage.NeoForgePlayerStateManager;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import java.util.Optional;

/** variable command tree and its operations. Root authorization remains centralized. */
final class VariableCommands {
    private VariableCommands() {}

    static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> tree() {
        return Commands.literal("variable")
                .then(Commands.literal("set")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .then(Commands.argument("value", DoubleArgumentType.doubleArg())
                                                .executes(ctx -> {
                                                    ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
                                                    String rawId = StringArgumentType.getString(ctx, "id");
                                                    double value = DoubleArgumentType.getDouble(ctx, "value");

                                                    VariableId varId;
                                                    try {
                                                        varId = VariableId.parse(rawId);
                                                    } catch (IllegalArgumentException e) {
                                                        ctx.getSource().sendFailure(Component.literal("§c[Reality] 变量 ID 格式无效: " + rawId));
                                                        return 0;
                                                    }

                                                    NeoForgePlayerStateManager manager = RealityMod.getInstance().getPlayerStateManager();
                                                    Optional<VariableDefinition> definition = manager.getVariableRegistry().find(varId);
                                                    if (definition.isEmpty()) {
                                                        ctx.getSource().sendFailure(Component.literal("§c[Reality] 未知变量定义: " + varId));
                                                        return 0;
                                                    }

                                                    try {
                                                        double clamped = manager.setAndSyncVariable(target, definition.get(), value);
                                                        ctx.getSource().sendSuccess(() -> Component.literal(
                                                                "§a[Reality] 已成功将玩家 " + target.getScoreboardName()
                                                                        + " 的变量 " + varId + " 设为 " + clamped
                                                        ), true);
                                                        return 1;
                                                    } catch (Exception e) {
                                                        ctx.getSource().sendFailure(Component.literal("§c[Reality] 设置变量失败: " + e.getMessage()));
                                                        return 0;
                                                    }
                                                })
                                        )
                                )
                        )
                )
                .then(Commands.literal("add")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .then(Commands.argument("delta", DoubleArgumentType.doubleArg())
                                                .executes(ctx -> {
                                                    ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
                                                    String rawId = StringArgumentType.getString(ctx, "id");
                                                    double delta = DoubleArgumentType.getDouble(ctx, "delta");
                                                    VariableId varId;
                                                    try {
                                                        varId = VariableId.parse(rawId);
                                                    } catch (IllegalArgumentException e) {
                                                        ctx.getSource().sendFailure(Component.literal("§c[Reality] 变量 ID 格式无效: " + rawId));
                                                        return 0;
                                                    }
                                                    NeoForgePlayerStateManager manager = RealityMod.getInstance().getPlayerStateManager();
                                                    double next = manager.addAndSyncVariable(target, varId, delta);
                                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                                            "§a[Reality] 已为玩家 " + target.getScoreboardName() + " 增加 " + varId + " by " + delta + " (当前: " + next + ")"
                                                    ), true);
                                                    return 1;
                                                })
                                        )
                                )
                        )
                )
                .then(Commands.literal("remove")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .executes(ctx -> {
                                            ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
                                            String rawId = StringArgumentType.getString(ctx, "id");
                                            VariableId varId;
                                            try {
                                                varId = VariableId.parse(rawId);
                                            } catch (IllegalArgumentException e) {
                                                ctx.getSource().sendFailure(Component.literal("§c[Reality] 变量 ID 格式无效: " + rawId));
                                                return 0;
                                            }
                                            NeoForgePlayerStateManager manager = RealityMod.getInstance().getPlayerStateManager();
                                            boolean removed = manager.removeAndSyncVariable(target, varId);
                                            if (removed) {
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "§a[Reality] 已从玩家 " + target.getScoreboardName() + " 身上移除变量: " + varId + " (该变量现为未定义/不存在)"
                                                ), true);
                                                return 1;
                                            } else {
                                                ctx.getSource().sendFailure(Component.literal("§e[Reality] 玩家 " + target.getScoreboardName() + " 原本就没有变量: " + varId));
                                                return 0;
                                            }
                                        })
                                )
                        )
                )
                .then(Commands.literal("has")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .executes(ctx -> {
                                            ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
                                            String rawId = StringArgumentType.getString(ctx, "id");
                                            VariableId varId;
                                            try {
                                                varId = VariableId.parse(rawId);
                                            } catch (IllegalArgumentException e) {
                                                ctx.getSource().sendFailure(Component.literal("§c[Reality] 变量 ID 格式无效: " + rawId));
                                                return 0;
                                            }
                                            NeoForgePlayerStateManager manager = RealityMod.getInstance().getPlayerStateManager();
                                            var state = manager.getPlayerStateService().get(target.getUUID());
                                            boolean has = state.isPresent() && state.get().has(varId);
                                            if (has) {
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "§a[Reality] 玩家 " + target.getScoreboardName() + " 【拥有】变量 " + varId + " = " + state.get().getRaw(varId).orElse(0.0)
                                                ), false);
                                            } else {
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "§e[Reality] 玩家 " + target.getScoreboardName() + " 【没有/未定义】变量 " + varId
                                                ), false);
                                            }
                                            return 1;
                                        })
                                )
                        )
                )
                .then(Commands.literal("list")
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> {
                                    ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
                                    NeoForgePlayerStateManager manager = RealityMod.getInstance().getPlayerStateManager();
                                    var stateOpt = manager.getPlayerStateService().get(target.getUUID());
                                    if (stateOpt.isEmpty()) {
                                        ctx.getSource().sendSuccess(() -> Component.literal("§7[Reality] 玩家 " + target.getScoreboardName() + " 当前无任何已存变量。"), false);
                                        return 1;
                                    }
                                    var vars = stateOpt.get().getAllVariables();
                                    ctx.getSource().sendSuccess(() -> Component.literal("§6[Reality 玩家 " + target.getScoreboardName() + " 当前拥有变量 (" + vars.size() + ")]:"), false);
                                    for (var entry : vars.entrySet()) {
                                        ctx.getSource().sendSuccess(() -> Component.literal("§7- §e" + entry.getKey() + " §7: §a" + entry.getValue()), false);
                                    }
                                    return 1;
                                })
                        )
                )
        ;
    }


}
