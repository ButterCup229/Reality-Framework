package com.reality.neoforge.mixin.client;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;
/** Only the render-thread secondary view owns this temporary binding. */
@Mixin(Minecraft.class)
public interface PeekRenderTargetAccess {
    @Mutable @Accessor("mainRenderTarget") void reality$mainTarget(RenderTarget target);
}
