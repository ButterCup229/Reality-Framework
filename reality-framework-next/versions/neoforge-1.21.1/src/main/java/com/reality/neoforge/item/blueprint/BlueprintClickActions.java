package com.reality.neoforge.item.blueprint;
import com.reality.core.event.EventType;
import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.HitResult;
import java.util.*;

/** Input hints from clients are never trusted as capabilities, targets or sneak state. */
@net.neoforged.fml.common.EventBusSubscriber(modid="reality")
public final class BlueprintClickActions {
    private static final Map<ServerPlayer,Long> LAST_AIR=new WeakHashMap<>();
    private static final Map<ServerPlayer,Long> SNEAK_SEQUENCE=new WeakHashMap<>();
    /** Server-thread marker: a Shift ability consumes this click instead of an ordinary interaction. */
    public static long sneakSequence(ServerPlayer player){return SNEAK_SEQUENCE.getOrDefault(player,0L);}
    private BlueprintClickActions(){}
    @net.neoforged.bus.api.SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    public static void entityUse(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract event){if(interceptEntity(event,event.getTarget())){event.setCancellationResult(net.minecraft.world.InteractionResult.sidedSuccess(event.getLevel().isClientSide()));event.setCanceled(true);}}
    @net.neoforged.bus.api.SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    public static void entityUseAt(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteractSpecific event){if(interceptEntity(event,event.getTarget())){event.setCancellationResult(net.minecraft.world.InteractionResult.sidedSuccess(event.getLevel().isClientSide()));event.setCanceled(true);}}
    private static boolean interceptEntity(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent event,net.minecraft.world.entity.Entity target){
        var player=event.getEntity();if(!player.isShiftKeyDown()||!PlayerActions.canInteract(player,target))return false;
        var stack=player.getItemInHand(event.getHand());var definition=BlueprintItem.definition(stack,player.level()).orElse(null);if(definition==null)return false;
        if(!BlueprintStacks.prepareRuntime(stack,definition,player.level(),player))return false;
        return sneakUse(player,stack,event.getHand(),definition.resolve(new BlueprintContext(stack,player.level(),player)));
    }
    public static boolean airAttack(ServerPlayer player,boolean sneaking){
        if(!player.isAlive()||player.isSpectator()||player.isUsingItem()||player.isShiftKeyDown()!=sneaking)return false;
        long now=player.level().getGameTime();if(now-LAST_AIR.getOrDefault(player,Long.MIN_VALUE/2)<2)return false;
        LAST_AIR.put(player,now);
        var stack=player.getMainHandItem();var definition=BlueprintItem.definition(stack,player.level()).orElse(null);
        if(definition==null||!PlayerActions.canUse(player,stack)||!BlueprintStacks.prepareRuntime(stack,definition,player.level(),player))return false;
        String action=sneaking?"sneak_attack_air":"attack_air";
        if(!definition.resolve(new BlueprintContext(stack,player.level(),player)).capabilities().actions().contains(action))return false;
        if(player.pick(player.blockInteractionRange(),0,false).getType()!=HitResult.Type.MISS)return false;
        var start=player.getEyePosition();double reach=player.entityInteractionRange();var end=start.add(player.getLookAngle().scale(reach));
        if(ProjectileUtil.getEntityHitResult(player,start,end,player.getBoundingBox().expandTowards(end.subtract(start)).inflate(1),e->!e.isSpectator()&&e.isPickable(),reach*reach)!=null)return false;
        BlueprintFunctionRuntime.event(player.level(),player,stack,sneaking?EventType.ON_SNEAK_ATTACK_AIR:EventType.ON_ATTACK_AIR,"air-click:"+player.getUUID()+":"+now);
        return true;
    }
    static boolean sneakUse(net.minecraft.world.entity.player.Player player,net.minecraft.world.item.ItemStack stack,InteractionHand hand,com.reality.core.creator.content.ItemBlueprint.Resolved resolved){
        if(!player.isShiftKeyDown()||player.isSpectator()||!resolved.capabilities().actions().contains("sneak_use")||!PlayerActions.canUse(player,stack))return false;
        if(player instanceof ServerPlayer actor){SNEAK_SEQUENCE.put(actor,sneakSequence(actor)+1);BlueprintFunctionRuntime.event(player.level(),actor,stack,EventType.ON_SNEAK_USE,"sneak-use:"+actor.getUUID()+":"+hand+":"+player.level().getGameTime());}
        return true;
    }
}
