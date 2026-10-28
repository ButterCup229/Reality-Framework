package com.reality.neoforge.client.peek;

import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Current-frame animated pane bounds in normalized screen coordinates; no world-distance reduction. */
public final class TimepieceAperture {
    private float left=Float.POSITIVE_INFINITY, bottom=Float.POSITIVE_INFINITY,
            right=Float.NEGATIVE_INFINITY, top=Float.NEGATIVE_INFINITY;
    public void add(Matrix4f transform, float x, float y, float z) {
        var p=transform.transform(new Vector4f(x,y,z,1));
        if(p.w<=.001f || !Float.isFinite(p.w))return;
        left=Math.min(left,p.x/p.w);right=Math.max(right,p.x/p.w);
        bottom=Math.min(bottom,p.y/p.w);top=Math.max(top,p.y/p.w);
    }
    public PeekViewVolume.PixelRect pixels(int width,int height) {
        if(right<=left||top<=bottom)return new PeekViewVolume.PixelRect(0,0,0,0);
        return PeekViewVolume.pixels(width,height,left,bottom,right,top);
    }
    public static Matrix4f crop(Matrix4f projection,PeekViewVolume.PixelRect rect,int width,int height) {
        return PeekViewVolume.crop(projection,2f*rect.x()/width-1,2f*rect.y()/height-1,
                2f*(rect.x()+rect.width())/width-1,2f*(rect.y()+rect.height())/height-1);
    }
}
