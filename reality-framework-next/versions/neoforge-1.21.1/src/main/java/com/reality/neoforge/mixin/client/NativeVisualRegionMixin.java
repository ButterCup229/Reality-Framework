package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.reality.neoforge.client.render.block.*;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(RenderChunkRegion.class)
public abstract class NativeVisualRegionMixin implements NativeVisualRegion {
    @Unique private final NativeVisualShapes.Cache reality$shapes=new NativeVisualShapes.Cache();
    @Shadow public abstract BlockState getBlockState(BlockPos pos);
    @ModifyReturnValue(method="getBlockState",at=@At("RETURN"))
    private BlockState reality$visualState(BlockState actual,BlockPos pos){return NativeVisualShapes.resolve(NativeBlockVisuals.resolve(actual,pos),pos,(net.minecraft.world.level.BlockGetter)(Object)this,reality$shapes);}
    @ModifyReturnValue(method="getFluidState",at=@At("RETURN"))
    private FluidState reality$visualFluid(FluidState actual,BlockPos pos){return getBlockState(pos).getFluidState();}
}
