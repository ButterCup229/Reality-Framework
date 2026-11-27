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

    // 这里只生成素材地址计划和内容产物，不写文件、不发布规则；发布和实例编辑共用同一准备顺序。
    // 调用方仍须在游戏提交前检查权限、会话／版本及注册表，不能把 Prepared 当作已授权结果。
    public static Prepared prepare(JsonObject authored, String boardId) {
        var assets = ExternalAssetCompiler.prepare(authored, boardId);
        var plan = PublishedAssetStore.plan(assets);
        var references = ExternalContentCompiler.assetReferences(assets, plan);
        var product = ExternalContentCompiler.compile(authored, boardId, references);
        return new Prepared(assets, plan, references, product);
    }
}
