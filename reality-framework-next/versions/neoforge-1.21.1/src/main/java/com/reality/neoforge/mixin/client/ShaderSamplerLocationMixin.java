package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.reality.neoforge.client.refresh.SamplerLocationTable;
import com.reality.neoforge.client.refresh.SamplerLocationDiagnostics;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Opt-in native candidate. Subclass renderers retain their original GL lookup. */
@Mixin(ShaderInstance.class)
public abstract class ShaderSamplerLocationMixin {
    @Shadow @Final private List<String> samplerNames;
    @Shadow @Final private List<Integer> samplerLocations;
    @Shadow @Final private int programId;
    @Unique private SamplerLocationTable reality$samplers;

    // ProgramManager.linkShader calls attachToProgram before relinking, even with the same ID.
    @Inject(method = {"attachToProgram", "close", "updateLocations"}, at = @At("HEAD"))
    private void reality$invalidateSamplerTable(CallbackInfo ci) {
        if (reality$samplers != null) reality$samplers.invalidate();
    }

    @Inject(method = "updateLocations", at = @At("TAIL"))
    private void reality$captureSamplerTable(CallbackInfo ci) {
        if (((Object) this).getClass() != ShaderInstance.class) return;
        if (reality$samplers == null) reality$samplers = new SamplerLocationTable();
        reality$samplers.capture(programId, samplerNames, samplerLocations);
        SamplerLocationDiagnostics.table();
    }

    @WrapOperation(method = "apply", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/shaders/Uniform;glGetUniformLocation(ILjava/lang/CharSequence;)I"))
    private int reality$reuseSamplerLocation(int program, CharSequence name, Operation<Integer> original,
            @Local(ordinal = 1) int samplerIndex) {
        if (((Object) this).getClass() == ShaderInstance.class && reality$samplers != null && name instanceof String text) {
            int location = reality$samplers.lookup(program, text, samplerIndex, samplerNames, samplerLocations);
            if (location != SamplerLocationTable.MISS) {
                SamplerLocationDiagnostics.hit();
                if (SamplerLocationDiagnostics.VERIFY) SamplerLocationDiagnostics.verify(location, original.call(program, name));
                return location;
            }
        }
        SamplerLocationDiagnostics.miss();
        return original.call(program, name);
    }
}
