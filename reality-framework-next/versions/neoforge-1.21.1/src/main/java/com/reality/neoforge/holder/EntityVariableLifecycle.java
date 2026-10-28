package com.reality.neoforge.holder;

import com.reality.neoforge.RealityMod;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Entity NBT is authoritative. The tick adapter only settles due temporary states. */
@EventBusSubscriber(modid=RealityMod.MOD_ID)
public final class EntityVariableLifecycle {
    private static long nextWarning;
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event){nextWarning=0;}
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void tick(EntityTickEvent.Pre event){
        var entity=event.getEntity();if(entity.level().isClientSide())return;
        var mod=RealityMod.getInstance();if(mod==null||mod.getHolderBridge()==null)return;
        try{mod.getHolderBridge().tickEntityStatuses(entity);}
        catch(RuntimeException error){long now=entity.level().getGameTime();if(now>=nextWarning){nextWarning=now+100;RealityMod.LOGGER.warn("实体 {} 数值状态未清算；原数据保留",entity.getUUID(),error);}}
    }
    private EntityVariableLifecycle(){}
}
