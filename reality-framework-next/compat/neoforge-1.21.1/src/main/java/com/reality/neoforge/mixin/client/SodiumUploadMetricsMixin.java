package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.reality.common.diagnostics.PipelineMetrics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import java.util.Collection;

/** Actual filtered main-world upload call. CPU submission time, NOT GPU completion time. */
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager",remap=false)
public abstract class SodiumUploadMetricsMixin {
    @WrapOperation(method="processChunkBuildResults",at=@At(value="INVOKE",target="Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegionManager;uploadResults(Lnet/caffeinemc/mods/sodium/client/gl/device/CommandList;Ljava/util/Collection;)V"))
    private void reality$upload(@Coerce Object region,@Coerce Object commands,Collection<?> results,Operation<Void> original){
        if(results.isEmpty()){original.call(region,commands,results);return;}
        long bytes=com.reality.neoforge.compat.sodium.SodiumMainWorld.resultBytes(results);
        try(var metric=PipelineMetrics.begin(PipelineMetrics.Stage.SODIUM_UPLOAD).units(results.size()).bytes(bytes)){
            original.call(region,commands,results);
        }
    }
}
