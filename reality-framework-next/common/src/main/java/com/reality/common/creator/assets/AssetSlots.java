package com.reality.common.creator.assets;
import java.util.Set;

/** Shared model/texture slot names for bundles and authored appearance lowering. */
public final class AssetSlots {
    private AssetSlots() {
    }
    public static boolean modelProperty(String p){
        return p.equals("modelAsset")||p.endsWith("ModelAsset");
    }
    public static String modelForTexture(String p){
        return p.startsWith("hand")?"handModelAsset":p.startsWith("ground")?"groundModelAsset":"modelAsset";
    }
    public static boolean textureProperty(String p){
        return p.equals("textureAsset")||p.endsWith("TextureAsset");
    }
    public static boolean variant(String p){
        return Set.of("handModelAsset","handTextureAsset","groundModelAsset","groundTextureAsset").contains(p);
    }
}
