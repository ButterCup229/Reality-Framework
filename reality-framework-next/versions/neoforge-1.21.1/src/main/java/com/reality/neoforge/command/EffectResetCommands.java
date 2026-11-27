package com.reality.neoforge.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.holder.PlayerEffectReset;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import java.util.Collection;
import java.util.List;

/** Registered under the existing creator/OP permission gate; selectors target online players. */
final class EffectResetCommands {
    static LiteralArgumentBuilder<CommandSourceStack> tree(){
        var root=Commands.literal("effects");
        for(boolean reset:List.of(false,true))root.then(Commands.literal(reset?"reset":"clear")
                .executes(c->run(c.getSource(),List.of(c.getSource().getPlayerOrException()),reset))
                .then(Commands.argument("players",EntityArgument.players())
                        .executes(c->run(c.getSource(),EntityArgument.getPlayers(c,"players"),reset))));
        return root;
    }
    private static int run(CommandSourceStack source,Collection<ServerPlayer> players,boolean reset){
        int completed=0;
        for(var player:players)try{
            PlayerEffectReset.apply(player,reset);completed++;
        }catch(Exception error){
            RealityMod.LOGGER.warn("Effect cleanup failed or partially applied for {}",player.getUUID(),error);
            source.sendFailure(Component.literal("[Reality] "+player.getGameProfile().getName()+"："+error.getMessage()+"。可能已有部分修改生效，请勿当作整组回滚。"));
        }
        int count=completed;
        if(count>0)source.sendSuccess(()->Component.literal("[Reality] 已处理 "+count+" 名玩家："+(reset?"清除 Buff、限时修改，恢复属性默认基础值及满血／饱食":"清除 Buff 与限时修改，保留永久基础值")+"。运行中的规则仍可再次施加效果。"),true);
        return count;
    }
    private EffectResetCommands(){}
}
