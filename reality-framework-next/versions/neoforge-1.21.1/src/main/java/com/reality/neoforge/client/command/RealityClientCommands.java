package com.reality.neoforge.client.command;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import com.reality.neoforge.client.ui.player.RealityPlayerScreen;

/** Old creator aliases lead to the unified entry. /reality rules belongs to the server. */
public final class RealityClientCommands {
    public static void register(RegisterClientCommandsEvent event) {
        var root=Commands.literal("reality");
        root.then(Commands.literal("cache").executes(ctx->{Minecraft.getInstance().setScreen(new com.reality.neoforge.client.buildingcache.BuildingCacheScreen(null));return 1;}).then(Commands.literal("clean").executes(ctx->{com.reality.neoforge.client.buildingcache.ClientBuildingCache.clean();return 1;})));
        for(String name:new String[]{"player","editor","studio","object","rule"})
            root.then(Commands.literal(name).executes(ctx->open()));
        root.then(Commands.literal("item").then(Commands.literal("editor").executes(ctx->open()))
                .then(Commands.literal("create").executes(ctx->open())));
        event.getDispatcher().register(root);
    }
    private static int open(){Minecraft.getInstance().tell(()->Minecraft.getInstance().setScreen(new RealityPlayerScreen()));return 1;}
}
