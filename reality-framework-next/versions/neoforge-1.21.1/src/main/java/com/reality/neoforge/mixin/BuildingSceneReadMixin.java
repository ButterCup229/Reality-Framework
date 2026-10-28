package com.reality.neoforge.mixin;
import com.reality.neoforge.creator.building.BuildingSceneService;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
public abstract class BuildingSceneReadMixin {
    @Inject(method="getBlockState",at=@At("RETURN"),cancellable=true)
    private void reality$building(BlockPos pos,CallbackInfoReturnable<BlockState> cir){var level=(Level)(Object)this;var state=com.reality.neoforge.creator.building.BuildingPlacement.read(level,pos,BuildingSceneService.scoped(level,pos,cir.getReturnValue()));if(state!=cir.getReturnValue())cir.setReturnValue(state);}
}
