package com.reality.common.creator.assets;
import java.util.*;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.common.creator.assets.AssetPayloads.PreparedAsset;
import static com.reality.common.creator.assets.AssetPayloads.*;

/** Validated publication references and payloads; contains no compiler or file IO. */
public record AssetBundle(Map<String, PreparedAsset> assetsByHash, Map<Reference, String> references,
    List<String> boardIds, Map<Reference, String> categories) {
    /** Compatibility for callers preparing only ordinary item textures. */
    public AssetBundle(Map<String, PreparedAsset> assetsByHash, Map<Reference, String> references, List<String> boardIds) {
        this(assetsByHash, references, boardIds, references.keySet().stream().collect(
            java.util.stream.Collectors.toMap(java.util.function.Function.identity(), ref -> VisualAssetReference.ITEM_TEXTURE)));
    }
    public AssetBundle {
        assetsByHash = Map.copyOf(assetsByHash);
        references = Map.copyOf(references);
        boardIds = List.copyOf(boardIds);
        categories = Map.copyOf(categories);
        if (!references.keySet().equals(categories.keySet()) || categories.values().stream().anyMatch(
            category -> !Set.of(VisualAssetReference.ITEM_TEXTURE, VisualAssetReference.BLOCK_TEXTURE, VisualAssetReference.ENTITY_TEXTURE,VisualAssetReference.PLAYER_SKIN).contains(category)&&!VisualAssetReference.modelCategory(category)))
            throw invalid("素材引用类别不完整或未支持");
        long total = 0;
        if (assetsByHash.size() > MAX_ASSETS || references.size() > 1024 || boardIds.size() > 2)
            throw invalid("素材集合超过容量");
        for (var entry : assetsByHash.entrySet()) {
            if (!entry.getKey().equals(entry.getValue().hash())) throw invalid("素材哈希与内容不一致");
            total += entry.getValue().size();
        }
        if (total > MAX_TOTAL_OUTPUT_BYTES) throw invalid("规范化素材总容量超过 8 MB");
        if (!assetsByHash.keySet().containsAll(references.values())) throw invalid("素材引用缺少已验证内容");
        if (!Set.copyOf(references.values()).equals(assetsByHash.keySet())) throw invalid("包含未引用的发布素材");
        for (var reference : references.keySet()) {
            if (!boardIds.contains(reference.boardId())) throw invalid("素材引用画板不在发布范围");
        }
        for (var entry : references.entrySet()) {
            if (VisualAssetReference.modelCategory(categories.get(entry.getKey()))
                    != (assetsByHash.get(entry.getValue()).format() == Format.MODEL)) {
                throw invalid("模型与贴图类别不一致");
            }
        }
        for (var entry : references.entrySet()) {
            if (!VisualAssetReference.modelCategory(categories.get(entry.getKey()))
                    && !VisualAssetReference.PLAYER_SKIN.equals(categories.get(entry.getKey()))
                    && !VisualAssetReference.ENTITY_TEXTURE.equals(categories.get(entry.getKey()))
                    && !assetsByHash.get(entry.getValue()).generatedGeometryValidated()
                    && references.keySet().stream().noneMatch(r -> r.boardId().equals(entry.getKey().boardId())
                        && r.nodeId().equals(entry.getKey().nodeId())
                        && r.property().equals(AssetSlots.modelForTexture(entry.getKey().property())))) {
                throw invalid("生物贴图不能改写为物品或方块类别；请按原对象重新准备发布");
            }
        }
    }
    public record Reference(String boardId, String nodeId, String property, String assetId) {
        public Reference {
            requireIdentifier(boardId, "画板");
            requireIdentifier(nodeId, "卡片");
            requireIdentifier(assetId, "素材");
            if (!Set.of("textureAsset", "modelAsset", "peekSurface.modelAsset").contains(property)&&!com.reality.core.creator.appearance.NativeEntityLayers.property(property)&&!AssetSlots.variant(property))
                throw invalid("未知素材引用位置");
        }
    }
    private static void requireIdentifier(String id, String kind) {
        if (id == null || id.isBlank() || id.length() > 256) throw invalid(kind + "身份无效");
    }
    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }
}
