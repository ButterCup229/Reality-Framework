package com.reality.neoforge.client.peek;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Keeps vertices near a regional origin, including at negative/far-away world coordinates. */
public final class PeekBatchGeometry {
    private PeekBatchGeometry() {}
    public static int regionOrigin(int block) { return Math.floorDiv(block,64)*64; }
    public static void append(ByteBuffer target, byte[] vertices, int stride, int positionOffset,
                              float dx,float dy,float dz) {
        if(stride<12 || positionOffset<0 || positionOffset+12>stride || vertices.length%stride!=0)
            throw new IllegalArgumentException("Invalid packed vertex layout");
        int start=target.position();
        target.put(vertices);
        var view=target.duplicate().order(ByteOrder.nativeOrder());
        for(int i=start+positionOffset;i<start+vertices.length;i+=stride){
            view.putFloat(i,view.getFloat(i)+dx);
            view.putFloat(i+4,view.getFloat(i+4)+dy);
            view.putFloat(i+8,view.getFloat(i+8)+dz);
        }
    }
}
