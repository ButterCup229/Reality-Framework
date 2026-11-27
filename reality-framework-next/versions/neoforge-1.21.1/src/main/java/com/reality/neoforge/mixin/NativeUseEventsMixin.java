package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.reality.core.event.EventType;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.item.blueprint.BlueprintItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

/** Observe accepted native actions after protection/cooldown checks. No client click polling. */
@Mixin(ServerPlayerGameMode.class)
public abstract class NativeUseEventsMixin {
    @Unique private Boolean reality$blockAllowed;
    @Unique private static long reality$inputSerial;
    @WrapOperation(method="useItem",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemStack;use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResultHolder;"))
    private InteractionResultHolder<ItemStack> reality$used(ItemStack stack,Level level,Player user,InteractionHand hand,Operation<InteractionResultHolder<ItemStack>> original){
        boolean authored=stack.getItem() instanceof BlueprintItem;
        var result=original.call(stack,level,user,hand);
        if(!authored&&!level.isClientSide()&&user instanceof ServerPlayer player&&result.getResult().consumesAction()){
            String key="native-use:"+player.getStringUUID()+":"+(++reality$inputSerial);
            var types=player.isUsingItem()?java.util.List.of(EventType.ON_USE_AIR):java.util.List.of(EventType.ON_USE_AIR,EventType.ON_USE_COMPLETE);
            if(!com.reality.neoforge.item.blueprint.BlueprintItemOverrides.reference(stack).isEmpty())
                com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.events(level,player,stack,types,key);
            else for(var type:types)ExternalRuleService.nativePlayerEvent(type,player,key);
        }return result;
    }
    @WrapMethod(method="useItemOn")
    private InteractionResult reality$usedOn(ServerPlayer player,Level level,ItemStack stack,InteractionHand hand,BlockHitResult hit,Operation<InteractionResult> original){
        var previous=reality$blockAllowed;reality$blockAllowed=null;
        long shiftBefore=com.reality.neoforge.item.blueprint.BlueprintClickActions.sneakSequence(player);
        try{
            var result=original.call(player,level,stack,hand,hit);
            if(Boolean.TRUE.equals(reality$blockAllowed)&&!player.isSpectator()&&result.consumesAction()
                    &&shiftBefore==com.reality.neoforge.item.blueprint.BlueprintClickActions.sneakSequence(player))
                com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.blockInteraction(level,player,stack,hit.getBlockPos(),"native-block:"+player.getStringUUID()+":"+(++reality$inputSerial));
            return result;
        }finally{reality$blockAllowed=previous;}
    }
    @WrapOperation(method="useItemOn",at=@At(value="INVOKE",target="Lnet/neoforged/neoforge/common/CommonHooks;onRightClickBlock(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/neoforged/neoforge/event/entity/player/PlayerInteractEvent$RightClickBlock;",remap=false))
    private PlayerInteractEvent.RightClickBlock reality$blockVote(Player player,InteractionHand hand,BlockPos position,BlockHitResult hit,Operation<PlayerInteractEvent.RightClickBlock> original){
        var event=original.call(player,hand,position,hit);reality$blockAllowed=!event.isCanceled();return event;
    }
}
