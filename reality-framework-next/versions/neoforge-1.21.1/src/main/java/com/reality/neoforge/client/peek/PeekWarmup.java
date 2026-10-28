package com.reality.neoforge.client.peek;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Predict the view through a nearby window without using the direction the player currently faces. */
public final class PeekWarmup {
    public static final double NEAR_DISTANCE=32;
    public static final long VIEW_MAX_BYTES=256L*1024*1024;
    public static final int VIEW_MAX_SECTIONS=8192;
    // Shared-cache ceiling while preparing, leaving 64 MiB for immediately visible new terrain.
    public static final long MAX_BYTES=192L*1024*1024;
    public static final int MAX_SECTIONS=6144;
    private long next;
    public boolean acquire(long now,double distance,boolean paused){
        if(paused||!Double.isFinite(distance)||distance<.05||distance>NEAR_DISTANCE||now<next)return false;
        next=now+50_000_000L;
        return true;
    }
    public void completed(long now,long elapsed){
        // Approximate 5% duty cycle; an indivisible mesh can exceed the target on its own.
        next=now+Math.max(50_000_000L,Math.min(500_000_000L,Math.min(500_000_000L,Math.max(0,elapsed))*19));
    }
    public void reset(){next=0;}
    public static Matrix4f view(float dx,float dy,float dz){
        var direction=new Vector3f(dx,dy,dz);
        if(!Float.isFinite(direction.lengthSquared())||direction.lengthSquared()<.0025f)
            throw new IllegalArgumentException("Window direction must be finite and nonzero");
        direction.normalize();
        var up=Math.abs(direction.y)>.99f?new Vector3f(0,0,1):new Vector3f(0,1,0);
        return new Matrix4f().lookAt(new Vector3f(),direction,up);
    }
}
