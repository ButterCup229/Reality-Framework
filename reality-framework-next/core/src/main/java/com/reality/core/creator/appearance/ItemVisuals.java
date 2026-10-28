package com.reality.core.creator.appearance;
import java.util.*;
/** Explicit null overrides mean native appearance, not an absent download. */
public record ItemVisuals(boolean handOverride,VisualAssetReference hand,boolean groundOverride,VisualAssetReference ground){
    public ItemVisuals{for(var asset:new VisualAssetReference[]{hand,ground})if(asset!=null&&!asset.kind("item"))throw new IllegalArgumentException("物品显示位置只能引用物品素材");}
    public Set<VisualAssetReference> assets(){var result=new HashSet<VisualAssetReference>();if(hand!=null)result.add(hand);if(ground!=null)result.add(ground);return Set.copyOf(result);}
    public VisualAssetReference select(String context,VisualAssetReference fallback){return context.equals("hand")&&handOverride?hand:context.equals("ground")&&groundOverride?ground:fallback;}
}
