package com.reality.neoforge.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.*;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.reality.common.creator.variables.VariableInspection;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.holder.TemporaryModifierData;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.component.CustomData;
import java.util.*;

/** Original creator-only query syntax, also used by the scoped edit tree. */
final class ValueQueryCommands {
    static LiteralArgumentBuilder<CommandSourceStack> tree(){
        return Commands.literal("value").requires(s->s.hasPermission(2))
                .executes(c->{c.getSource().sendSuccess(()->Component.literal("[Reality] /reality value player <玩家>、world、item <玩家>、entity <单个实体>、block <x y z>；后接 get [名称或ID]、set <名称或ID> <值>、add <名称或ID> <增量>、remove <名称或ID>。名称或 ID 统一用英文双引号，Tab 会自动补全；set 可给予初值，add 要求已有绑定。"),false);return 1;})
                .then(target("player",VariableDomain.PLAYER)).then(target("item",VariableDomain.ITEM))
                .then(Commands.literal("world").executes(c->show(c.getSource(),VariableDomain.WORLD,null,""))
                        .then(query(VariableDomain.WORLD).executes(c->show(c.getSource(),VariableDomain.WORLD,null,StringArgumentType.getString(c,"query")))));
    }
    private static LiteralArgumentBuilder<CommandSourceStack> target(String name,VariableDomain domain){
        return Commands.literal(name).executes(c->show(c.getSource(),domain,c.getSource().getPlayerOrException(),""))
                .then(Commands.argument("player",EntityArgument.player()).executes(c->show(c.getSource(),domain,EntityArgument.getPlayer(c,"player"),""))
                        .then(query(domain).executes(c->show(c.getSource(),domain,EntityArgument.getPlayer(c,"player"),StringArgumentType.getString(c,"query")))));
    }
    private static RequiredArgumentBuilder<CommandSourceStack,String> query(VariableDomain domain){
        return Commands.argument("query",StringArgumentType.greedyString()).suggests((context,builder)->{
            var names=new ArrayList<String>();for(var d:RealityMod.getInstance().getPlayerStateManager().getVariableRegistry().all())if(d.domain()==domain||d.domain()==VariableDomain.LEGACY){names.add(d.id().toString());names.add(d.displayName());}
            return SharedSuggestionProvider.suggest(names,builder);
        });
    }
    private static int show(CommandSourceStack source,VariableDomain domain,ServerPlayer player,String query)throws CommandSyntaxException{
        var mod=RealityMod.getInstance();Map<VariableId,Double> base=new LinkedHashMap<>(),effective=new LinkedHashMap<>();String target;
        try {
            if(domain==VariableDomain.PLAYER){
                target="玩家 "+player.getGameProfile().getName();mod.getPlayerStateManager().getPlayerStateService().get(player.getUUID()).ifPresent(state->{base.putAll(state.getAllVariables());effective.putAll(state.effectiveSnapshot());});
            }else if(domain==VariableDomain.WORLD){
                target="世界（全服共享）";var holder=mod.getHolderBridge().getHolderService().getWorldHolder();base.putAll(holder.snapshot());effective.putAll(holder.effectiveSnapshot());
            }else{
                var stack=player.getMainHandItem();if(stack.isEmpty()){source.sendFailure(Component.literal("[Reality] "+player.getGameProfile().getName()+" 的主手没有物品"));return 0;}
                target=player.getGameProfile().getName()+" 的主手物品 "+stack.getHoverName().getString();
                var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getCompound("reality:variables");
                for(String key:tag.getAllKeys())if(tag.contains(key,Tag.TAG_ANY_NUMERIC)){var id=VariableId.parse(key);double value=tag.getDouble(key);base.put(id,value);effective.put(id,TemporaryModifierData.value(stack,id,value,player.getServer().overworld().getGameTime()));}
            }
            var rows=VariableInspection.read(mod.getPlayerStateManager().getVariableRegistry().all(),domain,base,effective,query);
            source.sendSuccess(()->Component.literal("[Reality] "+target+" · "+rows.size()+" 项数值（只读）"),false);
            for(var row:rows.stream().limit(64).toList())source.sendSuccess(()->Component.literal(row.text()),false);
            if(rows.size()>64)source.sendSuccess(()->Component.literal("仅列出前 64 项，请在指令末尾填写名称或 ID 精确查询。"),false);
            return 1;
        }catch(IllegalArgumentException error){source.sendFailure(Component.literal("[Reality] "+error.getMessage()));return 0;}
    }
    private ValueQueryCommands(){}
}
