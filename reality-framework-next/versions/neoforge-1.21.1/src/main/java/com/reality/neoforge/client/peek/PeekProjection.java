package com.reality.neoforge.client.peek;

import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Replace the near plane while preserving x/w and y/w, so vanilla entity shaders share the window clip. */
public final class PeekProjection {
    private PeekProjection() {}
    /** Null means the retained half-space misses the camera frustum, not a renderer failure. */
    public static Matrix4f clip(Matrix4f projection, Matrix4f view, Vector4f cameraRelativePlane) {
        var plane=new Matrix4f(view).invert().transpose().transform(new Vector4f(cameraRelativePlane));
        var corner=new Matrix4f(projection).invert().transform(new Vector4f(
                plane.x>=0?1:-1,plane.y>=0?1:-1,1,1));
        float dot=plane.dot(corner);
        if (!Float.isFinite(dot) || dot<=1e-5f) return null;
        plane.mul(2/dot);
        return new Matrix4f(projection).m02(plane.x-projection.m03()).m12(plane.y-projection.m13())
                .m22(plane.z-projection.m23()).m32(plane.w-projection.m33());
    }
}
