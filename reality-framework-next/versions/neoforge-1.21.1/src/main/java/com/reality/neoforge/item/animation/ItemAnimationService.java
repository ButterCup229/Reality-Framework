package com.reality.neoforge.item.animation;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import software.bernie.geckolib.animatable.GeoItem;
import java.util.Set;

/** Server-side bridge for Reality effects. Caller resolves permissions and the target player. */
public final class ItemAnimationService {
    public static final Set<String> CLIPS = Set.of("open", "close", "activate", "stop");
    private ItemAnimationService() {}

    public static void play(ServerPlayer player, InteractionHand hand, String clip) {
        if (!player.server.isSameThread()) throw new IllegalStateException("物品动画必须从服务器线程调用");
        if (!CLIPS.contains(clip)) throw new IllegalArgumentException("不支持的动画：" + clip);
        var stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof TimepieceItem item))
            throw new IllegalArgumentException("指定手中没有已接入动画的时间装置");
        if (stack.getCount() != 1) throw new IllegalArgumentException("动画物品必须是单个实例");
        long id = GeoItem.getOrAssignId(stack, player.serverLevel());
        if (clip.equals("open")) TimepieceItem.setOpen(stack, true);
        if (clip.equals("close")) TimepieceItem.setOpen(stack, false);
        // Publish item ID and persistent resting pose before the transient animation event.
        player.inventoryMenu.broadcastChanges();
        item.stopTriggeredAnim(player, id, TimepieceItem.CONTROLLER, null);
        if (!clip.equals("stop")) item.triggerAnim(player, id, TimepieceItem.CONTROLLER, clip);
    }
}
