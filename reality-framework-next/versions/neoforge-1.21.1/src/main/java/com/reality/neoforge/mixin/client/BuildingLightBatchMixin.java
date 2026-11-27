package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.reality.neoforge.client.render.block.BuildingLightBatch;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keep explicit native light commits intact; coalesce only the render-loop call. */
@Mixin(LevelRenderer.class)
public abstract class BuildingLightBatchMixin {
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;runLightUpdates()I"))
    private int reality$batchBuildingLight(LevelLightEngine engine, Operation<Integer> original) {
        return BuildingLightBatch.defer(engine) ? 0 : original.call(engine);
    }
}
