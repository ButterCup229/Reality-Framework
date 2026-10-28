package com.reality.neoforge.client.peek;

/** Vanilla chunk sampling contracts; cutout foliage is not a translucent surface. */
public final class PeekRenderLayers {
    public static final int SOLID=0, CUTOUT_MIPPED=1, CUTOUT=2, TRANSLUCENT=3, TRIPWIRE=4, COUNT=5;
    private PeekRenderLayers() {}
    public static boolean mipmap(int layer){check(layer);return layer!=CUTOUT;}
    public static boolean translucent(int layer){check(layer);return layer==TRANSLUCENT||layer==TRIPWIRE;}
    public static float alphaCutoff(int layer){
        check(layer);return switch(layer){case SOLID,TRANSLUCENT->0f;case CUTOUT_MIPPED->.5f;default->.1f;};
    }
    /** Sodium 0.6 uses 0.1 for both cutout materials (chunk_material.glsl), unlike vanilla's
     * mipped 0.5. Select the renderer contract, never a per-block brightness adjustment. */
    public static float alphaCutoff(int layer,boolean sodium){
        return sodium&&layer==CUTOUT_MIPPED?.1f:alphaCutoff(layer);
    }
    private static void check(int layer){if(layer<0||layer>=COUNT)throw new IllegalArgumentException("Unknown peek layer: "+layer);}
}
