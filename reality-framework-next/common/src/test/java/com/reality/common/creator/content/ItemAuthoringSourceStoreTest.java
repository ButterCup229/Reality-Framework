package com.reality.common.creator.content;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalAssetCompilerTest;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalGroundCompilerTest;
import com.reality.common.creator.authoring.ExternalPlacementCompilerTest;

import com.google.gson.*;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.board;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.node;
import static org.junit.jupiter.api.Assertions.*;

class ItemAuthoringSourceStoreTest {
    @TempDir Path data;
    private static JsonObject studio(JsonObject document) { return document.getAsJsonObject("privateContent").getAsJsonObject("studio"); }
    private static JsonArray boards(JsonObject document) { return studio(document).getAsJsonObject("canvas").getAsJsonArray("boards"); }
    private static ItemAuthoringSourceStore.Source source(JsonObject document, String id) {
        var accepted = ExternalContentCompiler.compile(document, id).item(); return ItemAuthoringSourceStore.create(accepted.id(), document, id, accepted);
    }
    private Path file(ItemAuthoringSourceStore.Source source) { return data.resolve("item-author-sources").resolve(source.template() + "-" + source.definitionHash() + ".json"); }

    @Test void independentGroundKeepsOwnerAndExactGraphWhileRemovingUnrelatedPrivateData() throws Exception {
        var doc = ExternalGroundCompilerTest.document(); board(doc).addProperty("sourceBoardId", "old-template");
        node(board(doc), "root").addProperty("x", 123); ExternalGroundCompilerTest.ground(doc).getAsJsonObject("values").addProperty("item.energy", 99);
        studio(doc).getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"private:unused\",\"domain\":\"player\",\"initial\":999}"));
        var other = board(doc).deepCopy(); other.addProperty("id", "unrelated"); other.addProperty("ownerId", "unrelated-owner"); other.addProperty("name", "PRIVATE_NEIGHBOR"); boards(doc).add(other);
        studio(doc).add("assets", JsonParser.parseString("[{\"id\":\"unused\",\"kind\":\"model\",\"data\":\"PRIVATE_ASSET\"}]"));
        studio(doc).addProperty("selectedTab", "PRIVATE_UI_STATE"); doc.getAsJsonObject("privateContent").addProperty("secret", "PRIVATE_HOLDER_VALUES");
        var before = doc.deepCopy(); var accepted = ExternalContentCompiler.compile(doc, "direct").item(); var row = source(doc, "direct");
        assertEquals(before, doc); assertEquals(2, boards(row.document()).size()); assertNotNull(accepted.ground());
        assertEquals(ItemDefinitionSnapshotStore.fingerprint(accepted), row.definitionHash()); assertEquals(accepted, ExternalContentCompiler.compile(row.document(), row.board()).item());
        assertEquals("one-item", board(row.document()).get("ownerId").getAsString()); assertEquals("one-item", ExternalGroundCompilerTest.ground(row.document()).get("ownerId").getAsString());
        assertEquals(board(doc).get("nodes"), board(row.document()).get("nodes")); assertEquals(board(doc).get("edges"), board(row.document()).get("edges"));
        assertEquals(ExternalGroundCompilerTest.ground(doc).get("nodes"), ExternalGroundCompilerTest.ground(row.document()).get("nodes"));
        assertEquals(99, ExternalGroundCompilerTest.ground(row.document()).getAsJsonObject("values").get("item.energy").getAsInt());
        assertEquals("item.energy", studio(row.document()).getAsJsonArray("variables").get(0).getAsJsonObject().get("id").getAsString());
        assertEquals(1, studio(row.document()).getAsJsonArray("variables").size()); assertEquals(0, studio(row.document()).getAsJsonArray("assets").size());
        assertFalse(row.document().toString().contains("PRIVATE_")); assertFalse(board(row.document()).has("sourceBoardId")); assertEquals("item", board(row.document()).get("kind").getAsString());
        var copy = row.document(); board(copy).addProperty("name", "not applied"); assertNotEquals(board(copy), board(row.document()));
        var store = new ItemAuthoringSourceStore(data); assertFalse(Files.exists(file(row).getParent())); store.save(row); byte[] original = Files.readAllBytes(file(row));
        assertEquals(row, new ItemAuthoringSourceStore(data).find(row.template(), row.definitionHash()).orElseThrow()); assertArrayEquals(original, Files.readAllBytes(file(row)));
        assertTrue(store.find(UUID.randomUUID(), row.definitionHash()).isEmpty());
    }

    @Test void missingGroundOwnerWrongHashOrTemplateCannotClaimAcceptedSource() {
        var doc = ExternalGroundCompilerTest.document(); var row = source(doc, "direct"); var accepted = ExternalContentCompiler.compile(doc, "direct").item();
        var withoutGround = row.document(); boards(withoutGround).remove(1);
        assertThrows(IllegalArgumentException.class, () -> new ItemAuthoringSourceStore.Source(1, row.template(), row.definitionHash(), row.board(), withoutGround));
        var withoutOwner = row.document(); board(withoutOwner).remove("ownerId");
        assertThrows(IllegalArgumentException.class, () -> new ItemAuthoringSourceStore.Source(1, row.template(), row.definitionHash(), row.board(), withoutOwner));
        assertThrows(IllegalArgumentException.class, () -> new ItemAuthoringSourceStore.Source(1, row.template(), "0".repeat(64), row.board(), row.document()));
        assertThrows(IllegalArgumentException.class, () -> new ItemAuthoringSourceStore.Source(1, UUID.randomUUID(), row.definitionHash(), row.board(), row.document()));
        assertThrows(IllegalArgumentException.class, () -> ItemAuthoringSourceStore.create(UUID.randomUUID(), doc, "direct", accepted));
        node(board(doc), "root").getAsJsonObject("props").addProperty("appearance", "minecraft:diamond");
        assertThrows(IllegalArgumentException.class, () -> ItemAuthoringSourceStore.create(accepted.id(), doc, "direct", accepted));
        var extra = row.document(); studio(extra).getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"private:unused\",\"domain\":\"player\",\"initial\":1}"));
        assertThrows(IllegalArgumentException.class, () -> new ItemAuthoringSourceStore.Source(1, row.template(), row.definitionHash(), row.board(), extra));
    }

    @Test void inheritedGroundDoesNotCopyStaleDraftAndInlinePlacementRemainsComplete() {
        var doc = ExternalGroundCompilerTest.document(); var ground = ExternalGroundCompilerTest.ground(doc); ground.addProperty("inheritBoardId", "direct");
        node(ground, "root").getAsJsonObject("props").addProperty("modelAsset", "PRIVATE_STALE_MODEL");
        var row = source(doc, "direct"); assertEquals(1, boards(row.document()).size()); assertFalse(row.document().toString().contains("PRIVATE_STALE_MODEL"));
        assertNull(ExternalContentCompiler.compile(row.document(), row.board()).item().ground());
        var placement = ExternalPlacementCompilerTest.document(); var original = placement.deepCopy(); var placedRow = source(placement, "place-test");
        assertEquals(original, placement); assertEquals(board(placement).get("nodes"), board(placedRow.document()).get("nodes")); assertEquals(board(placement).get("edges"), board(placedRow.document()).get("edges"));
        assertEquals(1, ExternalContentCompiler.compile(placedRow.document(), placedRow.board()).item().placements().size());
        var reordered = placement.deepCopy(); var originalNodes = board(reordered).getAsJsonArray("nodes"); var nodes = new JsonArray();
        nodes.add(originalNodes.get(2)); for (int i = 0; i < originalNodes.size(); i++) if (i != 2) nodes.add(originalNodes.get(i)); board(reordered).add("nodes", nodes);
        assertEquals("item", board(source(reordered, "place-test").document()).get("kind").getAsString(), "root kind follows graph ownership, not array order");
        // A standalone block root is a legitimate item carrier; do not relabel it into an item card.
        board(placement).getAsJsonArray("nodes").remove(0); board(placement).getAsJsonArray("nodes").remove(0);
        board(placement).getAsJsonArray("edges").remove(0); board(placement).getAsJsonArray("edges").remove(0);
        var blockRow = source(placement, "place-test"); assertEquals("block", board(blockRow.document()).get("kind").getAsString());
        assertEquals("block", board(blockRow.document()).getAsJsonArray("nodes").get(0).getAsJsonObject().get("kind").getAsString());
    }

    @Test void groundAndInlineBlockTexturesKeepExactAcceptedResourceAddresses() throws Exception {
        var doc = ExternalAssetCompilerTest.document(ExternalAssetCompilerTest.image("PNG"), "image/png");
        var ground = board(doc).deepCopy(); ground.addProperty("id", "ground"); ground.addProperty("form", "ground"); node(ground, "root").getAsJsonObject("props").addProperty("textureAsset", "second"); boards(doc).add(ground);
        ExternalAssetCompilerTest.assets(doc).add(ExternalAssetCompilerTest.asset("second", "texture", "image/jpeg", ExternalAssetCompilerTest.image("JPEG")));
        verifyTextures(doc, "held");
        var placed = ExternalPlacementCompilerTest.document(); var library = new JsonArray(); library.add(ExternalAssetCompilerTest.asset("block-image", "texture", "image/png", ExternalAssetCompilerTest.image("PNG"))); studio(placed).add("assets", library);
        node(board(placed), "block").getAsJsonObject("props").addProperty("textureAsset", "block-image");
        var source = verifyTextures(placed, "place-test"); assertEquals(VisualAssetReference.BLOCK_TEXTURE, source.textures().getFirst().asset().category());
    }
    private ItemAuthoringSourceStore.Source verifyTextures(JsonObject doc, String boardId) throws Exception {
        var prepared = ExternalAssetCompiler.prepare(doc, boardId); var planned = ExternalContentCompiler.assetReferences(prepared, PublishedAssetStore.plan(prepared));
        var exact = new HashMap<AssetBundle.Reference, VisualAssetReference>();
        planned.forEach((ref, asset) -> exact.put(ref, new VisualAssetReference(asset.category(), "reality:external/" + "c".repeat(64) + "/" + asset.hash() + ".png", asset.hash(), asset.width(), asset.height())));
        ItemBlueprint accepted = ExternalContentCompiler.compile(doc, boardId, exact).item(); var before = doc.deepCopy();
        var row = ItemAuthoringSourceStore.create(accepted.id(), doc, boardId, accepted, exact); assertEquals(before, doc);
        var restoredBindings = new HashMap<AssetBundle.Reference, VisualAssetReference>(); row.textures().forEach(t -> restoredBindings.put(t.source(), t.asset()));
        assertEquals(exact, restoredBindings); assertNotEquals(planned, restoredBindings); assertEquals(accepted, ExternalContentCompiler.compile(row.document(), row.board(), restoredBindings).item());
        var store = new ItemAuthoringSourceStore(data); store.save(row); assertEquals(row, new ItemAuthoringSourceStore(data).find(row.template(), row.definitionHash()).orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> new ItemAuthoringSourceStore.Source(1, row.template(), row.definitionHash(), row.board(), row.document()));
        var rebound = planned.entrySet().stream().map(e -> new ItemAuthoringSourceStore.TextureBinding(e.getKey(), e.getValue())).toList();
        assertThrows(IllegalArgumentException.class, () -> new ItemAuthoringSourceStore.Source(1, row.template(), row.definitionHash(), row.board(), row.document(), rebound));
        var brokenImage = row.document(); studio(brokenImage).getAsJsonArray("assets").get(0).getAsJsonObject().addProperty("data", "data:image/png;base64,AAAA");
        assertThrows(IllegalArgumentException.class, () -> new ItemAuthoringSourceStore.Source(1, row.template(), row.definitionHash(), row.board(), brokenImage, row.textures()));
        var first = row.textures().getFirst(); var asset = first.asset();
        assertThrows(IllegalArgumentException.class, () -> new ItemAuthoringSourceStore.TextureBinding(first.source(), new VisualAssetReference(VisualAssetReference.ENTITY_TEXTURE, asset.resource(), asset.hash(), asset.width(), asset.height())));
        return row;
    }

    @Test void rejectedLargeSourceAndUnsafeDestinationKeepAcceptedSource() throws Exception {
        var row = source(ExternalDirectTriggerTest.document(), "direct"); var store = new ItemAuthoringSourceStore(data); store.save(row); byte[] original = Files.readAllBytes(file(row));
        var oversized = row.document(); board(oversized).addProperty("note", "x".repeat(ItemAuthoringSourceStore.MAX_RECORD_BYTES));
        var tooLarge = new ItemAuthoringSourceStore.Source(1, row.template(), row.definitionHash(), row.board(), oversized);
        assertThrows(IllegalStateException.class, () -> store.save(tooLarge)); assertEquals(row, store.find(row.template(), row.definitionHash()).orElseThrow()); assertArrayEquals(original, Files.readAllBytes(file(row)));
        var backup = file(row).resolveSibling("original.backup"); Files.move(file(row), backup); Files.createDirectory(file(row));
        assertThrows(IOException.class, () -> store.save(row)); assertArrayEquals(original, Files.readAllBytes(backup)); assertEquals(row, store.find(row.template(), row.definitionHash()).orElseThrow());
    }

    @Test void badFileHashFilenameAndUtf8ArePreservedWithoutReconstruction() throws Exception {
        var row = source(ExternalDirectTriggerTest.document(), "direct"); var store = new ItemAuthoringSourceStore(data); store.save(row); byte[] original = Files.readAllBytes(file(row));
        var changed = com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(row).getAsJsonObject(); changed.addProperty("definitionHash", "0".repeat(64)); Files.writeString(file(row), changed.toString());
        assertThrows(IOException.class, () -> new ItemAuthoringSourceStore(data)); assertEquals(changed.toString(), Files.readString(file(row)));
        byte[] invalid = new byte[]{(byte) 0xc3, 0x28}; Files.write(file(row), invalid); assertThrows(IOException.class, () -> new ItemAuthoringSourceStore(data)); assertArrayEquals(invalid, Files.readAllBytes(file(row)));
        Files.write(file(row), original); var wrong = file(row).resolveSibling(UUID.randomUUID() + "-" + row.definitionHash() + ".json"); Files.move(file(row), wrong);
        assertThrows(IOException.class, () -> new ItemAuthoringSourceStore(data)); assertArrayEquals(original, Files.readAllBytes(wrong));
    }
}
