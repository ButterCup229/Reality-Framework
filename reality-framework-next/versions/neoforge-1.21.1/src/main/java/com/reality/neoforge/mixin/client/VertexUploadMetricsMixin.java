package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.reality.neoforge.client.refresh.NativeRenderMetrics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.nio.ByteBuffer;

/** Measures actual buffer submissions, including index-only re-sorts, without reading buffer contents. */
@Mixin(VertexBuffer.class)
public abstract class VertexUploadMetricsMixin {
    @WrapOperation(method = {"uploadVertexBuffer", "uploadIndexBuffer"},
            at = @At(value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;glBufferData(ILjava/nio/ByteBuffer;I)V"))
    private void reality$measureUpload(int target, ByteBuffer data, int usage, Operation<Void> original) {
        int bytes = data.remaining();
        long start = System.nanoTime();
        boolean success = false;
        try {
            original.call(target, data, usage);
            success = true;
        } finally {
            NativeRenderMetrics.TOTALS.uploaded(bytes, System.nanoTime() - start, success);
        }
    }
}
