package com.reality.common.creator.schema;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.rule.ExternalRule;

import java.util.*;

public final class PlayerSkinAssetSchema {
    public static Set<VisualAssetReference> references(Collection<CanvasPlayerView> views,Collection<ExternalRule> rules){
        var assets=new HashSet<VisualAssetReference>();
        for(var view:views)for(var node:view.nodes())add(node.display(),assets);
        for(var rule:rules)for(var program:rule.eventPrograms())for(var node:program.nodes())if(node.effect()!=null&&node.effect().displayAction()!=null)add(node.effect().displayAction().display(),assets);
        return Set.copyOf(assets);
    }
    private static void add(CanvasPlayerView.Display display,Set<VisualAssetReference> assets){if(display!=null&&display.skin()!=null&&display.skin().asset()!=null)assets.add(display.skin().asset());}
    private PlayerSkinAssetSchema(){}
}
