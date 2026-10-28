package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.vertex.VertexConsumer;

/** Keep vanilla bulk-quad color/AO baking; the independent scene has no Iris separate-AO pass. */
final class PeekVertexConsumer implements VertexConsumer {
    private final VertexConsumer output;
    PeekVertexConsumer(VertexConsumer output){this.output=output;}
    public VertexConsumer addVertex(float x,float y,float z){output.addVertex(x,y,z);return this;}
    public VertexConsumer setColor(int r,int g,int b,int a){output.setColor(r,g,b,a);return this;}
    public VertexConsumer setUv(float u,float v){output.setUv(u,v);return this;}
    public VertexConsumer setUv1(int u,int v){output.setUv1(u,v);return this;}
    public VertexConsumer setUv2(int u,int v){output.setUv2(u,v);return this;}
    public VertexConsumer setNormal(float x,float y,float z){output.setNormal(x,y,z);return this;}
}
