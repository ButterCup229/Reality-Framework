package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;

/** Overlay at the exact pane depth, not a world-sized rectangle or a second model. */
final class MeshPeekRenderType extends RenderType {
    private MeshPeekRenderType(){super("unused_mesh_peek",DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,256,false,false,()->{},()->{});}
    static final RenderType PANE=create("reality_mesh_peek",DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,16384,false,false,
        CompositeState.builder().setShaderState(new ShaderStateShard(()->{
            var shader=PeekShaders.mesh;var main=Minecraft.getInstance().getMainRenderTarget();
            shader.setSampler("PeekScene",PeekRenderer.surfaceTexture());shader.safeGetUniform("Viewport").set((float)main.width,(float)main.height);return shader;
        })).setTextureState(new TextureStateShard(TextureAtlas.LOCATION_BLOCKS,false,false))
        .setCullState(NO_CULL).setTransparencyState(TRANSLUCENT_TRANSPARENCY).setLayeringState(POLYGON_OFFSET_LAYERING)
        .setWriteMaskState(COLOR_WRITE).createCompositeState(false));
}
