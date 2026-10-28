package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.assets.PublishedAssetStore;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.Map;
import static com.reality.common.creator.authoring.ExternalAssetCompilerTest.asset;
import static com.reality.common.creator.authoring.ExternalAssetCompilerTest.image;
import static com.reality.common.creator.authoring.ExternalEntityCompilerTest.board;
import static com.reality.common.creator.authoring.ExternalEntityCompilerTest.context;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalEntityTextureCompilerTest {
    public static JsonObject document() throws Exception {
        var doc = ExternalEntityCompilerTest.document(); addLibrary(doc);
        board(doc).getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("props").addProperty("textureAsset", "image");
        board(doc).getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("props").addProperty("textureAsset", "other");
        return doc;
    }
    public static void addLibrary(JsonObject doc) throws Exception {
        var library = new JsonArray(); library.add(asset("image", "texture", "image/png", image("PNG")));
        library.add(asset("other", "texture", "image/jpeg", image("JPEG")));
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").add("assets", library);
    }
    public static Map<AssetBundle.Reference, VisualAssetReference> bindings(JsonObject doc) {
        var prepared = ExternalAssetCompiler.prepare(doc, "entity-content");
        return ExternalContentCompiler.assetReferences(prepared, PublishedAssetStore.plan(prepared));
    }
    public static EntityBlueprint compile(JsonObject doc) {
        return ExternalContentCompiler.compile(doc, "entity-content", bindings(doc)).entity();
    }

    @Test void textureFollowsExactEntityStageWithoutChangingNativeModelBehaviorOrDraft() throws Exception {
        var doc = document(); var original = doc.deepCopy(); var references = bindings(doc);
        var entity = ExternalContentCompiler.compile(doc, "entity-content", references).entity();
        assertEquals(original, doc); assertEquals("minecraft:pig", entity.baseType());
        var base = entity.canvas().resolve("", "", context(50, true));
        var changed = entity.canvas().resolve("", "", context(10, true));
        assertEquals(references.get(new AssetBundle.Reference("entity-content", "root", "textureAsset", "image")), base.visualAsset());
        assertEquals(references.get(new AssetBundle.Reference("entity-content", "changed", "textureAsset", "other")), changed.visualAsset());
        assertEquals("minecraft:pig", base.appearance()); assertEquals("minecraft:villager", changed.appearance());
        assertEquals(VisualAssetReference.ENTITY_TEXTURE, changed.visualAsset().category());
        assertEquals(200, entity.properties(changed).health()); assertEquals(1.5, entity.properties(changed).visual().scale());
        assertEquals("minecraft:golden_helmet", entity.properties(changed).visual().equipment().get("head"));
        assertEquals("minecraft:diamond", entity.properties(changed).drop());
        String json = com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity);
        assertEquals(entity, com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json, EntityBlueprint.class));
        assertFalse(json.contains("base64")); assertFalse(json.contains("只是名称"));
    }

    @Test void untexturedFormsStayNativeAndOldNoAssetCallIsCompatibleButNeverDropsRequestedTexture() throws Exception {
        var legacy = ExternalEntityCompilerTest.document();
        assertEquals(ExternalEntityCompiler.compile(legacy, board(legacy)), ExternalEntityCompiler.compile(legacy, board(legacy), Map.of()));
        var doc = document(); board(doc).getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("props").remove("textureAsset");
        var entity = compile(doc);
        assertNotNull(entity.canvas().resolve("", "", context(50, true)).visualAsset());
        assertNull(entity.canvas().resolve("", "", context(10, true)).visualAsset());
        assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.compile(doc, "entity-content"));
        assertThrows(IllegalArgumentException.class, () -> ExternalEntityCompiler.compile(doc, board(doc)));
    }

    @Test void wrongCategoryStaleReferencesAndModelsFailBeforePublishing() throws Exception {
        var doc = document(); var valid = bindings(doc); var original = valid.entrySet().iterator().next(); var texture = original.getValue();
        for (String category : new String[]{VisualAssetReference.ITEM_TEXTURE, VisualAssetReference.BLOCK_TEXTURE}) {
            var wrong = new HashMap<>(valid); wrong.put(original.getKey(), new VisualAssetReference(category, texture.resource(), texture.hash(), texture.width(), texture.height()));
            assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.compile(doc, "entity-content", wrong));
            assertThrows(IllegalArgumentException.class, () -> ExternalEntityCompiler.compile(doc, board(doc), wrong));
        }
        for (var stale : new AssetBundle.Reference[]{
                new AssetBundle.Reference("foreign", "root", "textureAsset", "image"),
                new AssetBundle.Reference("entity-content", "missing", "textureAsset", "image"),
                new AssetBundle.Reference("entity-content", "root", "textureAsset", "stale"),
                new AssetBundle.Reference("entity-content", "root", "modelAsset", "image")}) {
            var wrong = new HashMap<>(valid); wrong.put(stale, texture);
            assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.compile(doc, "entity-content", wrong));
        }
        board(doc).getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("props").addProperty("modelAsset", "unsupported");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ExternalContentCompiler.compile(doc, "entity-content", valid)).getMessage().contains("模型"));
    }

    @Test void identicalNativeFormsWithDifferentTexturesRemainARealSelectionConflict() throws Exception {
        var doc = JsonParser.parseString("""
            {"privateContent":{"studio":{"canvas":{"boards":[{"id":"entity-content","name":"贴图冲突","nodes":[
            {"id":"root","type":"object","kind":"entity","props":{"appearance":"minecraft:pig"}},
            {"id":"check","type":"check","priority":5,"mode":"all","conditions":[]},
            {"id":"a","type":"object","kind":"entity","props":{"appearance":"minecraft:pig","textureAsset":"image"}},
            {"id":"b","type":"object","kind":"entity","props":{"appearance":"minecraft:pig","textureAsset":"other"}}
            ],"edges":[{"from":"root","to":"check","port":"next"},{"from":"check","to":"a","port":"yes"},{"from":"check","to":"b","port":"yes"}]}]}}}}
            """).getAsJsonObject(); addLibrary(doc);
        assertNull(compile(doc).canvas().resolve("", "", null).stateId());
        board(doc).getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("props").addProperty("textureAsset", "image");
        assertNotNull(compile(doc).canvas().resolve("", "", null).stateId());
    }
}
