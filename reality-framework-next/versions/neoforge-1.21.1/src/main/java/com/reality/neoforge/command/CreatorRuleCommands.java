package com.reality.neoforge.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import net.minecraft.commands.*;
import net.minecraft.network.chat.Component;

/** Explicit set operations are safe to repeat; names or UUIDs work, ambiguous names are rejected. */
public final class CreatorRuleCommands {
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher){
        var rules=Commands.literal("rules");
        rules.then(Commands.literal("list").executes(ctx->{
            try{var status=CreatorWorkbenchService.ruleStatus(ctx.getSource().getServer());var entries=status.getAsJsonArray("rules");
                ctx.getSource().sendSuccess(()->Component.literal("当前世界已生效卡片规则："+entries.size()+" 条"),false);
                for(var value:entries){var row=value.getAsJsonObject();String text=(row.get("enabled").getAsBoolean()?"[启用] ":"[停用] ")+row.get("name").getAsString()+" · "+row.get("id").getAsString();ctx.getSource().sendSuccess(()->Component.literal(text),false);}return entries.size();
            }catch(Exception e){ctx.getSource().sendFailure(Component.literal(e.getMessage()));return 0;}
        }));
        for(String action:new String[]{"enable","disable"})rules.then(Commands.literal(action).then(Commands.argument("rule",StringArgumentType.greedyString())
            .suggests((ctx,builder)->{try{for(var entry:CreatorWorkbenchService.ruleStatus(ctx.getSource().getServer()).getAsJsonArray("rules")){var row=entry.getAsJsonObject();for(String key:new String[]{"name","id"}){String value=row.get(key).getAsString();if(value.toLowerCase(java.util.Locale.ROOT).startsWith(builder.getRemainingLowerCase()))builder.suggest(value);}}}catch(Exception ignored){}return builder.buildFuture();})
            .executes(ctx->{try{String message=CreatorWorkbenchService.setRuleEnabled(ctx.getSource().getServer(),StringArgumentType.getString(ctx,"rule"),action.equals("enable"),-1);ctx.getSource().sendSuccess(()->Component.literal(message),true);return 1;}catch(Exception e){ctx.getSource().sendFailure(Component.literal(e.getMessage()));return 0;}})));
        dispatcher.register(Commands.literal("reality").requires(s->s.hasPermission(2)).then(rules));
    }
}
