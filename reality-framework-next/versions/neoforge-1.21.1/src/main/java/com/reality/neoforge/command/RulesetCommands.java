package com.reality.neoforge.command;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.reality.common.rule.publish.PublishResult;
import com.reality.common.rule.publish.RollbackResult;
import com.reality.common.rule.publish.RulePublishService;
import com.reality.core.rule.model.RuleSet;
import com.reality.neoforge.RealityMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import java.util.Optional;

/** ruleset command tree and its operations. Root authorization remains centralized. */
final class RulesetCommands {
    private RulesetCommands() {}

    static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> tree() {
        return Commands.literal("ruleset")
                .then(Commands.literal("status")
                        .executes(ctx -> {
                            Optional<RulePublishService> svcOpt = RealityMod.getInstance().getRuleLifecycleManager().getPublishService();
                            if (svcOpt.isEmpty()) {
                                ctx.getSource().sendFailure(Component.literal("§c[Reality] 规则生命周期服务尚未就绪"));
                                return 0;
                            }
                            RulePublishService svc = svcOpt.get();
                            RuleSet published = svc.getPublishedRuleSet();
                            int draftCount = svc.getDraftSnapshot().size();
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "§6[Reality 规则集状态]\n" +
                                            "§7- 已发布版本: §av" + published.version() + " §7(包含 §a" + published.size() + " §7条规则)\n" +
                                            "§7- 创作者草稿: §b" + draftCount + " §7条规则"
                            ), false);
                            return 1;
                        })
                )
                .then(Commands.literal("publish")
                        .executes(ctx -> executePublish(ctx.getSource(), "Command publish"))
                        .then(Commands.argument("comment", StringArgumentType.greedyString())
                                .executes(ctx -> executePublish(ctx.getSource(), StringArgumentType.getString(ctx, "comment")))
                        )
                )
                .then(Commands.literal("rollback")
                        .then(Commands.argument("version", LongArgumentType.longArg(1))
                                .executes(ctx -> {
                                    long targetVersion = LongArgumentType.getLong(ctx, "version");
                                    Optional<RulePublishService> svcOpt = RealityMod.getInstance().getRuleLifecycleManager().getPublishService();
                                    if (svcOpt.isEmpty()) {
                                        ctx.getSource().sendFailure(Component.literal("§c[Reality] 规则生命周期服务尚未就绪"));
                                        return 0;
                                    }
                                    RollbackResult result = svcOpt.get().rollback(targetVersion);
                                    if (result.success()) {
                                        if (!result.errors().isEmpty()) ctx.getSource().sendSuccess(() -> Component.literal("§e" + String.join("; ",result.errors())),false);
                                        ctx.getSource().sendSuccess(() -> Component.literal(
                                                "§a[Reality] 已成功回滚至历史版本 v" + targetVersion + " (生成新发布版本 v" + result.newVersion() + ")"
                                        ), true);
                                        return 1;
                                    } else {
                                        ctx.getSource().sendFailure(Component.literal("§c[Reality] 回滚失败: " + String.join("; ", result.errors())));
                                        return 0;
                                    }
                                })
                        )
                )
                .then(Commands.literal("revert")
                        .executes(ctx -> {
                            Optional<RulePublishService> svcOpt = RealityMod.getInstance().getRuleLifecycleManager().getPublishService();
                            if (svcOpt.isEmpty()) {
                                ctx.getSource().sendFailure(Component.literal("§c[Reality] 规则生命周期服务尚未就绪"));
                                return 0;
                            }
                            svcOpt.get().revertDraftToPublished();
                            ctx.getSource().sendSuccess(() -> Component.literal("§e[Reality] 草稿已重置为当前已发布版本"), true);
                            return 1;
                        })
                )
        ;
    }

    private static int executePublish(CommandSourceStack source, String comment) {
        Optional<RulePublishService> svcOpt = RealityMod.getInstance().getRuleLifecycleManager().getPublishService();
        if (svcOpt.isEmpty()) {
            source.sendFailure(Component.literal("§c[Reality] 规则生命周期服务尚未就绪"));
            return 0;
        }
        PublishResult result = svcOpt.get().publish(comment);
        if (result.success()) {
            if (!result.errors().isEmpty()) source.sendSuccess(() -> Component.literal("§e" + String.join("; ",result.errors())),false);
            source.sendSuccess(() -> Component.literal(
                    "§a[Reality] 规则集已成功原子发布为 v" + result.version() + " (包含 " + result.publishedSet().size() + " 条规则)"
            ), true);
            return 1;
        } else {
            source.sendFailure(Component.literal("§c[Reality] 发布失败 (已原子回滚):\n" + String.join("\n", result.errors())));
            return 0;
        }
    }
}
