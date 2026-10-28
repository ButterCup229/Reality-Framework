package com.reality.neoforge.item.animation;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** An explicit admin test/command-function bridge, never an automatic item use action. */
public final class ItemAnimationCommands {
    public static void register(RegisterCommandsEvent event) {
        var root = Commands.literal("realityanimation").requires(s -> s.hasPermission(2));
        var target = Commands.argument("player", EntityArgument.player());
        for (InteractionHand hand : InteractionHand.values()) {
            target.then(Commands.literal(hand == InteractionHand.OFF_HAND ? "offhand" : "mainhand")
                    .then(Commands.argument("clip", StringArgumentType.word())
                            .suggests((context, builder) -> SharedSuggestionProvider.suggest(ItemAnimationService.CLIPS, builder))
                            .executes(context -> {
                                var player = EntityArgument.getPlayer(context, "player");
                                String clip = StringArgumentType.getString(context, "clip");
                                try { ItemAnimationService.play(player, hand, clip); }
                                catch (IllegalArgumentException e) {
                                    context.getSource().sendFailure(Component.literal(e.getMessage()));
                                    return 0;
                                }
                                context.getSource().sendSuccess(() -> Component.literal("已播放物品动画：" + clip), false);
                                return 1;
                            })));
        }
        event.getDispatcher().register(root.then(target));
    }
}
