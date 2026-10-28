package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.assets.PublishedAssetStore;

import com.google.gson.JsonObject;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.resource.ResourceId;
import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.Map;
import static com.reality.common.creator.authoring.ExternalAssetCompilerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalVisualAssetCompilerTest {
    private static Map<AssetBundle.Reference, VisualAssetReference> bindings(JsonObject doc, String board) {
        var prepared = ExternalAssetCompiler.prepare(doc, board);
        return ExternalContentCompiler.assetReferences(prepared, PublishedAssetStore.plan(prepared));
    }
    private static JsonObject node(JsonObject board, String id) {
        for (var raw : board.getAsJsonArray("nodes")) if (raw.getAsJsonObject().get("id").getAsString().equals(id)) return raw.getAsJsonObject();
        throw new AssertionError(id);
    }
    private static void addImageLibrary(JsonObject doc) throws Exception {
        var library = new com.google.gson.JsonArray();
        library.add(asset("image", "texture", "image/png", image("PNG")));
        library.add(asset("other", "texture", "image/jpeg", image("JPEG")));
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").add("assets", library);
    }

    @Test void publishedItemTextureSurvivesCompileRoundTripAndKeepsNativeFallbackSeparate() throws Exception {
        var doc = document(image("PNG"), "image/png"); root(doc).getAsJsonObject("props").addProperty("handSkin", "minecraft:bread");
        var before = doc.deepCopy(); var assets = bindings(doc, "held");
        var product = ExternalContentCompiler.compile(doc, "held", assets); var resolved = product.item().resolve(null);
        assertEquals(assets.values().iterator().next(), resolved.visualAsset()); assertEquals("minecraft:apple", resolved.appearance());
        assertEquals("minecraft:bread", resolved.handAppearance()); assertEquals(before, doc);
        var encoded = com.reality.common.creator.schema.CreatorJson.JSON.toJson(product.item());
        assertEquals(product.item(), com.reality.common.creator.schema.CreatorJson.JSON.fromJson(encoded, ItemBlueprint.class));
        assertFalse(encoded.contains("base64")); assertFalse(encoded.contains("只是名称"));
        for (String category : new String[]{"model", "entity_texture"})
            assertThrows(RuntimeException.class, () -> com.reality.common.creator.schema.CreatorJson.JSON.fromJson(encoded.replace("item_texture", category), ItemBlueprint.class));
        String resource = resolved.visualAsset().resource();
        assertThrows(RuntimeException.class, () -> com.reality.common.creator.schema.CreatorJson.JSON.fromJson(encoded.replace(resource, "reality:external/../bad.png"), ItemBlueprint.class));
        assertThrows(RuntimeException.class, () -> com.reality.common.creator.schema.CreatorJson.JSON.fromJson(encoded.replace("\"hash\": \"" + resolved.visualAsset().hash(), "\"hash\": \"x"), ItemBlueprint.class));
    }

    @Test void exactSelectedStageTextureChangesWithConditionsAndUntexturedStageStaysNative() throws Exception {
        var doc = ExternalCanvasCompilerTest.document(); addImageLibrary(doc); var board = boards(doc).get(0).getAsJsonObject();
        node(board, "apple").getAsJsonObject("props").addProperty("textureAsset", "image");
        var refs = bindings(doc, "conditional"); var item = ExternalContentCompiler.compile(doc, "conditional", refs).item();
        var context = new ExternalCanvasCompilerTest.Context(); assertEquals(refs.values().iterator().next(), item.resolve(context).visualAsset());
        assertEquals(7, item.resolve(context).capabilities().food().nutrition());
        context.values.put("reality:player.sanity", 50d); assertEquals("minecraft:bread", item.resolve(context).appearance()); assertNull(item.resolve(context).visualAsset());
    }

    @Test void independentGroundUsesItsOwnTextureWhileInheritedGroundUsesHeldTexture() throws Exception {
        var doc = document(image("PNG"), "image/png"); addImageLibrary(doc);
        var ground = boards(doc).get(0).getAsJsonObject().deepCopy(); ground.addProperty("id", "ground"); ground.addProperty("form", "ground");
        node(ground, "root").getAsJsonObject("props").addProperty("textureAsset", "other"); boards(doc).add(ground);
        var item = ExternalContentCompiler.compile(doc, "held", bindings(doc, "held")).item();
        assertNotEquals(item.resolve(null).visualAsset(), item.resolve(null, ItemBlueprint.Form.GROUND).visualAsset());
        ground.addProperty("inheritBoardId", "held"); node(ground, "root").getAsJsonObject("props").addProperty("modelAsset", "stale-unreferenced-model");
        var inherited = ExternalContentCompiler.compile(doc, "held", bindings(doc, "held")).item();
        assertNull(inherited.ground()); assertEquals(inherited.resolve(null).visualAsset(), inherited.resolve(null, ItemBlueprint.Form.GROUND).visualAsset());
    }

    @Test void placementKeepsHeldTextureAndUsesOnlyItsExplicitPlacedStageTexture() throws Exception {
        var doc = ExternalPlacementCompilerTest.document(); addImageLibrary(doc); var board = boards(doc).get(0).getAsJsonObject();
        node(board, "root").getAsJsonObject("props").addProperty("textureAsset", "image");
        var refs = bindings(doc, "place-test"); var item = ExternalContentCompiler.compile(doc, "place-test", refs).item();
        assertEquals(refs.values().iterator().next(), item.resolve(null).visualAsset()); assertEquals(1, item.placements().size());
        assertTrue(item.placements().values().stream().flatMap(b -> b.canvas().nodes().stream()).allMatch(n -> n.visualAsset() == null));
        node(board, "block").getAsJsonObject("props").addProperty("textureAsset", "other");
        var before = doc.deepCopy(); var placedRefs = bindings(doc, "place-test");
        var textured = ExternalContentCompiler.compile(doc, "place-test", placedRefs).item();
        var flow = textured.placements().values().iterator().next();
        var low = flow.canvas().resolve("", "", new ExternalPlacementCompilerTest.Context(0));
        assertEquals(VisualAssetReference.BLOCK_TEXTURE, low.visualAsset().category());
        assertEquals(placedRefs.get(new AssetBundle.Reference("place-test", "block", "textureAsset", "other")), low.visualAsset());
        assertEquals(VisualAssetReference.ITEM_TEXTURE, textured.resolve(null).visualAsset().category());
        assertNotEquals(textured.resolve(null).visualAsset().hash(), low.visualAsset().hash());
        assertNull(flow.canvas().resolve("", "", new ExternalPlacementCompilerTest.Context(10)).visualAsset());
        assertEquals(textured, com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(textured), ItemBlueprint.class));
        assertEquals(before, doc);
        node(board, "root").getAsJsonObject("props").remove("textureAsset");
        assertNull(ExternalContentCompiler.compile(doc, "place-test", bindings(doc, "place-test")).item().resolve(null).visualAsset(),
                "placing into a textured block never makes the held item inherit that texture");
    }

    @Test void standaloneBlockDerivesOnlyItsCarrierTextureWithoutInventingExternalReferences() throws Exception {
        var doc = document(image("PNG"), "image/png");
        root(doc).addProperty("kind", "block"); root(doc).getAsJsonObject("props").addProperty("appearance", "minecraft:stone");
        var before = doc.deepCopy(); var refs = bindings(doc, "held");
        assertEquals(1, refs.size()); assertTrue(refs.keySet().stream().allMatch(r -> r.nodeId().equals("root")));
        var item = ExternalContentCompiler.compile(doc, "held", refs).item();
        assertEquals(refs.values().iterator().next(), item.resolve(null).visualAsset());
        assertEquals(VisualAssetReference.BLOCK_TEXTURE, item.resolve(null).visualAsset().category());
        assertEquals(item.resolve(null).visualAsset(), item.placements().values().iterator().next().canvas().resolve("", "", null).visualAsset());
        assertEquals(before, doc);
        var forged = new HashMap<>(refs);
        forged.put(new AssetBundle.Reference("held", "__block_carrier", "textureAsset", "image"), refs.values().iterator().next());
        assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.compile(doc, "held", forged));
    }

    @Test void blockStagesWithSameNativeModelCanSelectDifferentTexturesAndShareBytesAcrossKinds() throws Exception {
        var doc = ExternalPlacementCompilerTest.document(); addImageLibrary(doc); var board = boards(doc).get(0).getAsJsonObject();
        node(board, "root").getAsJsonObject("props").addProperty("textureAsset", "image");
        node(board, "block").getAsJsonObject("props").addProperty("textureAsset", "image");
        node(board, "changed").getAsJsonObject("props").addProperty("textureAsset", "other");
        node(board, "changed").getAsJsonObject("props").addProperty("appearance", "minecraft:stone");
        var prepared = ExternalAssetCompiler.prepare(doc, "place-test");
        assertEquals(2, prepared.assetsByHash().size()); assertEquals(3, prepared.references().size());
        var item = ExternalContentCompiler.compile(doc, "place-test", bindings(doc, "place-test")).item();
        var flow = item.placements().values().iterator().next();
        var low = flow.canvas().resolve("", "", new ExternalPlacementCompilerTest.Context(0));
        var high = flow.canvas().resolve("", "", new ExternalPlacementCompilerTest.Context(10));
        assertEquals(low.appearance(), high.appearance()); assertNotEquals(low.visualAsset(), high.visualAsset());
        assertEquals(item.resolve(null).visualAsset().hash(), low.visualAsset().hash());
        assertNotEquals(item.resolve(null).visualAsset().category(), low.visualAsset().category());
    }

    @Test void suppliedBindingsNeverAuthorizeForeignStaleModelsOrChangedObjectCategories() throws Exception {
        var doc = document(image("PNG"), "image/png"); var refs = bindings(doc, "held"); var asset = refs.values().iterator().next();
        assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.compile(doc, "held"));
        for (var reference : new AssetBundle.Reference[]{
                new AssetBundle.Reference("foreign", "root", "textureAsset", "image"),
                new AssetBundle.Reference("held", "missing-node", "textureAsset", "image"),
                new AssetBundle.Reference("held", "root", "textureAsset", "stale-image"),
                new AssetBundle.Reference("held", "root", "modelAsset", "image")})
            assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.compile(doc, "held", Map.of(reference, asset)));
        for (String kind : new String[]{"block", "entity"}) {
            var wrongKind = doc.deepCopy(); root(wrongKind).addProperty("kind", kind);
            assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.compile(wrongKind, "held", refs));
        }
        var blockCategory = new VisualAssetReference(VisualAssetReference.BLOCK_TEXTURE, asset.resource(), asset.hash(), asset.width(), asset.height());
        assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.compile(doc, "held", Map.of(refs.keySet().iterator().next(), blockCategory)));
        var model = doc.deepCopy(); root(model).getAsJsonObject("props").addProperty("modelAsset", "not-connected");
        assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.compile(model, "held", refs));
    }

    @Test void bindingAdapterRejectsIncompleteOrMisdirectedPlanAndNoAssetApiRemainsEquivalent() throws Exception {
        var doc = document(image("PNG"), "image/png"); var prepared = ExternalAssetCompiler.prepare(doc, "held"); var plan = PublishedAssetStore.plan(prepared);
        assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.assetReferences(prepared, new PublishedAssetStore.Published(plan.bundleHash(), Map.of(), plan.references())));
        assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.assetReferences(prepared, new PublishedAssetStore.Published(plan.bundleHash(), plan.assetsByHash(), Map.of())));
        var wrong = new HashMap<>(plan.references()); wrong.replaceAll((key, value) -> ResourceId.parse("reality:external/" + "f".repeat(64) + "/" + "a".repeat(64) + ".png"));
        assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.assetReferences(prepared, new PublishedAssetStore.Published(plan.bundleHash(), plan.assetsByHash(), wrong)));
        root(doc).getAsJsonObject("props").remove("textureAsset");
        assertEquals(ExternalContentCompiler.compile(doc, "held"), ExternalContentCompiler.compile(doc, "held", Map.of()));
        assertTrue(bindings(doc, "held").isEmpty());
    }
}
