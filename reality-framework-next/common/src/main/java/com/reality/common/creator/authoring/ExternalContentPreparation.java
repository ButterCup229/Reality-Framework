package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.assets.PublishedAssetStore;

import com.google.gson.JsonObject;
import com.reality.core.creator.appearance.VisualAssetReference;
import java.util.Map;

/**
 * The shared, side-effect-free preparation path for template publication and
 * item/block/entity instance editing. The platform still owns authorization,
 * registry validation, stale-session checks and committing the prepared result.
 */
public final class ExternalContentPreparation {
    private ExternalContentPreparation() {}

    public record Prepared(
            AssetBundle assets,
            PublishedAssetStore.Published assetPlan,
            Map<AssetBundle.Reference, VisualAssetReference> references,
            ExternalContentCompiler.Product product) {
        public Prepared {
            java.util.Objects.requireNonNull(assets);
            java.util.Objects.requireNonNull(assetPlan);
            references = Map.copyOf(references);
            java.util.Objects.requireNonNull(product);
        }
    }

    public static Prepared prepare(JsonObject authored, String boardId) {
        var assets = ExternalAssetCompiler.prepare(authored, boardId);
        var plan = PublishedAssetStore.plan(assets);
        var references = ExternalContentCompiler.assetReferences(assets, plan);
        var product = ExternalContentCompiler.compile(authored, boardId, references);
        return new Prepared(assets, plan, references, product);
    }
}
