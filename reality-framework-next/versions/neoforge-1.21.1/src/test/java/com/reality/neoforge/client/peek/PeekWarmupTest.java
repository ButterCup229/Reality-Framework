package com.reality.neoforge.client.peek;

import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;
import java.util.LinkedHashMap;
import static org.junit.jupiter.api.Assertions.*;

class PeekWarmupTest {
    @Test void doesNotPrepareFarWindowsOrPausedWorlds() {
        var budget=new PeekWarmup();
        assertFalse(budget.acquire(0,3,true));
        assertFalse(budget.acquire(0,33,false));
        assertFalse(budget.acquire(0,Double.NaN,false));
        assertFalse(budget.acquire(0,Double.POSITIVE_INFINITY,false));
        assertFalse(budget.acquire(0,.01,false));
        assertTrue(budget.acquire(0,32,false),"Rejected attempts must not consume the nearby budget");
    }
    @Test void highFrameRateCannotIncreaseWarmupRate() {
        var budget=new PeekWarmup();
        assertTrue(budget.acquire(0,3,false));
        budget.completed(1_000_000,1_000_000);
        for(long now=2_000_000;now<51_000_000;now+=1_000_000)
            assertFalse(budget.acquire(now,3,false));
        assertTrue(budget.acquire(51_000_000,3,false));
    }
    @Test void expensiveBuildsBackOffAndNewSessionClearsCooldown() {
        var budget=new PeekWarmup();
        assertTrue(budget.acquire(0,3,false));
        budget.completed(20_000_000,20_000_000);
        assertFalse(budget.acquire(399_000_000,3,false));
        assertTrue(budget.acquire(400_000_000,3,false));
        budget.completed(500_000_000,Long.MAX_VALUE);
        assertFalse(budget.acquire(999_000_000,3,false));
        assertTrue(budget.acquire(1_000_000_000,3,false));
        budget.reset();
        assertTrue(budget.acquire(1_000_000_001,3,false));
    }
    @Test void predictedViewFacesWindowInEveryDirectionIncludingVertical() {
        for(var direction:new float[][]{{0,0,-3},{0,0,3},{3,1,0},{-3,-1,2},{0,3,0},{0,-3,0}}){
            var result=PeekWarmup.view(direction[0],direction[1],direction[2])
                    .transform(new Vector4f(direction[0],direction[1],direction[2],1));
            assertEquals(0,result.x,1e-5);assertEquals(0,result.y,1e-5);
            assertTrue(Float.isFinite(result.z)&&result.z<0);
        }
        assertThrows(IllegalArgumentException.class,()->PeekWarmup.view(0,0,0));
        assertThrows(IllegalArgumentException.class,()->PeekWarmup.view(Float.NaN,0,3));
        assertThrows(IllegalArgumentException.class,()->PeekWarmup.view(Float.POSITIVE_INFINITY,0,3));
    }
    @Test void lookingAwayStillPreparesFarSideThroughApertureWithoutSelectingWholeWorld() {
        // The window is behind the player's ordinary -Z view. Predict a +Z view instead.
        var projection=new Matrix4f().perspective((float)Math.toRadians(70),1,.05f,256);
        var plane=new Vector4f(0,0,1,-3);
        assertNull(PeekProjection.clip(projection,new Matrix4f(),plane));
        var view=PeekWarmup.view(0,0,3);
        var clipped=PeekProjection.clip(projection,view,plane);
        assertNotNull(clipped);
        var cropped=PeekViewVolume.aperture(clipped,view,new Vector4f[]{
                new Vector4f(-1.2f,-1.2f,3,1),new Vector4f(1.2f,-1.2f,3,1),
                new Vector4f(1.2f,1.2f,3,1),new Vector4f(-1.2f,1.2f,3,1)});
        var frustum=new FrustumIntersection(new Matrix4f(cropped).mul(view));
        assertTrue(frustum.testAab(-8,-8,96,8,8,112),"Keep far terrain beyond the 32-block warmup activation radius");
        assertFalse(frustum.testAab(-.2f,-.2f,1,.2f,.2f,2),"Never prepare the near side of the window");
        assertFalse(frustum.testAab(80,-8,96,96,8,112),"Do not prebuild all nearby chunks");
    }
    @Test void speculativeAdmissionCannotDisplaceAlreadyViewedGeometry() {
        var costs=new LinkedHashMap<String,Long>();
        costs.put("viewed",PeekWarmup.MAX_BYTES-100);
        var rejected=PeekCacheAdmission.plan(costs,costs.keySet(),"speculative",101,
                PeekWarmup.MAX_BYTES,PeekWarmup.MAX_SECTIONS);
        assertFalse(rejected.accepted());assertTrue(rejected.evictions().isEmpty());
        assertEquals(PeekWarmup.MAX_BYTES-100,costs.get("viewed"));
        assertTrue(PeekCacheAdmission.plan(costs,costs.keySet(),"speculative",100,
                PeekWarmup.MAX_BYTES,PeekWarmup.MAX_SECTIONS).accepted());
    }
}
