package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.reality.neoforge.client.refresh.NativeRenderMetrics;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import org.spongepowered.asm.mixin.Mixin;
import java.util.List;

/** Only the five-argument implementation, not its delegating overload. No result/future changes. */
@Mixin(SectionCompiler.class)
public abstract class SectionCompileMetricsMixin {
    @WrapMethod(method = "compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderChunkRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;")
    private SectionCompiler.Results reality$measureCompile(SectionPos section, RenderChunkRegion region,
            VertexSorting sorting, SectionBufferBuilderPack buffers,
            List<AddSectionGeometryEvent.AdditionalSectionRenderer> additional,
            Operation<SectionCompiler.Results> original) {
        NativeRenderMetrics.TOTALS.compilationStarted();
        long start = System.nanoTime();
        boolean success = false;
        try (var metric=com.reality.common.diagnostics.PipelineMetrics.begin(
                com.reality.common.diagnostics.PipelineMetrics.Stage.MODEL_COMPILE)) {
            var result = original.call(section, region, sorting, buffers, additional);
            success = true;
            metric.units(1);
            return result;
        } finally {
            NativeRenderMetrics.TOTALS.compilationFinished(System.nanoTime() - start, success);
        }
    }
}
