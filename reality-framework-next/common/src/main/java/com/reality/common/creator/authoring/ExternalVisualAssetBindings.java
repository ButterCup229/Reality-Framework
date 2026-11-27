package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetBundle;

import com.google.gson.JsonObject;
import com.reality.core.creator.appearance.VisualAssetReference;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.text;

/** Validates the authored node identity before placement/entity compilers transform graph types. */
public final class ExternalVisualAssetBindings {
    private ExternalVisualAssetBindings() {}
    public static Map<AssetBundle.Reference, VisualAssetReference> validate(JsonObject document, String selectedId,
            Map<AssetBundle.Reference, VisualAssetReference> supplied) {
        return validateMaterialized(ExternalAppearanceModules.materialize(document,selectedId), selectedId, supplied);
    }
    /** Only for a compiler-owned document whose appearance modules were already lowered. */
    static Map<AssetBundle.Reference, VisualAssetReference> validateMaterialized(JsonObject document, String selectedId,
            Map<AssetBundle.Reference, VisualAssetReference> supplied) {
        var bindings = Map.copyOf(supplied);
        if (bindings.isEmpty()) return bindings;
        var boards = new HashMap<String, JsonObject>();
        for (var raw : document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards")) {
            var board = raw.getAsJsonObject();
            if (boards.put(text(board, "id", ""), board) != null) throw new IllegalArgumentException("画板身份重复");
        }
        var selected = boards.get(selectedId);
        if (selected == null) throw new IllegalArgumentException("待发布素材没有所属画板");
        var allowed = new HashSet<String>(); allowed.add(selectedId);
        String owner = text(selected, "ownerId", "");
        if (!owner.isEmpty()) for (var board : boards.values()) if (owner.equals(text(board, "ownerId", ""))
                && text(board, "form", "").equals("ground") && text(board, "inheritBoardId", "").isEmpty()) allowed.add(text(board, "id", ""));
        for (var reference : bindings.keySet()) {
            if (!allowed.contains(reference.boardId()) || !java.util.Set.of("textureAsset","modelAsset").contains(reference.property())&&!com.reality.core.creator.appearance.NativeEntityLayers.property(reference.property())&&!ExternalAppearanceModules.variant(reference.property()))
                throw new IllegalArgumentException("素材不属于当前内容流程或仍是未支持的模型");
            JsonObject node = null;
            for (var raw : boards.get(reference.boardId()).getAsJsonArray("nodes")) {
                var candidate = raw.getAsJsonObject();
                if (text(candidate, "id", "").equals(reference.nodeId())) {
                    if (node != null) throw new IllegalArgumentException("素材所属卡片身份重复"); node = candidate;
                }
            }
            if(node!=null&&text(node,"type","").equals("effect")&&text(node,"effect","").equals("appearance")&&ExternalPlayerSkinAssets.custom(node)){
                if(!reference.property().equals("textureAsset")||!reference.assetId().equals(text(node,"textureAsset",""))||!bindings.get(reference).category().equals(VisualAssetReference.PLAYER_SKIN))throw new IllegalArgumentException("玩家事件皮肤绑定与原卡片不一致");
                continue;
            }
            if (node == null || !text(node, "type", "").equals("object"))
                throw new IllegalArgumentException("素材所属对象卡不存在");
            String category=VisualAssetReference.categoryFor(text(node,"kind",""),ExternalAppearanceModules.modelProperty(reference.property()));
            if (!category.equals(bindings.get(reference).category()))
                throw new IllegalArgumentException("素材类别与原对象卡不一致，请重新准备发布");
            if (!node.has("props") || !text(node.getAsJsonObject("props"), reference.property(), "").equals(reference.assetId()))
                throw new IllegalArgumentException("素材绑定与当前对象卡不一致，请重新准备发布");
        }
        return bindings;
    }
    static VisualAssetReference texture(JsonObject node, String board,
            Map<AssetBundle.Reference, VisualAssetReference> bindings) {
        if (!node.has("props")) return null;
        String property=text(node.getAsJsonObject("props"),"modelAsset","").isEmpty()?"textureAsset":"modelAsset";
        String asset = text(node.getAsJsonObject("props"), property, "");
        if (asset.isEmpty()) return null;
        if (!java.util.Set.of("item", "block", "entity").contains(text(node, "kind", "")))
            throw new IllegalArgumentException("自定义贴图目前只支持物品、普通方块或生物对象");
        var result = bindings.get(new AssetBundle.Reference(board, text(node, "id", ""), property, asset));
        if (result == null) throw new IllegalArgumentException((property.equals("modelAsset")?"自定义模型":"自定义贴图")+"尚未验证及准备发布，未忽略该素材");
        // Original identities/categories were checked before the placement compiler transforms
        // a block node into an internal item comparison node. Never infer categories from that copy.
        return result;
    }
    static com.reality.core.creator.appearance.ItemVisuals itemVisuals(JsonObject node,String board,Map<AssetBundle.Reference,VisualAssetReference> bindings){
        if(!text(node,"kind","").equals("item")||!node.has("props"))return null;
        var p=node.getAsJsonObject("props");boolean hand=p.has("handModelAsset")||p.has("handTextureAsset"),ground=p.has("groundModelAsset")||p.has("groundTextureAsset");
        return hand||ground?new com.reality.core.creator.appearance.ItemVisuals(hand,variant(node,board,"hand",bindings),ground,variant(node,board,"ground",bindings)):null;
    }
    private static VisualAssetReference variant(JsonObject node,String board,String prefix,Map<AssetBundle.Reference,VisualAssetReference> bindings){
        var p=node.getAsJsonObject("props");String property=text(p,prefix+"ModelAsset","").isEmpty()?prefix+"TextureAsset":prefix+"ModelAsset",id=text(p,property,"");if(id.isEmpty())return null;
        var result=bindings.get(new AssetBundle.Reference(board,text(node,"id",""),property,id));if(result==null)throw new IllegalArgumentException("此显示位置的素材尚未准备发布："+prefix);return result;
    }
}
