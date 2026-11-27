package com.reality.common.creator.authoring;

import com.google.gson.JsonObject;
import com.reality.common.creator.assets.AssetBundle;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.player.*;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.variable.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Physical-item effects target the event actor; observer rules never supply an implicit recipient. */
final class ExternalItemPlayerEffects {
    static CanvasEventProgram.Node node(String board,JsonObject n,Map<String,VariableDefinition> definitions,
            Set<VariableDefinition> used,Map<AssetBundle.Reference,VisualAssetReference> assets){
        if(!text(n,"type","").equals("effect"))return null;
        boolean inventory=text(n,"effect","").equals("inventory"), display=ExternalPlayerViewCompiler.displayNode(n);
        if(!inventory&&!display)return null;
        if(!text(n,"target","actor").equals("actor"))throw new IllegalArgumentException("物品玩家效果请选择事件发起者，不借用观察者或预览目标");
        if(n.has("recipients"))throw new IllegalArgumentException("背包与玩家显示效果暂不使用玩家名单");
        var source=identity("reality:external-content:"+board);var card=text(n,"id","");CanvasEventProgram.Effect effect;
        if(inventory){
            var action=new CanvasPlayerInventoryAction(source,card,ExternalPlayerInventoryCompiler.selection(n));
            effect=new CanvasEventProgram.Effect("player_inventory",VariableDomain.PLAYER,null,0,0,null,card,null,null,null,null,null,null,null,null,null,null,action);
        }else{
            // The display parser's target is the person being drawn; this private conversion is
            // only an alias for the real actor, not permission to select another player's skin.
            var copy=n.deepCopy();copy.addProperty("target","target");
            var action=new CanvasPlayerDisplayAction(source,card,ExternalPlayerViewCompiler.display(copy,definitions,used,assets,board),ExternalPlayerViewCompiler.eventDuration(n));
            effect=new CanvasEventProgram.Effect("player_display",VariableDomain.PLAYER,null,0,0,null,card,null,null,null,null,null,action);
        }
        return new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,effect,List.of());
    }
    private ExternalItemPlayerEffects(){}
}
