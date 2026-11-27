package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.neoforge.event.BlockBreakTransactions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
public abstract class BlockBreakSettlementMixin {
    @Shadow @Final protected ServerPlayer player;
    @WrapMethod(method="destroyBlock")
    private boolean reality$settleBreak(BlockPos position,Operation<Boolean> original){
        return com.reality.neoforge.creator.building.BuildingPlacement.destroyNative(player,position,
                ()->BlockBreakTransactions.destroy(player,position,()->original.call(position)));
    }
    @Inject(method="removeBlock",at=@At("RETURN"),remap=false)
    private void reality$removed(BlockPos position,BlockState state,boolean harvest,CallbackInfoReturnable<Boolean> result){
        BlockBreakTransactions.removed(position,result.getReturnValue());
    }
}
