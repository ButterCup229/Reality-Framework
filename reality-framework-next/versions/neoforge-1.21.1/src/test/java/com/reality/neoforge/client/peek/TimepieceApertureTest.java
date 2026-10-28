package com.reality.neoforge.client.peek;

import org.joml.Matrix4f;
import org.joml.FrustumIntersection;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TimepieceApertureTest {
    @Test void currentHandBoundsCullOppositeSideWithoutShorteningDistance() {
        var a=new TimepieceAperture();
        a.add(new Matrix4f(),.35f,-.7f,0);a.add(new Matrix4f(),.8f,.6f,0);
        var rect=a.pixels(1920,1080);
        assertTrue(rect.pixels()<1920L*1080*.17,"A hand pane must not trigger a full-screen scene");
        var projection=new Matrix4f().perspective((float)Math.toRadians(90),1,.05f,256);
        var original=new Matrix4f(projection);
        var frustum=new FrustumIntersection(TimepieceAperture.crop(projection,rect,1920,1080));
        assertTrue(frustum.testAab(50,-2,-112,60,2,-96),"distant geometry inside the mirror remains visible");
        assertFalse(frustum.testAab(-60,-2,-112,-50,2,-96),"opposite side is not compiled or drawn");
        assertEquals(original,projection,"only culling changes, not the rendering perspective");
    }
    @Test void animationAndLeftHandUseFreshTransformsAndHiddenPanesDoNoWork() {
        for(float x:new float[]{-.65f,.55f}) {
            var a=new TimepieceAperture();var pose=new Matrix4f().translate(x,.1f,0).rotateZ(.4f);
            a.add(pose,-.1f,-.2f,0);a.add(pose,.1f,.2f,0);
            var rect=a.pixels(1000,600);
            assertFalse(rect.empty());
            assertEquals(x>0,rect.x()>500);
        }
        assertTrue(new TimepieceAperture().pixels(1000,600).empty());
        var outside=new TimepieceAperture();outside.add(new Matrix4f(),2,0,0);outside.add(new Matrix4f(),3,1,0);
        assertTrue(outside.pixels(1000,600).empty());
    }
}
