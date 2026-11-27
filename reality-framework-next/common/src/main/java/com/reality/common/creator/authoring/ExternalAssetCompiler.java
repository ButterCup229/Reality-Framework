package com.reality.common.creator.authoring;

import com.reality.common.creator.assets.AssetPayloads;
import com.reality.common.creator.assets.GltfModelCompiler;
import com.reality.common.creator.assets.PublishedMesh;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.reality.core.creator.appearance.VisualAssetReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.reality.common.creator.assets.AssetBundle;
import com.reality.common.creator.assets.AssetBundle.Reference;
import static com.reality.common.creator.assets.AssetPayloads.*;

/** Selects authored graph references and prepares only their validated assets. No IO or draft mutation. */
public final class ExternalAssetCompiler {
    private ExternalAssetCompiler() {
    }
    public static AssetBundle prepare(JsonObject document, String boardId) {
        requireIdentifier(boardId, "画板");
        document=ExternalAppearanceModules.materialize(document,boardId);
        var studio = object(object(document, "privateContent"), "studio");
        var boards = array(object(studio, "canvas"), "boards");
        if (boards.size() > 4096) throw invalid("内容库画板超过容量");
        var index = new LinkedHashMap<String, JsonObject>();
        for (var value : boards) {
            if (!value.isJsonObject()) throw invalid("画板格式无效");
            var board = value.getAsJsonObject();
            String id = AssetPayloads.text(board, "id", "");
            requireIdentifier(id, "画板");
            if (index.put(id, board) != null) throw invalid("画板身份重复");
        }
        var selected = index.get(boardId);
        if (selected == null) throw invalid("找不到待发布画板");
        var selectedBoards = new ArrayList<JsonObject>();
        selectedBoards.add(selected);
        String owner = AssetPayloads.text(selected, "ownerId", "");
        if (!owner.isEmpty() && !AssetPayloads.text(selected, "form", "").equals("ground")) {
            JsonObject ground = null;
            for (var candidate : index.values()) if (owner.equals(AssetPayloads.text(candidate, "ownerId", ""))
                && AssetPayloads.text(candidate, "form", "").equals("ground")) {
                if (ground != null) throw invalid("同一物品存在多个丢出流程");
                ground = candidate;
            }
            if (ground != null) {
                String inherited = AssetPayloads.text(ground, "inheritBoardId", "");
                if (!inherited.isEmpty() && !inherited.equals(boardId)) throw invalid("丢出流程必须沿用本物品的手持入口");
                if (inherited.isEmpty()) selectedBoards.add(ground);
            }
        }
        var requested = new LinkedHashMap<Reference, String>();
        var categories = new LinkedHashMap<Reference, String>();
        for (var board : selectedBoards) {
            String id = AssetPayloads.text(board, "id", "");
            var nodes = array(board, "nodes");
            if (nodes.size() > 256) throw invalid("画板超过 256 张卡片");
            var nodeIds = new java.util.HashSet<String>();
            for (var value : nodes) {
                if (!value.isJsonObject()) throw invalid("卡片格式无效");
                var node = value.getAsJsonObject();
                String nodeId = AssetPayloads.text(node, "id", "");
                requireIdentifier(nodeId, "卡片");
                if (!nodeIds.add(nodeId)) throw invalid("卡片身份重复");
                if (AssetPayloads.text(node, "type", "").equals("object") && node.has("props")) {
                    var props = object(node, "props");
                    var properties=new ArrayList<>(List.of("textureAsset", "modelAsset","handTextureAsset","handModelAsset","groundTextureAsset","groundModelAsset"));
                    for(String layer:new java.util.TreeSet<>(com.reality.core.creator.appearance.NativeEntityLayers.KEYS))properties.add("layerTexture_"+layer);
                    for (var property : properties) {
                        String asset = AssetPayloads.text(props, property, "");
                        addReference(requested, id, nodeId, property, asset);
                        if (!asset.isEmpty()) {
                            if(com.reality.core.creator.appearance.NativeEntityLayers.property(property)&&!AssetPayloads.text(node,"kind","").equals("entity"))throw invalid("附加层贴图只能属于生物对象");
                            String category = VisualAssetReference.categoryFor(AssetPayloads.text(node,"kind",""),ExternalAppearanceModules.modelProperty(property));
                            categories.put(new Reference(id, nodeId, property, asset), category);
                        }
                    }
                }
                if(AssetPayloads.text(node,"type","").equals("effect")&&AssetPayloads.text(node,"effect","").equals("appearance")&&AssetPayloads.text(node,"skinSource","").equals("custom")){
                    String asset=AssetPayloads.text(node,"textureAsset","");
                    if(asset.isEmpty())throw invalid("自定义玩家皮肤未选择素材");
                    addReference(requested,id,nodeId,"textureAsset",asset);
                    categories.put(new Reference(id,nodeId,"textureAsset",asset),VisualAssetReference.PLAYER_SKIN);
                }
            }
        }
        var selectedIds = selectedBoards.stream().map(b -> AssetPayloads.text(b, "id", "")).toList();
        if (requested.isEmpty()) return new AssetBundle(Map.of(), Map.of(), selectedIds);
        var library = array(studio, "assets");
        if (library.size() > MAX_ASSETS) throw invalid("素材库超过 48 份");
        var libraryIndex = new LinkedHashMap<String, JsonObject>();
        for (var value : library) {
            if (!value.isJsonObject()) throw invalid("素材记录无效");
            var asset = value.getAsJsonObject();
            String id = AssetPayloads.text(asset, "id", "");
            requireIdentifier(id, "素材");
            if (libraryIndex.put(id, asset) != null) throw invalid("素材身份重复");
        }
        var byId = new LinkedHashMap<String, PreparedAsset>();
        var byHash = new LinkedHashMap<String, PreparedAsset>();
        var references = new LinkedHashMap<Reference, String>();
        // Shared library IDs must receive the strictest requested validation regardless of node order.
        var generatedTextures = new java.util.HashSet<String>();
        categories.forEach((reference, category) -> {
                if (!VisualAssetReference.modelCategory(category)&&!VisualAssetReference.PLAYER_SKIN.equals(category)&&!VisualAssetReference.ENTITY_TEXTURE.equals(category)) {
                    for(var raw:array(index.get(reference.boardId()),"nodes")){
                        var node=raw.getAsJsonObject();
                        if(AssetPayloads.text(node,"id","").equals(reference.nodeId())&&AssetPayloads.text(ExternalAppearanceModules.contextProps(object(node,"props"),reference.property()),"modelAsset","").isEmpty())generatedTextures.add(reference.assetId());
                    }
                }
            }
            );
        long total = 0, decodedPixels = 0;
        for (var reference : requested.keySet()) {
            if(ExternalAppearanceModules.modelProperty(reference.property()))continue;
            var asset = libraryIndex.get(reference.assetId());
            if (asset == null) throw invalid("缺少引用素材：" + reference.assetId());
            if (!ExternalAppearanceModules.textureProperty(reference.property())&&!com.reality.core.creator.appearance.NativeEntityLayers.property(reference.property())) throw invalid("未知贴图引用");
            var prepared = byId.get(reference.assetId());
            if (prepared == null) {
                prepared = decodeTexture(asset, MAX_TOTAL_DECODED_PIXELS - decodedPixels, generatedTextures.contains(reference.assetId()));
                decodedPixels += (long) prepared.width() * prepared.height();
                var canonical = byHash.putIfAbsent(prepared.hash(), prepared);
                if (canonical == null) {
                    total += prepared.size();
                    if (total > MAX_TOTAL_OUTPUT_BYTES) throw invalid("规范化素材总容量超过 8 MB");
                }
                else if (prepared.generatedGeometryValidated() && !canonical.generatedGeometryValidated()) {
                    // Keep the stronger validation proof when identical pixels have different library IDs.
                    byHash.put(prepared.hash(), prepared);
                }
                else prepared = canonical;
                // Different library IDs with the same normalized image share the retained bytes.
                byId.put(reference.assetId(), prepared);
            }
            references.put(reference, prepared.hash());
            if(VisualAssetReference.PLAYER_SKIN.equals(categories.get(reference))&&(prepared.width()!=64||prepared.height()!=64))throw invalid("玩家皮肤需要 64 × 64 图片");
            if(VisualAssetReference.PLAYER_SKIN.equals(categories.get(reference))&&prepared.animation()!=null)throw invalid("玩家标准皮肤不支持动画贴图");
        }
        for(var reference:requested.keySet())if(ExternalAppearanceModules.modelProperty(reference.property())){
            var asset=libraryIndex.get(reference.assetId());
            if(asset==null)throw invalid("缺少模型："+reference.assetId());
            var board=index.get(reference.boardId());
            JsonObject node=null;
            for(var value:array(board,"nodes"))if(AssetPayloads.text(value.getAsJsonObject(),"id","").equals(reference.nodeId()))node=value.getAsJsonObject();
            var props=ExternalAppearanceModules.contextProps(object(node,"props"),reference.property());
            var texture=byId.get(AssetPayloads.text(props,"textureAsset",""));
            var mesh=GltfModelCompiler.compile(asset,props,AssetPayloads.text(node,"kind",""),texture);
            final JsonObject sourceNode = node;
            var model = prepareModel(mesh, checked -> validateModelSurface(board, sourceNode, reference, checked),
                MAX_TOTAL_DECODED_PIXELS - decodedPixels);
            decodedPixels += model.decodedPixels();
            var prepared = model.asset();
            if(byHash.putIfAbsent(prepared.hash(),prepared)==null){
                total+=prepared.size();
                if(total>MAX_TOTAL_OUTPUT_BYTES)throw invalid("规范化素材总容量超过 8 MB");
            }
            references.put(reference,prepared.hash());
        }
        return new AssetBundle(byHash, references, selectedIds, categories);
    }
    private static void validateModelSurface(JsonObject board, JsonObject node, Reference reference, PublishedMesh mesh) {
        // A pane refers to a part of this exact object's transformed mesh. It is not a
        // second asset with a default transform, and it must never bind a replaced model.
        for(var raw:array(board,"nodes")){
            var function=raw.getAsJsonObject();
            if(!AssetPayloads.text(function,"ability","").equals("peek")||!AssetPayloads.text(function,"parentId","").equals(reference.nodeId())||!function.has("peekSurface")||ExternalAppearanceModules.variant(reference.property()))continue;
            var surface=object(function,"peekSurface");
            if(!surface.keySet().equals(Set.of("mode","modelAsset","parts"))||!AssetPayloads.text(surface,"mode","").equals("model")||!reference.assetId().equals(AssetPayloads.text(surface,"modelAsset","")))throw invalid("镜片模型已更换，请重新选择镜片部件");
            var parts=mesh.parts().stream().map(PublishedMesh.Part::id).collect(java.util.stream.Collectors.toSet());
            var selectedParts=new java.util.HashSet<String>();
            for(var part:array(surface,"parts"))if(!part.isJsonPrimitive()||!part.getAsJsonPrimitive().isString()||!parts.contains(part.getAsString())||!selectedParts.add(part.getAsString()))throw invalid("镜片部件不存在或重复，请重新选择");
            if(selectedParts.isEmpty())throw invalid("尚未选择镜片部件，未自动把整个模型当作窗口");
            if(AssetPayloads.text(node,"kind","").equals("block")){
                mesh.plane(selectedParts);
                if(mesh.motion()!=null)for(int frame=0;frame<mesh.motion().frames().size();frame++)mesh.frame(frame).plane(selectedParts);
            }
        }
    }

    private static void addReference(Map<Reference, String> references, String board, String node, String property, String asset) {
        if (!asset.isEmpty()) references.put(new Reference(board, node, property, asset), asset);
    }

    private static JsonObject object(JsonObject parent, String key) {
        if (parent == null || !parent.has(key) || !parent.get(key).isJsonObject()) throw invalid("缺少对象：" + key);
        return parent.getAsJsonObject(key);
    }
    private static JsonArray array(JsonObject parent, String key) {
        if (!parent.has(key) || !parent.get(key).isJsonArray()) throw invalid("缺少数组：" + key);
        return parent.getAsJsonArray(key);
    }
    private static void requireIdentifier(String id, String kind) {
        if (id == null || id.isBlank() || id.length() > 256) throw invalid(kind + "身份无效");
    }
    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }
}
