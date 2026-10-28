package com.reality.neoforge.command;

import net.minecraft.world.item.ItemStack;
import com.reality.neoforge.RealityMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** tool command tree and its operations. Root authorization remains centralized. */
final class CreatorToolCommands {
    private CreatorToolCommands() {}

    static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> tree() {
        return Commands.literal("tool")
                .executes(ctx -> executeGiveCreatorTool(ctx.getSource()))
        ;
    }

    private static int executeGiveCreatorTool(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("§c[Reality] 该命令只能由游戏内玩家执行"));
            return 0;
        }

        ItemStack tool = new ItemStack(RealityMod.CREATOR_TOOL.get());
        if (!player.getInventory().add(tool)) {
            player.drop(tool, false);
        }

        source.sendSuccess(() -> Component.literal(
                "§a§l[Reality 创作者权杖已发放！]\n" +
                "§e✓ 已将专属编辑工具放入你的物品栏！\n" +
                "§6【使用说明】:\n" +
                "§b1. 自定义方块/箱子: §f手持权杖，直接右键世界中任意方块或箱子，即刻呼出【可视化配置工作台】！\n" +
                "§b2. 自定义变量/规则: §f手持权杖，直接右键空气，即刻呼出【全局规则与变量编辑器】！"
        ), true);
        return 1;
    }
}
