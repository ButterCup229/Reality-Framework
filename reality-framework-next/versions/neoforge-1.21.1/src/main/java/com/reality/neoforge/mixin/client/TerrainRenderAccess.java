package com.reality.neoforge.mixin.client;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelRenderer.class)
public interface TerrainRenderAccess {
    @Accessor("sectionRenderDispatcher") SectionRenderDispatcher reality$dispatcher();
    @Accessor("cullingFrustum") net.minecraft.client.renderer.culling.Frustum reality$frustum();
}
