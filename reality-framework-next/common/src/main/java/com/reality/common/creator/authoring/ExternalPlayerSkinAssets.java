package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.assets.PublishedAssetStore;

import com.google.gson.JsonObject;
import com.reality.core.creator.appearance.VisualAssetReference;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.text;

/** Pure author-node binding. Compiling never writes a resource or trusts draft-provided hashes. */
final class ExternalPlayerSkinAssets {
    static boolean custom(JsonObject props){return text(props,"skinSource","original").equals("custom")||text(props,"skinSource","original").equals("original")&&!text(props,"textureAsset","").isEmpty();}
    static Map<AssetBundle.Reference,VisualAssetReference> prepare(JsonObject state,String board){var assets=ExternalAssetCompiler.prepare(state,board);return ExternalContentCompiler.assetReferences(assets,PublishedAssetStore.plan(assets));}
    static VisualAssetReference resolve(Map<AssetBundle.Reference,VisualAssetReference> assets,String board,String node,JsonObject props){
        var asset=assets.get(new AssetBundle.Reference(board,node,"textureAsset",text(props,"textureAsset","")));
        if(asset==null||!asset.category().equals(VisualAssetReference.PLAYER_SKIN))throw new IllegalArgumentException("自定义玩家皮肤没有已验证的发布引用");return asset;
    }
    static void validate(JsonObject props){
        var allowed=Set.of("skinSource","skinPlayer","skinExcludeSelf","skinAvoidRepeat","skinFallback","textureAsset","skinModel","ysmModel","ysmTexture","modelAsset","rotationX","rotationY","rotationZ","visualScale");
        if(!allowed.containsAll(props.keySet())||!Set.of("original","online_random","fixed_player","custom","ysm").contains(text(props,"skinSource","original")))throw new IllegalArgumentException("玩家外观配置无效");
        if(text(props,"skinSource","original").equals("fixed_player")){
            String player=com.reality.core.creator.player.PlayerIdentity.normalize(text(props,"skinPlayer",""));
            if(player.isEmpty()||!text(props,"textureAsset","").isEmpty()||!text(props,"skinModel","").isEmpty())throw new IllegalArgumentException("指定玩家皮肤需要用户名或 UUID，不能同时使用图片或臂型");
        }else if(!text(props,"skinPlayer","").isEmpty())throw new IllegalArgumentException("皮肤来源玩家只能用于指定玩家皮肤");
        if(text(props,"skinSource","original").equals("ysm")){
            new com.reality.core.creator.appearance.YsmSkin(text(props,"ysmModel",""),text(props,"ysmTexture","default"));
            if(!text(props,"textureAsset","").isEmpty()||!text(props,"skinModel","").isEmpty())throw new IllegalArgumentException("YSM 模型不能同时使用普通玩家皮肤素材或臂型");
        }else if(!text(props,"ysmModel","").isEmpty()||!text(props,"ysmTexture","").isEmpty())throw new IllegalArgumentException("YSM 名称只能用于 YSM 外观");
        if(!text(props,"modelAsset","").isEmpty()||props.has("visualScale")&&props.get("visualScale").getAsDouble()!=1)throw new IllegalArgumentException("玩家自定义模型或缩放尚未接通");
        for(String axis:List.of("rotationX","rotationY","rotationZ"))if(props.has(axis)&&props.get(axis).getAsDouble()!=0)throw new IllegalArgumentException("玩家皮肤不支持旋转人体模型");
        if(text(props,"skinSource","original").equals("online_random")&&!text(props,"textureAsset","").isEmpty())throw new IllegalArgumentException("在线随机皮肤与自定义素材不能同时指定");
        if(custom(props)&&text(props,"textureAsset","").isEmpty())throw new IllegalArgumentException("自定义皮肤没有选择图片");
    }
    private ExternalPlayerSkinAssets(){}
}
