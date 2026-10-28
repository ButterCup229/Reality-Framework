package com.reality.neoforge.item.blueprint;
import com.reality.core.event.EventType;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;

@EventBusSubscriber(modid="reality")
public final class BlueprintFunctionEvents {
    private static boolean ready(net.minecraft.world.entity.player.Player player){
        var stack=player.getMainHandItem();return BlueprintItem.definition(stack,player.level()).map(d->BlueprintStacks.prepareRuntime(stack,d,player.level(),player)).orElse(true);
    }
    @SubscribeEvent public static void attack(net.neoforged.neoforge.event.entity.player.AttackEntityEvent event){if(!ready(event.getEntity()))event.setCanceled(true);}
    @SubscribeEvent public static void breakBlock(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent event){if(!ready(event.getPlayer()))event.setCanceled(true);}
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void damage(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent event){
        if(event.getEntity().level().isClientSide()||event.isCanceled()||!(event.getSource().getEntity() instanceof ServerPlayer player)||event.getSource().getDirectEntity()!=player)return;
        var stack=player.getMainHandItem();if(!(stack.getItem() instanceof BlueprintItem))return;
        var selected=BlueprintItem.definition(stack,player.level()).map(d->d.resolve(new BlueprintContext(stack,player.level(),player,d.references()))).orElse(null);
        if(selected!=null)BlueprintFunctionRuntime.captureAttack(stack,player.level(),event.getEntity(),selected.capabilities().durability());
    }
    /** Called after CommonHooks has finished all cancellation listeners and world insertion. */
    public static void dropped(net.minecraft.world.entity.player.Player actor,net.minecraft.world.entity.item.ItemEntity entity){
        if(!(actor instanceof ServerPlayer player)||entity==null)return;
        Runnable committed=()->{
            try{if(!entity.isRemoved()&&player.serverLevel().getEntity(entity.getUUID())==entity)
                BlueprintFunctionRuntime.events(player.level(),player,entity.getItem(),java.util.List.of(EventType.ON_DROP),"drop:"+entity.getStringUUID(),entity);
            }catch(RuntimeException failure){com.reality.neoforge.RealityMod.LOGGER.error("物品已丢出，完成事件失败；保留真实掉落且不重放",failure);}
        };
        if(!BlueprintContainers.afterClickCommit(committed))committed.run();
    }
}
