package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;

/** Owned format identity: Iris substitutes DefaultVertexFormat.BLOCK at upload as well as build. */
final class PeekVertexFormats {
    private PeekVertexFormats() {}
    static final VertexFormat BLOCK=VertexFormat.builder()
            .add("Position",VertexFormatElement.POSITION)
            .add("Color",VertexFormatElement.COLOR)
            .add("UV0",VertexFormatElement.UV0)
            .add("UV2",VertexFormatElement.UV2)
            .add("Normal",VertexFormatElement.NORMAL).padding(1).build();
}
