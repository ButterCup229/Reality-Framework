package com.reality.neoforge.client.peek;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PeekProjectionTest {
    @Test void lookingAwaySkipsFrameAndLookingBackRestoresProjection() {
        var projection=new Matrix4f().perspective(1.2f,1.6f,.05f,128);
        var plane=new Vector4f(0,0,-1,-3);
        assertNull(PeekProjection.clip(projection,new Matrix4f().rotateY((float)Math.PI),plane));
        assertNotNull(PeekProjection.clip(projection,new Matrix4f(),plane));
        assertNull(PeekProjection.clip(projection,new Matrix4f(),new Vector4f(0,0,0,0)));
    }
    @Test void clipsInFrontOfWindowWithoutChangingScreenPosition() {
        var projection=new Matrix4f().perspective((float)Math.toRadians(70),1.6f,.05f,128);
        var original=new Matrix4f(projection);
        var clipped=PeekProjection.clip(projection,new Matrix4f(),new Vector4f(0,0,-1,-3));
        var near=clipped.transform(new Vector4f(.1f,.2f,-2,1));
        var far=clipped.transform(new Vector4f(.1f,.2f,-5,1));
        assertTrue(near.z < -near.w);
        assertTrue(far.z >= -far.w && far.z <= far.w);
        var normal=projection.transform(new Vector4f(.1f,.2f,-5,1));
        assertEquals(normal.x/normal.w,far.x/far.w,1e-6);
        assertEquals(normal.y/normal.w,far.y/far.w,1e-6);
        assertEquals(original,projection);
    }
    @Test void obliqueRotatedViewAlsoClipsCorrectSide() {
        var projection=new Matrix4f().perspective(1.2f,1.6f,.05f,128);
        var view=new Matrix4f().rotateY(.35f);
        var clipped=PeekProjection.clip(projection,view,new Vector4f(0,0,-1,-3));
        var near=clipped.transform(view.transform(new Vector4f(.2f,.1f,-2,1)));
        var far=clipped.transform(view.transform(new Vector4f(.2f,.1f,-5,1)));
        assertTrue(near.z < -near.w); assertTrue(far.z >= -far.w);
    }
}
