package com.reality.neoforge.client.peek;

import org.joml.Matrix4f;
import org.joml.FrustumIntersection;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PeekViewVolumeTest {
    @Test void scissorRetainsNativePixelsWithOutwardBorder() {
        var rect=PeekViewVolume.pixels(1000,500,-.38f,-.38f,.38f,.38f);
        assertTrue(rect.x()<=310 && rect.y()<=155);
        assertTrue(rect.x()+rect.width()>=690 && rect.y()+rect.height()>=345);
        assertTrue(rect.pixels()<1000L*500*.16,"Hand aperture should rasterize under 16% at native resolution");
        assertEquals(new PeekViewVolume.PixelRect(0,0,3840,2160),PeekViewVolume.pixels(3840,2160,-2,-2,2,2));
        assertTrue(PeekViewVolume.pixels(1000,500,2,2,3,3).empty());
        assertTrue(PeekViewVolume.pixels(1000,500,-3,-3,-2,-2).empty());
    }
    @Test void projectedScissorContainsCornersAndHandlesNearPlane() {
        var projection=new Matrix4f().perspective(1.2f,1.6f,.05f,256);
        var view=new Matrix4f();
        var corners=new Vector4f[]{new Vector4f(-1,-1,-10,1),new Vector4f(1,1,-10,1)};
        var rect=PeekViewVolume.screenRect(1920,1080,projection,view,corners);
        for(var corner:corners){
            var p=projection.transform(new Vector4f(corner));
            double x=(p.x/p.w+1)*960,y=(p.y/p.w+1)*540;
            assertTrue(x>=rect.x()&&x<=rect.x()+rect.width());
            assertTrue(y>=rect.y()&&y<=rect.y()+rect.height());
        }
        assertTrue(rect.pixels()<1920L*1080/10);
        assertEquals(new PeekViewVolume.PixelRect(0,0,1920,1080),
                PeekViewVolume.screenRect(1920,1080,projection,view,new Vector4f[]{new Vector4f(0,0,1,1)}));
    }
    @Test void distanceFollowsConfiguredChunksInsteadOfSixteenBlocks() {
        assertEquals(32,PeekViewVolume.distanceBlocks(2));
        assertEquals(192,PeekViewVolume.distanceBlocks(12));
        assertEquals(512,PeekViewVolume.distanceBlocks(32));
    }
    @Test void windowIncludesDistantTerrainButRejectsOffWindowSections() {
        var projection=new Matrix4f().perspective((float)Math.toRadians(70),1,.05f,256);
        var original=new Matrix4f(projection);
        var cropped=PeekViewVolume.aperture(projection,new Matrix4f(),new Vector4f[]{
                new Vector4f(-1.2f,-1.2f,-3,1),new Vector4f(1.2f,-1.2f,-3,1),
                new Vector4f(1.2f,1.2f,-3,1),new Vector4f(-1.2f,1.2f,-3,1)});
        var frustum=new FrustumIntersection(cropped);
        assertTrue(frustum.testAab(-8,-8,-112,8,8,-96),"A building 96 blocks away must be selected");
        assertFalse(frustum.testAab(80,-8,-112,96,8,-96),"Off-window geometry should not consume compilation budget");
        assertEquals(original,projection,"The world render projection must not be modified");
    }
    @Test void handViewportAndNearPlaneCrossingAreConservative() {
        var projection=new Matrix4f().perspective(1.2f,1.6f,.05f,256);
        var hand=PeekViewVolume.crop(projection,-.4f,-.4f,.4f,.4f);
        assertTrue(new FrustumIntersection(hand).testAab(-8,-8,-96,8,8,-80));
        assertFalse(new FrustumIntersection(hand).testAab(70,-8,-96,86,8,-80));
        assertEquals(projection,PeekViewVolume.aperture(projection,new Matrix4f(),new Vector4f[]{new Vector4f(0,0,1,1)}));
    }
}
