package com.reality.common.creator.assets;

import java.util.*;

/** Shared decoded texture limits for all content and player appearance stores. */
public final class VisualAssetBudget {
    private VisualAssetBudget() {}
    public static final int MAX_VISUAL_ASSETS=128;
    public static final long MAX_VISUAL_ASSET_PIXELS=16_777_216L;
    /** Shared preflight for catalogs and instance overlays; identical bytes count only once. */
    public static void validateVisualAssetReferences(Collection<com.reality.core.creator.appearance.VisualAssetReference> references) {
        var unique=new HashMap<String,com.reality.core.creator.appearance.VisualAssetReference>();long pixels=0;
        for(var asset:references){
                Objects.requireNonNull(asset);
                var existing=unique.putIfAbsent(asset.hash(),asset);
                if(existing!=null){
                    if(existing.width()!=asset.width()||existing.height()!=asset.height())throw new IllegalArgumentException("相同贴图内容哈希的尺寸不一致");
                    if(!Objects.equals(existing.animation(),asset.animation()))throw new IllegalArgumentException("相同贴图内容哈希的动画不一致");
                    continue;
                }
                pixels+=(long)asset.width()*asset.height();
                if(unique.size()>MAX_VISUAL_ASSETS)throw new IllegalArgumentException("内容库引用的不同贴图超过 "+MAX_VISUAL_ASSETS+" 份客户端容量");
                if(pixels>MAX_VISUAL_ASSET_PIXELS)throw new IllegalArgumentException("内容库贴图累计解码像素超过客户端容量，请缩小贴图或移除未使用引用");
        }
    }
}
