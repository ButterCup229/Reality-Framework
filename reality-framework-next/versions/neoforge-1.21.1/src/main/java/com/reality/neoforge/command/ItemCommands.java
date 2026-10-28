package com.reality.neoforge.command;

import com.reality.core.realityitem.RealityItemId;
import com.reality.neoforge.item.reality.NeoForgeRealityItemService;
import com.reality.neoforge.item.reality.RealityItemData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** item command tree and its operations. Root authorization remains centralized. */
final class ItemCommands {
    private ItemCommands() {}

    static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> tree() {
        return Commands.literal("item")
                .then(Commands.literal("give")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .executes(ctx -> executeItemGive(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"), StringArgumentType.getString(ctx, "id"), 1))
                                        .then(Commands.argument("count", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 64))
                                                .executes(ctx -> executeItemGive(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"), StringArgumentType.getString(ctx, "id"), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "count")))
                                        )
                                )
                        )
                )
                .then(Commands.literal("bind")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .executes(ctx -> executeItemBind(ctx.getSource(), StringArgumentType.getString(ctx, "id")))
                        )
                )
                .then(Commands.literal("list")
                        .executes(ctx -> executeItemList(ctx.getSource()))
                )
                .then(Commands.literal("reload")
                        .executes(ctx -> executeItemReload(ctx.getSource()))
                )
        ;
    }

    static int executeItemGive(CommandSourceStack source, ServerPlayer player, String rawId, int count) {
        RealityItemId itemId;
        try {
            itemId = rawId.contains(":") ? RealityItemId.parse(rawId) : RealityItemId.of("reality", rawId);
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal("§c[Reality] 物品 ID 格式无效: " + rawId));
            return 0;
        }

        var registry = NeoForgeRealityItemService.getInstance().getRegistry();
        var defOpt = registry.find(itemId);
        if (defOpt.isEmpty() && !rawId.contains(":")) {
            defOpt = registry.all().stream().filter(d -> d.id().path().equalsIgnoreCase(rawId)).findFirst();
            if (defOpt.isPresent()) {
                itemId = defOpt.get().id();
            }
        }
        if (defOpt.isEmpty()) {
            source.sendFailure(Component.literal("§c[Reality] 未找到该 Reality Item 定义: " + itemId));
            return 0;
        }

        var def = defOpt.get();
        var carrierLoc = ResourceLocation.fromNamespaceAndPath(def.defaultCarrier().namespace(), def.defaultCarrier().path());
        var item = BuiltInRegistries.ITEM.get(carrierLoc);
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            source.sendFailure(Component.literal("§c[Reality] 载体物品不存在: " + def.defaultCarrier()));
            return 0;
        }

        ItemStack stack = new ItemStack(item, count);
        RealityItemData.setRealityItemId(stack, itemId);

        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }

        source.sendSuccess(() -> Component.literal(
                "§a[Reality] 已成功给予玩家 " + player.getScoreboardName() + " " + count + " 个异化物品: " + def.id()
        ), true);
        return 1;
    }

    private static int executeItemList(CommandSourceStack source) {
        var all = NeoForgeRealityItemService.getInstance().getRegistry().all();
        if (all.isEmpty()) {
            source.sendSuccess(() -> Component.literal("§7[Reality] 当前未注册任何 Reality 逻辑物品。"), false);
            return 1;
        }

        StringBuilder sb = new StringBuilder("§6[Reality 逻辑物品列表 (共 " + all.size() + " 个)]:\n");
        for (var def : all) {
            sb.append("§7- §e[").append(def.id().asString()).append("] §f")
                    .append(def.defaultVisual().displayName())
                    .append(" §7(载体: §b").append(def.defaultCarrier().asString())
                    .append("§7, 行为: §a").append(def.defaultBehavior().useType())
                    .append("§7, 异变规则: §d").append(def.rules().size()).append(" 条)\n");
        }
        source.sendSuccess(() -> Component.literal(sb.toString().trim()), false);
        return all.size();
    }

    private static int executeItemReload(CommandSourceStack source) {
        var service = NeoForgeRealityItemService.getInstance();
        service.reloadAndSync(source.getServer());
        int count = service.getRegistry().all().size();
        source.sendSuccess(() -> Component.literal(
                "§a§l[Reality 物品系统已热重载！]\n" +
                "§e✓ 已重新扫描并加载外部 JSON 物品定义 (当前共 " + count + " 个物品)！\n" +
                "§7- 存储路径: saves/<世界>/reality/data/items/\n" +
                "§e✓ 已广播给所有在线玩家同步最新物品定义与视觉模型！"
        ), true);
        return count;
    }

    private static int executeItemBind(CommandSourceStack source, String rawId) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("§c[Reality] 该指令仅限玩家执行"));
            return 0;
        }

        RealityItemId itemId;
        try {
            itemId = rawId.contains(":") ? RealityItemId.parse(rawId) : RealityItemId.of("reality", rawId);
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal("§c[Reality] 物品 ID 格式无效: " + rawId));
            return 0;
        }

        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) {
            source.sendFailure(Component.literal("§c[Reality] 主手未持有任何物品"));
            return 0;
        }

        RealityItemData.setRealityItemId(held, itemId);
        source.sendSuccess(() -> Component.literal(
                "§a[Reality] 已成功将主手物品绑定为: " + itemId
        ), true);
        return 1;
    }
}
