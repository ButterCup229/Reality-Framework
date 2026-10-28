package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.reality.neoforge.client.render.block.NativeBlockVisuals;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.LightEngine;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

/** The integrated server shares this class, so client registration alone is NOT an isolation guard. */
@Mixin(LightEngine.class)
public abstract class NativeVisualLightEngineMixin {
    @Shadow @Final protected LightChunkGetter chunkSource;
    @ModifyReturnValue(method="getState",at=@At("RETURN"))
    private BlockState reality$observerLightState(BlockState actual,BlockPos pos){
        return chunkSource instanceof ClientChunkCache?NativeBlockVisuals.resolve(actual,pos):actual;
    }
}
