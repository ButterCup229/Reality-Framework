package com.reality.neoforge.item.tool;

import com.reality.common.editor.variable.VariableEditorService;
import com.reality.neoforge.client.ui.editor.CreatorToolScreens;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.loading.FMLEnvironment;

import java.util.List;

/**
 * Creator Tool item for in-game interactive reality editing.
 * - Right-clicking a block opens the target-specific configuration editor screen.
 * - Right-clicking an entity opens the entity disguise & visual configuration editor screen.
 * - Right-clicking in air opens the global rules and variables editor.
 */
public class CreatorToolItem extends Item {

    public CreatorToolItem(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true; // Glowing foil effect
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        tooltipComponents.add(Component.literal("§6§l[Reality 创作者权杖]"));
        tooltipComponents.add(Component.literal("§7- §e右键方块/箱子§7: 在外部编辑器创建绑定实物的对象卡"));
        tooltipComponents.add(Component.literal("§7- 主手拿实物，按实物绑定键（默认 F8）；可在控制设置中改键"));
        tooltipComponents.add(Component.literal("§7- §a右键生物实体§7: 呼出实体异化与伪装配置面板"));
        tooltipComponents.add(Component.literal("§7- §dShift+右键空气§7: 呼出【Reality 对象工坊】"));
        tooltipComponents.add(Component.literal("§7- §b右键空气§7: 呼出全局规则与变量编辑器"));
        tooltipComponents.add(Component.literal("§8权限需求: 管理员 (OP)"));
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!player.hasPermissions(VariableEditorService.CREATOR_PERMISSION_LEVEL)) {
            if (player.level().isClientSide()) {
                player.sendSystemMessage(Component.literal("§c[Reality] 仅限创作者/管理员使用 Reality 编辑工具"));
            }
            return InteractionResult.FAIL;
        }

        if (player.level().isClientSide() && FMLEnvironment.dist.isClient()) {
            CreatorToolScreens.entity(target);
        }

        return InteractionResult.sidedSuccess(player.level().isClientSide());
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack,UseOnContext context){return useOn(context);}

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }

        if (!player.hasPermissions(VariableEditorService.CREATOR_PERMISSION_LEVEL)) {
            if (context.getLevel().isClientSide()) {
                player.sendSystemMessage(Component.literal("§c[Reality] 仅限创作者/管理员使用 Reality 编辑工具"));
            }
            return InteractionResult.FAIL;
        }

        if (context.getLevel().isClientSide() && FMLEnvironment.dist.isClient()) {
            com.reality.neoforge.client.editor.ExternalEditorClient.openNative("block");
        }

        return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!player.hasPermissions(VariableEditorService.CREATOR_PERMISSION_LEVEL)) {
            if (level.isClientSide()) {
                player.sendSystemMessage(Component.literal("§c[Reality] 仅限创作者/管理员使用 Reality 编辑工具"));
            }
            return InteractionResultHolder.fail(stack);
        }

        if (level.isClientSide() && FMLEnvironment.dist.isClient()) {
            if (player.isCrouching()) {
                CreatorToolScreens.studio();
            } else {
                CreatorToolScreens.global();
            }
        }

        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

}
