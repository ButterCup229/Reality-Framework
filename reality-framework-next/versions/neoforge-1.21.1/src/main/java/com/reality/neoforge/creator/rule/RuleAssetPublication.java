package com.reality.neoforge.creator.rule;
import com.reality.common.creator.assets.AssetBundle;
import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.common.creator.schema.PlayerSkinAssetSchema;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.RealityMod;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.io.IOException;
import java.util.*;

/** Synchronous asset-budget and immutable publication step; caller retains world lifecycle ownership. */
final class RuleAssetPublication {
    private RuleAssetPublication() {
    }
    static void commit(ServerPlayer actor, MinecraftServer server, ExternalRuleStore store,
                       AssetBundle assets, UUID replacement) throws IOException {
        if (assets == null || assets.assetsByHash().isEmpty()) return;
        if (!actor.hasPermissions(2) || server != actor.getServer()) {
            throw new IllegalStateException("发布素材前权限或世界已变化");
        }
        var paths = RealityMod.getInstance().getPathProvider().resolveWorldPaths(server);
        var plan = PublishedAssetStore.plan(assets);
        var refs = ExternalContentCompiler.assetReferences(assets, plan);
        var all = new HashSet<VisualAssetReference>(refs.values());
        all.addAll(PlayerSkinAssetSchema.references(
                store.catalog().views().stream().filter(v -> !v.id().equals(replacement)).toList(),
                store.catalog().rules().stream().filter(v -> !v.id().equals(replacement)).toList()));
        all.addAll(CreatorWorkbenchService.templateVisualAssets());
        all.addAll(CreatorWorkbenchService.instanceVisualAssets());
        com.reality.common.creator.assets.VisualAssetBudget.validateVisualAssetReferences(all);
        var saved = new PublishedAssetStore(paths.assetsDir()).commit(assets);
        if (!plan.equals(saved)) throw new IOException("玩家皮肤素材发布计划变化");
        com.reality.neoforge.server.resource.NeoForgeServerResourceManager.getInstance().ensurePublished(server, refs.values());
    }
}
