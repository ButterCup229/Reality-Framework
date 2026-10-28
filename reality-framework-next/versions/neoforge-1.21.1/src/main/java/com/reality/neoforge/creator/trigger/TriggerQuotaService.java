package com.reality.neoforge.creator.trigger;

import com.reality.common.creator.trigger.TriggerQuotaStore;
import com.reality.common.creator.trigger.TriggerQuotaTarget;

import com.reality.core.creator.trigger.CanvasTriggerQuota;
import com.reality.neoforge.RealityMod;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.nio.file.Path;
import java.util.*;

@EventBusSubscriber(modid="reality")
public final class TriggerQuotaService {
    private static MinecraftServer server;private static TriggerQuotaStore store;private static boolean warned;
    public static void start(MinecraftServer current,Path data){stop();server=current;try{store=new TriggerQuotaStore(data);}catch(Exception e){RealityMod.LOGGER.error("Trigger counts unavailable; original records preserved",e);}}
    public static void stop(){flush();server=null;store=null;warned=false;}
    private static void flush(){if(store!=null)try{store.flush();warned=false;}catch(Exception e){if(!warned)RealityMod.LOGGER.error("Trigger counts could not be saved; retaining in memory for retry",e);warned=true;}}
    public static TriggerQuotaTarget.Account account(MinecraftServer current,CanvasTriggerQuota quota,UUID player){if(current!=server||store==null||!current.isSameThread())throw new IllegalStateException("触发次数尚未就绪");return store.account(quota,player);}
    public static OptionalDouble read(MinecraftServer current,String key,UUID player){if(current==null||current!=server||store==null||!current.isSameThread())return OptionalDouble.empty();return OptionalDouble.of(account(current,CanvasTriggerQuota.parse(key),player).remaining());}
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e){if(e.getEntity() instanceof ServerPlayer p&&p.getServer()==server&&store!=null)store.login(p.getUUID());}
    @SubscribeEvent public static void tick(ServerTickEvent.Post e){if(e.getServer()==server)flush();}
    private TriggerQuotaService(){}
}
