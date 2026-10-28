package com.reality.neoforge.client.render.item;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.reality.neoforge.client.peek.PeekRenderer;
import com.reality.neoforge.client.peek.PeekShaders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/** Uses the model's alpha silhouette, but samples the alternate scene in screen coordinates. */
final class TimepiecePeekRenderType extends RenderType {
    private TimepiecePeekRenderType() {
        super("unused_timepiece_constructor", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                256, false, false, () -> {}, () -> {});
    }
    static final RenderType MIRROR = create("reality_timepiece_peek", DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS, 1536, false, false, CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> {
                        var shader = PeekShaders.timepiece;
                        var main = Minecraft.getInstance().getMainRenderTarget();
                        shader.setSampler("PeekScene", PeekRenderer.timepieceTexture());
                        shader.safeGetUniform("Viewport").set((float)main.width, (float)main.height);
                        return shader;
                    }))
                    .setTextureState(new TextureStateShard(ResourceLocation.fromNamespaceAndPath("reality", "textures/item/timepiece.png"), false, false))
                    .setCullState(NO_CULL).setTransparencyState(NO_TRANSPARENCY)
                    .setWriteMaskState(COLOR_DEPTH_WRITE).createCompositeState(false));
}
