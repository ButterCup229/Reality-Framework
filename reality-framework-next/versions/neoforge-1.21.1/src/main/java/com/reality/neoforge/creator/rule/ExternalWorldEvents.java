package com.reality.neoforge.creator.rule;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import java.util.*;

/** Observe native lifecycle transitions. Reopening the editor or reloading its
 * services is not a world load and cannot apply settings as a side effect. */
@EventBusSubscriber(modid="reality")
public final class ExternalWorldEvents {
    private static MinecraftServer server;private static String session;private static long serial;
    private static final Set<ServerLevel> loaded=Collections.newSetFromMap(new IdentityHashMap<>());
    private static int weather;
    @SubscribeEvent public static void started(net.neoforged.neoforge.event.server.ServerStartedEvent event){
        server=event.getServer();session=UUID.randomUUID().toString();serial=0;loaded.clear();weather=weather(server.overworld());
        for(var level:server.getAllLevels())loaded(level);
    }
    @SubscribeEvent public static void loaded(net.neoforged.neoforge.event.level.LevelEvent.Load event){if(event.getLevel() instanceof ServerLevel level&&level.getServer()==server)loaded(level);}
    private static void loaded(ServerLevel level){if(loaded.add(level))ExternalRuleService.worldEvent("world_load",level.dimension().location().toString(),session+":load:"+(++serial));}
    @SubscribeEvent public static void unloaded(net.neoforged.neoforge.event.level.LevelEvent.Unload event){if(event.getLevel() instanceof ServerLevel level)loaded.remove(level);}
    @SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event){
        if(event.getServer()!=server||server.overworld()==null)return;int next=weather(server.overworld());if(next==weather)return;weather=next;
        ExternalRuleService.worldEvent("weather_change",server.overworld().dimension().location().toString(),session+":weather:"+(++serial));
    }
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event){if(server==event.getServer()){server=null;session=null;loaded.clear();}}
    private static int weather(ServerLevel level){return level.getLevelData().isThundering()?2:level.getLevelData().isRaining()?1:0;}
    private ExternalWorldEvents(){}
}
