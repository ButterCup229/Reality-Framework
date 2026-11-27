package com.reality.neoforge.mixin;
import com.reality.neoforge.creator.building.BuildingPlacement;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(ServerLevel.class)
public abstract class BuildingPlacementServerMixin {
    @Inject(method="onBlockStateChange",at=@At("RETURN"))
    private void reality$placedWindow(net.minecraft.core.BlockPos pos,net.minecraft.world.level.block.state.BlockState before,net.minecraft.world.level.block.state.BlockState after,CallbackInfo ci){
        com.reality.neoforge.peek.NativePeekWindows.changed((ServerLevel)(Object)this,pos,before,after);
    }
    @Inject(method="addFreshEntity",at=@At("HEAD"),cancellable=true)
    private void reality$deferEntity(net.minecraft.world.entity.Entity entity,org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> result){
        if(BuildingPlacement.deferEntity((ServerLevel)(Object)this,entity))result.setReturnValue(true);
    }
    @Inject(method={"blockUpdated","updateNeighborsAt","updateNeighborsAtExceptFromFacing","neighborChanged(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;Lnet/minecraft/core/BlockPos;)V",
            "neighborChanged(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;Lnet/minecraft/core/BlockPos;Z)V",
            "gameEvent","levelEvent"},at=@At("HEAD"),cancellable=true)
    private void reality$noLiveSideEffects(CallbackInfo ci){
        if(BuildingPlacement.active((ServerLevel)(Object)this))ci.cancel();
    }
}
