package com.reality.neoforge.command;

import com.reality.core.realityitem.RealityItemId;
import com.reality.neoforge.item.reality.NeoForgeRealityItemService;
import net.minecraft.world.item.ItemStack;
import com.reality.neoforge.RealityMod;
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
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import com.reality.neoforge.container.adapter.StorageBlockAdapter;
import com.reality.neoforge.container.adapter.StorageBlockAdapterRegistry;
import net.minecraft.world.level.block.state.BlockState;
import com.reality.core.container.ContainerId;
import com.reality.neoforge.container.NeoForgePersonalContainerService;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.BlockHitResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** test command tree and its operations. Root authorization remains centralized. */
final class DiagnosticCommands {
    private DiagnosticCommands() {}

    static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> tree() {
        return Commands.literal("test")
                .executes(ctx -> executeTestMenu(ctx.getSource()))
                .then(Commands.literal("menu")
                        .executes(ctx -> executeTestMenu(ctx.getSource()))
                )
                .then(Commands.literal("container")
                        .executes(ctx -> executeTestContainer(ctx.getSource()))
                )
                .then(Commands.literal("wall")
                        .executes(ctx -> executeTestWall(ctx.getSource()))
                )
                .then(Commands.literal("item")
                        .executes(ctx -> executeTestItem(ctx.getSource()))
                )
                .then(Commands.literal("resource")
                        .executes(ctx -> executeTestResource(ctx.getSource()))
                )
                .then(Commands.literal("placed")
                        .executes(ctx -> executeTestPlaced(ctx.getSource()))
                )
                .then(Commands.literal("m6")
                        .executes(ctx -> {
                            var ruleManager = RealityMod.getInstance().getRuleLifecycleManager();
                            if (ruleManager != null) {
                                ruleManager.seedM6DemoRules();
                            }

                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "§a§l[Reality M6 掉落结算测试环境]\n" +
                                    "§e✓ M6 演示规则已强制激活发布！\n" +
                                    "§7- 规则 1: §f破坏石头 (minecraft:stone) §7[当 SAN < 50 时掉落 §b钻石§7]\n" +
                                    "§7- 规则 2: §f破坏深板岩 (minecraft:deepslate) §7[当 SAN < 50 时掉落 §a绿宝石§7]\n" +
                                    "§6【快捷测试步骤】:\n" +
                                    "§b1. 降San测试: §f/reality variable set @s reality:san 20\n" +
                                    "§7   (去挖石头，掉落物立即由原石变为钻石！)\n" +
                                    "§b2. 恢复San测试: §f/reality variable set @s reality:san 100\n" +
                                    "§7   (去挖石头，恢复原版原石掉落！)\n" +
                                    "§b3. 生存挖掘Reality墙体: 切换到生存模式手持镐子挖掘，可清晰看到裂纹阶段(0-9)与岩石碎裂粒子！"
                            ), true);
                            return 1;
                        })
                )
        ;
    }

    private static int executeTestContainer(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("§c[Reality] 该命令只能由游戏内玩家执行"));
            return 0;
        }

        HitResult hit = player.pick(5.0D, 0.0F, false);
        if (hit.getType() != HitResult.Type.BLOCK) {
            source.sendFailure(Component.literal("§c[Reality] 请先看向一个物理方块（如箱子、木桶等）以进行快速绑定！"));
            return 0;
        }

        BlockHitResult blockHit = (BlockHitResult) hit;
        BlockPos pos = blockHit.getBlockPos();
        String dimension = player.serverLevel().dimension().location().toString();

        BlockState state = player.serverLevel().getBlockState(pos);
        StorageBlockAdapter adapter = StorageBlockAdapterRegistry.getInstance().getAdapterOrDefault(player.serverLevel(), pos, state);
        int slots = adapter.getSlotCount(player.serverLevel(), pos, state);
        String blockName = state.getBlock().getName().getString();

        ContainerId demoId = ContainerId.of("reality", "test_container_" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ());
        try {
            NeoForgePersonalContainerService.getInstance().bindSanityContainer(
                    demoId,
                    dimension,
                    pos,
                    50.0,
                    "§a神智清醒之" + blockName + " (Sanity >= 50)",
                    "§c狂乱深渊之" + blockName + " (Sanity < 50)",
                    slots
            );

            source.sendSuccess(() -> Component.literal(
                    "§a§l[Reality 数值条件容器测试环境已就绪！]\n" +
                    "§e✓ 已成功将【" + blockName + "】 (" + pos.toShortString() + ") 绑定为理智分支容器 (容量: " + slots + "格)！\n" +
                    "§6【快捷验证流程】:\n" +
                    "§b1. 高San测试: §f当前理智默认 100(>= 50)，右键打开为【清醒之" + blockName + "】，放入物品 A\n" +
                    "§b2. 降San测试: §f执行 /reality variable set @s reality:san 20\n" +
                    "§b3. 自动切换容器: §f再次右键同一个方块，系统检测到San < 50，自动打开【深渊之" + blockName + "】！放入物品 B\n" +
                    "§b4. 恢复San测试: §f执行 /reality variable set @s reality:san 100，再次右键，恢复打开【清醒之" + blockName + "】，物品 A 完好如初！"
            ), true);
            return 1;
        } catch (IOException e) {
            source.sendFailure(Component.literal("§c[Reality] 绑定测试箱失败: " + e.getMessage()));
            return 0;
        }
    }

    private static int executeTestMenu(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal(
                "§6§l================== [ Reality 核心功能测试中心 ] ==================\n" +
                "§e请在聊天栏输入或直接点击下列指令，体验对应自定义玩法：\n\n" +
                "§6▶ /reality tool\n" +
                "§7  - 【创作者权杖】: 一键获取专属工具，手持右键任意方块/箱子弹窗可视化自定义！\n\n" +
                "§a▶ /reality test container\n" +
                "§7  - 【自定义箱子测试】: 面向任意箱子/木桶，一键绑定为高低理智独立库存容器\n\n" +
                "§b▶ /reality test wall\n" +
                "§7  - 【自定义方块/墙体测试】: 在正前方生成虚妄黑曜石之墙，测试理智阻挡与穿透\n\n" +
                "§c▶ /reality test m6\n" +
                "§7  - 【自定义掉落测试】: 激活低理智挖石头掉钻石、深板岩掉绿宝石\n\n" +
                "§d▶ /reality test item\n" +
                "§7  - 【自定义物品测试】: 获得异化血肉，测试低理智形态异变与放置行为\n\n" +
                "§e▶ /reality test resource\n" +
                "§7  - 【自定义素材测试】: 体验世界 assets 文件夹素材自动分发与本地缓存\n\n" +
                "§6【创作者图形化界面】: §f按键盘 §eO §f键即可随时呼出全功能图形化编辑器！\n" +
                "§6§l==============================================================="
        ), false);
        return 1;
    }

    private static int executeTestWall(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("§c[Reality] 该命令只能由游戏内玩家执行"));
            return 0;
        }

        BlockPos playerPos = player.blockPosition();
        BlockPos wallPos = playerPos.relative(player.getDirection(), 2);
        String dimension = player.serverLevel().dimension().location().toString();
        RealityObjectId wallId = RealityObjectId.of("reality", "test_wall");

        ComparisonCondition condition = new ComparisonCondition(
                VariableReference.observer(com.reality.core.variable.DefaultVariables.SAN_ID),
                ComparisonOperator.GREATER_THAN_OR_EQUAL,
                50.0
        );

        RealityObjectDefinition def = RealityObjectDefinition.builder(wallId, dimension, new Vector3d(wallPos.getX(), wallPos.getY(), wallPos.getZ()))
                .localBounds(SpatialBounds.of(0, 0, 0, 1, 2, 1))
                .renderDefinitionRef("minecraft:crying_obsidian")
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
                "§a§l[Reality 自定义方块/虚妄之墙测试环境已就绪！]\n" +
                "§e✓ 已在你正前方 (" + wallPos.toShortString() + ") 生成自定义虚妄之墙 (哭泣黑曜石)！\n" +
                "§6【快捷验证流程】:\n" +
                "§b1. 高San测试: §f当前默认理智 100(>= 50)，黑曜石墙真实可见并挡住你，无法穿过！\n" +
                "§b2. 降San测试: §f执行 /reality variable set @s reality:san 20\n" +
                "§b3. 虚妄穿透: §f墙体瞬间隐形消失，你可以直接走过去穿透该位置！\n" +
                "§b4. 恢复San测试: §f执行 /reality variable set @s reality:san 100，墙体再次出现挡住你！\n" +
                "§7(提示: 测试完毕后可输入 /reality object remove reality:test_wall 清除该墙体)"
        ), true);
        return 1;
    }

    private static int executeTestItem(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("§c[Reality] 该命令只能由游戏内玩家执行"));
            return 0;
        }

        ItemCommands.executeItemGive(source, player, "reality:eldritch_flesh", 1);
        if (NeoForgeRealityItemService.getInstance().getRegistry().has(RealityItemId.of("horror", "blood_chalice"))) {
            ItemCommands.executeItemGive(source, player, "horror:blood_chalice", 1);
        }

        source.sendSuccess(() -> Component.literal(
                "§a§l[Reality 逻辑物品与创作者数据驱动系统已就绪！]\n" +
                "§e✓ 已给予测试物品【异化血肉】与【鲜血圣杯】！\n" +
                "§6【快捷验证流程】:\n" +
                "§b1. 高San状态: §f手持【鲜血圣杯】，右键饮用将扣除20理智并获得急速生命恢复！\n" +
                "§b2. 降San异化: §f执行 /reality variable set @s reality:san 20，圣杯瞬间异变为【旧日神之髓】！手持异化血肉右键地面可放置肉瘤！\n" +
                "§b3. 创作者自由扩展: §f在 saves/<世界>/reality/data/items/ 放入任意自定义 JSON 物品，输入 /reality item reload 即可全服即时热更新！\n" +
                "§b4. 物品管理指令: §f/reality item list 查看所有物品，/reality item give <玩家> <id> [数量] 给予物品。"
        ), true);
        return 1;
    }

    private static int executeTestResource(CommandSourceStack source) {
        try {
            var worldPaths = RealityMod.getInstance().getPathProvider().resolveWorldPaths(source.getServer());
            Path assetsDir = worldPaths.assetsDir();
            Path testTexDir = assetsDir.resolve("textures");
            Files.createDirectories(testTexDir);
            Path sampleFile = testTexDir.resolve("sample_horror_mark.png");
            if (!Files.exists(sampleFile)) {
                Files.write(sampleFile, com.reality.common.resource.fallback.ResourceFallbackProvider.getFallbackData(
                        com.reality.core.resource.ResourceId.of("reality", "sample_horror_mark.png"),
                        com.reality.core.resource.ResourceType.TEXTURE
                ));
            }

            var serverManager = com.reality.neoforge.server.resource.NeoForgeServerResourceManager.getInstance();
            if(!serverManager.reload())throw new IOException("素材扫描失败，原清单保留");
            var manifest = serverManager.getCurrentManifest();
            for(var online:source.getServer().getPlayerList().getPlayers())serverManager.onPlayerJoin(online);

            source.sendSuccess(() -> Component.literal(
                    "§a§l[Reality T16 自定义素材分发测试已执行！]\n" +
                    "§e✓ 已在世界素材目录 saves/<世界>/reality/assets/textures/ 中生成测试素材: sample_horror_mark.png\n" +
                    "§7- 服务端已自动计算 SHA-256 并更新资源清单 (当前版本 v" + manifest.version() + "，共 " + manifest.size() + " 个素材)\n" +
                    "§7- 已发送清单；客户端将按需下载并验证，具体完成情况见客户端日志\n" +
                    "§6【创作者自由扩展】:\n" +
                    "§f资源分发不等于已经绑定显示。物品贴图请在外部编辑器导入 PNG / JPEG、绑定对象卡并生成到手上；其他模型仍以编辑器的接入说明为准。"
            ), true);
            return 1;
        } catch (Exception e) {
            source.sendFailure(Component.literal("§c[Reality] 测试素材生成失败: " + e.getMessage()));
            return 0;
        }
    }

    private static int executeTestPlaced(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("§c[Reality] 该命令只能由游戏内玩家执行"));
            return 0;
        }

        RealityItemId sampleId = RealityItemId.of("reality", "corrupted_sample");
        if (NeoForgeRealityItemService.getInstance().getRegistry().find(sampleId).isEmpty()) {
            sampleId = RealityItemId.of("reality", "blood_chalice");
        }

        ItemStack stack = NeoForgeRealityItemService.getInstance().createItemStack(sampleId, 1);
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }

        player.sendSystemMessage(Component.literal(
                "§a§l[Reality 双向放置身份保留测试]\n" +
                "§e✓ 已将测试异化物品【" + sampleId.asString() + "】放入你的背包！\n" +
                "§6【两态闭环验证步骤】:\n" +
                "§b1. 放置到世界: §f右键地面放置，该方块在世界中保留 Reality 身份并自动获得多阶拟态规则！\n" +
                "§b2. 理智视觉测试: §f/reality variable set @s reality:san 20 (方块外观自动切换！)\n" +
                "§b3. 敲碎挖掘还原: §f切换到生存模式手持工具挖掉它，掉落物被精准还原为【" + sampleId.asString() + "】，绝不退化为普通原石！"
        ));
        return 1;
    }
}
