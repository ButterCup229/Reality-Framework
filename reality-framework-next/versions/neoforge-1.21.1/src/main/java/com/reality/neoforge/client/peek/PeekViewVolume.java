package com.reality.neoforge.client.peek;

import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Crop only the culling projection. Drawing retains the full camera projection for correct parallax. */
public final class PeekViewVolume {
    private PeekViewVolume() {}
    /** Pixel-exact crop; rounding outwards prevents losing the border when the camera moves. */
    public record PixelRect(int x,int y,int width,int height) {
        public boolean empty(){return width<=0||height<=0;}
        public long pixels(){return (long)width*height;}
    }
    public static PixelRect pixels(int width,int height,float left,float bottom,float right,float top) {
        int x=Math.max(0,Math.min(width,(int)Math.floor((left+1)*.5*width)-2));
        int y=Math.max(0,Math.min(height,(int)Math.floor((bottom+1)*.5*height)-2));
        int endX=Math.max(0,Math.min(width,(int)Math.ceil((right+1)*.5*width)+2));
        int endY=Math.max(0,Math.min(height,(int)Math.ceil((top+1)*.5*height)+2));
        return new PixelRect(x,y,Math.max(0,endX-x),Math.max(0,endY-y));
    }
    public static PixelRect screenRect(int width,int height,Matrix4f projection,Matrix4f view,Vector4f[] corners) {
        var transform=new Matrix4f(projection).mul(view);
        float left=Float.POSITIVE_INFINITY,bottom=Float.POSITIVE_INFINITY;
        float right=Float.NEGATIVE_INFINITY,top=Float.NEGATIVE_INFINITY;
        for(var corner:corners){
            var p=transform.transform(new Vector4f(corner));
            if(p.w<=.01f)return new PixelRect(0,0,width,height);
            left=Math.min(left,p.x/p.w);right=Math.max(right,p.x/p.w);
            bottom=Math.min(bottom,p.y/p.w);top=Math.max(top,p.y/p.w);
        }
        return pixels(width,height,left,bottom,right,top);
    }
    public static Matrix4f crop(Matrix4f projection, float left, float bottom, float right, float top) {
        if (!(right > left && top > bottom)) return new Matrix4f(projection);
        var crop = new Matrix4f().m00(2/(right-left)).m11(2/(top-bottom))
                .m30(-(right+left)/(right-left)).m31(-(top+bottom)/(top-bottom));
        return crop.mul(projection);
    }
    public static Matrix4f aperture(Matrix4f projection, Matrix4f view, Vector4f[] corners) {
        var transform = new Matrix4f(projection).mul(view);
        float left=1, right=-1, bottom=1, top=-1;
        for (var corner : corners) {
            var p=transform.transform(new Vector4f(corner));
            // A near-plane crossing is conservatively culled using the complete camera frustum.
            if (p.w <= .01f) return new Matrix4f(projection);
            left=Math.min(left,p.x/p.w); right=Math.max(right,p.x/p.w);
            bottom=Math.min(bottom,p.y/p.w); top=Math.max(top,p.y/p.w);
        }
        return crop(projection,Math.max(-1,left-.02f),Math.max(-1,bottom-.02f),
                Math.min(1,right+.02f),Math.min(1,top+.02f));
    }
    public static int distanceBlocks(int chunks) { return Math.max(2, chunks)*16; }
}
