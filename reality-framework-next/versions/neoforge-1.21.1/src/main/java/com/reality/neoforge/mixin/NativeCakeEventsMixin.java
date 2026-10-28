package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.core.event.EventType;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Cake and candle cake share this successful-bite path, not LivingEntityUseItemEvent.Finish. */
@Mixin(CakeBlock.class)
public abstract class NativeCakeEventsMixin {
    @Unique private static long reality$biteSerial;

    @WrapMethod(method="eat")
    private static InteractionResult reality$eat(LevelAccessor level,BlockPos pos,BlockState state,
                                                Player player,Operation<InteractionResult> original){
        if(!PlayerActions.canEatBlock(player,state))return InteractionResult.PASS;
        var result=original.call(level,pos,state,player);
        if(!level.isClientSide()&&player instanceof ServerPlayer serverPlayer&&!player.isSpectator()
                &&result.consumesAction()){
            // Dispatch after hunger and the remaining cake have changed. A same-tick second
            // bite is distinct; never report eating for a different item held by the player.
            String key="native-cake:"+player.getStringUUID()+":"+(++reality$biteSerial);
            ExternalRuleService.nativePlayerEvent(EventType.ON_USE_COMPLETE,serverPlayer,key);
            ExternalRuleService.nativePlayerEvent(EventType.ON_EAT_COMPLETE,serverPlayer,key);
        }
        return result;
    }
}
