package com.reality.neoforge.client.resource;
import com.reality.common.creator.assets.AssetPayloads;

import com.reality.core.creator.appearance.VisualAssetReference;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** Off-thread PNG preparation. Current usage has priority at every budget boundary,
 * including compressed bytes; resident-only images may use the remaining capacity. */
final class PublishedAssetPreparation {
    static final long MAX_BYTES = 32L * 1024 * 1024;

    static Map<VisualAssetReference, byte[]> prepare(Collection<VisualAssetReference> references,
            Collection<VisualAssetReference> active, Function<VisualAssetReference, Optional<byte[]>> read,
            BiConsumer<VisualAssetReference, String> unavailable) {
        return prepare(references, active, read,
                (ref, data) -> {
                    if(!AssetPayloads.sha256(data).equals(ref.hash()))throw new IllegalArgumentException("素材内容哈希不符");
                    if(ref.model()){
                        var mesh=com.reality.common.creator.assets.PublishedMesh.decode(data);
                        long pixels=mesh.materials().stream().mapToLong(m->(long)m.width()*m.height()).sum();
                        if(ref.width()!=4096||ref.height()!=Math.max(1,(pixels+4095)/4096))throw new IllegalArgumentException("模型纹理预算不符");
                    }else{
                        AssetPayloads.validatePublishedItemPng(data, ref.width(), ref.height());
                        if(!Objects.equals(ref.animation(),com.reality.common.creator.assets.TextureAnimationPng.read(data,ref.width(),ref.height())))throw new IllegalArgumentException("动画与发布引用不一致");
                    }
                },
                unavailable, MAX_BYTES);
    }

    static Map<VisualAssetReference, byte[]> prepare(Collection<VisualAssetReference> references,
            Collection<VisualAssetReference> active, Function<VisualAssetReference, Optional<byte[]>> read,
            BiConsumer<VisualAssetReference, byte[]> validate,
            BiConsumer<VisualAssetReference, String> unavailable, long byteLimit) {
        var activeKeys = PublishedAssetResidency.keys(active);
        var ordered = references.stream().sorted(Comparator
                .comparing((VisualAssetReference ref) -> !activeKeys.contains(PublishedAssetResidency.Key.of(ref)))
                .thenComparing(VisualAssetReference::hash).thenComparing(VisualAssetReference::category)
                .thenComparing(VisualAssetReference::resource)).toList();
        var textures = new LinkedHashMap<VisualAssetReference, byte[]>();
        var byHash = new HashMap<String, byte[]>();
        var dimensions = new HashMap<String, VisualAssetReference>();
        long bytes = 0, pixels = 0;
        for (var ref : ordered) {
            try {
                var reused = byHash.get(ref.hash());
                if (reused != null) {
                    var dimension = dimensions.get(ref.hash());
                    if (dimension.width() != ref.width() || dimension.height() != ref.height()||!Objects.equals(dimension.animation(),ref.animation()))
                        throw new IllegalArgumentException("相同贴图哈希包含冲突尺寸");
                    textures.put(ref, reused);
                    continue;
                }
                long area = (long) ref.width() * ref.height();
                if (byHash.size() >= com.reality.common.creator.assets.VisualAssetBudget.MAX_VISUAL_ASSETS
                        || pixels + area > com.reality.common.creator.assets.VisualAssetBudget.MAX_VISUAL_ASSET_PIXELS)
                    throw new IllegalArgumentException("纹理图集容量超限");
                var data = read.apply(ref).orElseThrow(() -> new IllegalArgumentException("缓存暂不可读"));
                if (bytes + data.length > byteLimit) throw new IllegalArgumentException("纹理内存容量超限");
                validate.accept(ref, data);
                textures.put(ref, data);
                byHash.put(ref.hash(), data);
                dimensions.put(ref.hash(), ref);
                bytes += data.length;
                pixels += area;
            } catch (RuntimeException error) {
                unavailable.accept(ref, error.getMessage());
            }
        }
        return Map.copyOf(textures);
    }

    private PublishedAssetPreparation() {}
}
