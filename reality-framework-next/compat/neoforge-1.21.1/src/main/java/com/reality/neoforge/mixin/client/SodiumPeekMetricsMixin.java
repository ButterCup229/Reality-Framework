package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.neoforge.compat.sodium.SodiumPeekWorkMetric;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Measures the actual worker invocation, including exception/cancellation exits. */
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderMeshingTask",remap=false)
public abstract class SodiumPeekMetricsMixin {
    @Coerce
    @WrapMethod(method="execute(Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildContext;Lnet/caffeinemc/mods/sodium/client/util/task/CancellationToken;)Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildOutput;")
    private Object reality$measure(@Coerce Object context,@Coerce Object cancellation,Operation<Object> original) {
        try(var metric=SodiumPeekWorkMetric.begin(this)){return original.call(context,cancellation);}
    }
}
