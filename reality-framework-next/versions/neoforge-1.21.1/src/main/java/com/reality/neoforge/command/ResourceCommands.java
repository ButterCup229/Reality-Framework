package com.reality.neoforge.command;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** resource command tree and its operations. Root authorization remains centralized. */
final class ResourceCommands {
    private ResourceCommands() {}

    static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> tree() {
        return Commands.literal("resource")
                .then(Commands.literal("reload")
                        .executes(ctx -> executeResourceReload(ctx.getSource()))
                )
                .then(Commands.literal("status")
                        .executes(ctx -> executeResourceStatus(ctx.getSource()))
                )
        ;
    }

    private static int executeResourceReload(CommandSourceStack source) {
        var serverManager = com.reality.neoforge.server.resource.NeoForgeServerResourceManager.getInstance();
        if(!serverManager.reload()){source.sendFailure(Component.literal("§c[Reality] 素材扫描失败；原清单保留，请查看服务端日志"));return 0;}
        var manifest = serverManager.getCurrentManifest();

        if (source.getServer() != null) {
            for (ServerPlayer player : source.getServer().getPlayerList().getPlayers()) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                        new com.reality.neoforge.network.resource.ClientboundResourceManifestPayload(
                                manifest.version(),
                                java.util.List.copyOf(manifest.descriptors().values())
                        )
                );
            }
        }

        source.sendSuccess(() -> Component.literal(
                "§a[Reality] 资源清单已重新扫描并发布！\n" +
                "§7- 清单版本: §av" + manifest.version() + "\n" +
                "§7- 资源总数: §e" + manifest.size() + " 个\n" +
                "§7- 资源总大小: §b" + (manifest.totalSize() / 1024) + " KB\n" +
                "§e✓ 已广播给所有在线玩家同步最新素材！"
        ), true);
        return 1;
    }

    private static int executeResourceStatus(CommandSourceStack source) {
        var serverManager = com.reality.neoforge.server.resource.NeoForgeServerResourceManager.getInstance();
        var manifest = serverManager.getCurrentManifest();

        source.sendSuccess(() -> Component.literal(
                "§6[Reality 资源分发系统状态]:\n" +
                "§7- 服务端清单版本: §av" + manifest.version() + "\n" +
                "§7- 世界素材数量: §e" + manifest.size() + " 个\n" +
                "§7- 素材总大小: §b" + (manifest.totalSize() / 1024) + " KB (" + String.format("%.2f", manifest.totalSize() / (1024.0 * 1024.0)) + " MB)\n" +
                "§7- 单文件上限: §c" + (com.reality.core.resource.ResourceTransferPolicy.DEFAULT.maxSingleResourceSize() / (1024 * 1024)) + " MB\n" +
                "§7- 单客户端带宽配额: §a" + (com.reality.core.resource.ResourceTransferPolicy.DEFAULT.bytesPerSecondPerClient() / 1024) + " KB/s"
        ), false);
        return 1;
    }
}
