package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetBundle;
import com.reality.common.creator.content.EntityAuthoringSourceStore;


import com.google.gson.*;
import com.reality.core.creator.appearance.VisualAssetReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalEntityCompilerTest.board;
import static org.junit.jupiter.api.Assertions.*;

class EntityAuthoringSourceStoreTest {
    @TempDir Path data;
    private static EntityAuthoringSourceStore.Source source(JsonObject document) {
        var accepted = ExternalContentCompiler.compile(document, "entity-content").entity();
        return EntityAuthoringSourceStore.create(accepted.id(), document, "entity-content", accepted, Map.of());
    }
    private Path file(EntityAuthoringSourceStore.Source source) {
        return data.resolve("entity-author-sources").resolve(source.template() + "-" + source.hash() + ".json");
    }
    private static JsonObject studio(JsonObject doc) { return doc.getAsJsonObject("privateContent").getAsJsonObject("studio"); }

    @Test void onlySelectedFullBoardAndUsedVariablesSurviveWithDefensiveCopiesAndReadonlyReload() throws Exception {
        var doc = ExternalEntityCompilerTest.eventDocument("interact", "{\"mode\":\"user\"}", "self", "add");
        board(doc).getAsJsonArray("nodes").get(0).getAsJsonObject().addProperty("x", 123);
        studio(doc).getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"private:unused\",\"domain\":\"player\",\"initial\":999}"));
        var unrelated = board(doc).deepCopy(); unrelated.addProperty("id", "unrelated"); unrelated.addProperty("name", "PRIVATE_OTHER_BOARD");
        studio(doc).getAsJsonObject("canvas").getAsJsonArray("boards").add(unrelated);
        studio(doc).add("assets", JsonParser.parseString("[{\"id\":\"unused-model\",\"kind\":\"model\",\"data\":\"PRIVATE_UNUSED_ASSET\"}]"));
        studio(doc).addProperty("selectedTab", "PRIVATE_UI_STATE"); doc.getAsJsonObject("privateContent").addProperty("secret", "PRIVATE_HOLDER_VALUES");
        var before = doc.deepCopy(); var row = source(doc);
        assertEquals(before, doc); assertEquals(1, studio(row.document()).getAsJsonObject("canvas").getAsJsonArray("boards").size());
        var expectedBoard=board(doc).deepCopy();expectedBoard.addProperty("kind","entity");
        assertEquals(expectedBoard, board(row.document())); assertEquals(2, studio(row.document()).getAsJsonArray("variables").size());
        assertEquals(0, studio(row.document()).getAsJsonArray("assets").size()); assertFalse(row.document().toString().contains("PRIVATE_"));
        assertFalse(row.document().toString().contains("private:unused"));
        assertEquals(1, ExternalContentCompiler.compile(row.document(), row.board()).entity().events().size());
        var copy = row.document(); board(copy).addProperty("name", "changed elsewhere"); assertNotEquals(board(copy), board(row.document()));
        var store = new EntityAuthoringSourceStore(data); assertFalse(Files.exists(file(row).getParent())); store.save(row);
        byte[] original = Files.readAllBytes(file(row));
        assertEquals(row, new EntityAuthoringSourceStore(data).find(row.template(), row.hash()).orElseThrow());
        assertArrayEquals(original, Files.readAllBytes(file(row))); assertTrue(store.find(UUID.randomUUID(), row.hash()).isEmpty());
    }

    @Test void rawVariableIdsStayEditableAndFingerprintIsIndependentOfMapIterationOrder() {
        var doc = JsonParser.parseString(ExternalEntityCompilerTest.document().toString().replace("entityqa:charge", "entity.charge")).getAsJsonObject();
        var row = source(doc); assertTrue(board(row.document()).getAsJsonObject("values").has("entity.charge"));
        assertEquals("entity.charge", studio(row.document()).getAsJsonArray("variables").get(1).getAsJsonObject().get("id").getAsString());
        var accepted = ExternalContentCompiler.compile(row.document(), row.board()).entity();
        var reverse = new LinkedHashMap<UUID, com.reality.core.creator.content.EntityBlueprint.Properties>();
        accepted.properties().entrySet().stream().sorted(Map.Entry.<UUID, com.reality.core.creator.content.EntityBlueprint.Properties>comparingByKey().reversed()).forEach(e -> reverse.put(e.getKey(), e.getValue()));
        var same = new com.reality.core.creator.content.EntityBlueprint(accepted.id(), accepted.name(), accepted.baseType(), accepted.canvas(), reverse, accepted.initialValues(), accepted.events(), accepted.sharedBody());
        assertEquals(EntityAuthoringSourceStore.fingerprint(accepted), EntityAuthoringSourceStore.fingerprint(same));
    }

    @Test void staleBoardKindIsNormalizedWithoutChangingItsAcceptedEntityDefinition(){
        var doc=ExternalEntityCompilerTest.document();board(doc).addProperty("kind","item");
        var accepted=ExternalContentCompiler.compile(doc,"entity-content").entity();var row=source(doc);
        assertEquals("entity",board(row.document()).get("kind").getAsString());
        assertEquals("item",board(doc).get("kind").getAsString());
        assertEquals(accepted,ExternalContentCompiler.compile(row.document(),row.board()).entity());
    }

    @Test void reorderingAuthoredPropertiesProducesCanonicalSignaturesForFreshJvmReloads() {
        var doc = ExternalEntityCompilerTest.document();
        var first = ExternalContentCompiler.compile(doc, "entity-content").entity();
        var reordered = sorted(doc, true).getAsJsonObject();
        var second = ExternalContentCompiler.compile(reordered, "entity-content").entity();
        assertEquals(first, second); assertEquals(EntityAuthoringSourceStore.fingerprint(first), EntityAuthoringSourceStore.fingerprint(second));
        for (var node : first.canvas().nodes()) if (node.object()) {
            var semantic = new JsonObject(); semantic.add("properties", com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(first.properties().get(node.id()))); semantic.add("events", new JsonArray());
            // A fresh JVM may reverse immutable-map iteration. Pin the canonical JSON contract,
            // not the current process's properties.toString(), without launching a second JVM here.
            assertEquals(ExternalCanvasCompiler.fingerprint(sorted(semantic, false).toString()), node.behaviorSignature());
        }
    }
    private static JsonElement sorted(JsonElement value, boolean reverse) {
        if (value.isJsonObject()) {
            var result = new JsonObject(); var keys = new ArrayList<>(value.getAsJsonObject().keySet()); keys.sort(reverse ? Comparator.reverseOrder() : Comparator.naturalOrder());
            keys.forEach(key -> result.add(key, sorted(value.getAsJsonObject().get(key), reverse))); return result;
        }
        if (value.isJsonArray()) { var result = new JsonArray(); value.getAsJsonArray().forEach(v -> result.add(sorted(v, reverse))); return result; }
        return value.deepCopy();
    }

    @Test void modifiedDraftWrongTemplateAndUnrelatedRecordsCannotClaimAcceptedSource() {
        var doc = ExternalEntityCompilerTest.document(); var accepted = ExternalContentCompiler.compile(doc, "entity-content").entity(); var row = source(doc);
        assertThrows(IllegalArgumentException.class, () -> EntityAuthoringSourceStore.create(UUID.randomUUID(), doc, "entity-content", accepted));
        board(doc).getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("props").addProperty("appearance", "minecraft:cow");
        assertThrows(IllegalArgumentException.class, () -> EntityAuthoringSourceStore.create(accepted.id(), doc, "entity-content", accepted));
        assertThrows(IllegalArgumentException.class, () -> new EntityAuthoringSourceStore.Source(1, row.template(), row.hash(), row.board(), doc));
        var otherBoard = row.document(); studio(otherBoard).getAsJsonObject("canvas").getAsJsonArray("boards").add(board(otherBoard).deepCopy());
        assertThrows(IllegalArgumentException.class, () -> new EntityAuthoringSourceStore.Source(1, row.template(), row.hash(), row.board(), otherBoard));
        var otherVariable = row.document(); studio(otherVariable).getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"private:unused\",\"domain\":\"player\",\"initial\":3}"));
        assertThrows(IllegalArgumentException.class, () -> new EntityAuthoringSourceStore.Source(1, row.template(), row.hash(), row.board(), otherVariable));
        var otherAsset = row.document(); studio(otherAsset).getAsJsonArray("assets").add(JsonParser.parseString("{\"id\":\"unused\",\"kind\":\"texture\",\"data\":\"not an image\"}"));
        assertThrows(IllegalArgumentException.class, () -> new EntityAuthoringSourceStore.Source(1, row.template(), row.hash(), row.board(), otherAsset));
        var otherData = row.document(); otherData.addProperty("privateSnapshot", 123);
        assertThrows(IllegalArgumentException.class, () -> new EntityAuthoringSourceStore.Source(1, row.template(), row.hash(), row.board(), otherData));
        assertThrows(IllegalArgumentException.class, () -> new EntityAuthoringSourceStore.Source(999, row.template(), row.hash(), row.board(), row.document()));
    }

    @Test void exactAcceptedTextureAddressesAndEmbeddedPixelsRoundTripWithoutReplanning() throws Exception {
        var doc = ExternalEntityTextureCompilerTest.document(); var planned = ExternalEntityTextureCompilerTest.bindings(doc);
        var acceptedBindings = new LinkedHashMap<AssetBundle.Reference, VisualAssetReference>();
        planned.forEach((key, texture) -> acceptedBindings.put(key, new VisualAssetReference(VisualAssetReference.ENTITY_TEXTURE,
                "reality:external/" + "c".repeat(64) + "/" + texture.hash() + ".png", texture.hash(), texture.width(), texture.height())));
        var accepted = ExternalContentCompiler.compile(doc, "entity-content", acceptedBindings).entity(); var before = doc.deepCopy();
        var row = EntityAuthoringSourceStore.create(accepted.id(), doc, "entity-content", accepted, acceptedBindings);
        assertEquals(before, doc); assertEquals(2, row.textures().size()); assertEquals(2, studio(row.document()).getAsJsonArray("assets").size());
        assertEquals(Set.copyOf(acceptedBindings.values()), row.textures().stream().map(EntityAuthoringSourceStore.TextureBinding::asset).collect(java.util.stream.Collectors.toSet()));
        assertNotEquals(Set.copyOf(planned.values()), Set.copyOf(acceptedBindings.values()));
        var store = new EntityAuthoringSourceStore(data); store.save(row);
        var restored = new EntityAuthoringSourceStore(data).find(row.template(), row.hash()).orElseThrow(); assertEquals(row, restored);
        var refs = new HashMap<AssetBundle.Reference, VisualAssetReference>(); restored.textures().forEach(t -> refs.put(t.source(), t.asset()));
        assertEquals(accepted, ExternalContentCompiler.compile(restored.document(), row.board(), refs).entity());
        assertThrows(IllegalArgumentException.class, () -> new EntityAuthoringSourceStore.Source(1, row.template(), row.hash(), row.board(), row.document()));
        assertThrows(IllegalArgumentException.class, () -> new EntityAuthoringSourceStore.Source(1, row.template(), row.hash(), row.board(), row.document(), List.of(row.textures().getFirst(), row.textures().getFirst())));
        var corrupt = row.document(); studio(corrupt).getAsJsonArray("assets").get(0).getAsJsonObject().addProperty("data", "data:image/png;base64,AAAA");
        assertThrows(IllegalArgumentException.class, () -> new EntityAuthoringSourceStore.Source(1, row.template(), row.hash(), row.board(), corrupt, row.textures()));
        var replanned = planned.entrySet().stream().map(e -> new EntityAuthoringSourceStore.TextureBinding(e.getKey(), e.getValue())).toList();
        assertThrows(IllegalArgumentException.class, () -> new EntityAuthoringSourceStore.Source(1, row.template(), row.hash(), row.board(), row.document(), replanned));
        var first = row.textures().getFirst(); var t = first.asset();
        assertThrows(IllegalArgumentException.class, () -> new EntityAuthoringSourceStore.TextureBinding(first.source(), new VisualAssetReference(VisualAssetReference.ITEM_TEXTURE, t.resource(), t.hash(), t.width(), t.height())));
    }

    @Test void byteBudgetAndUnsafeDestinationFailWithoutReplacingKnownSource() throws Exception {
        var row = source(ExternalEntityCompilerTest.document()); var store = new EntityAuthoringSourceStore(data); store.save(row);
        byte[] original = Files.readAllBytes(file(row)); var oversized = row.document(); board(oversized).addProperty("note", "x".repeat(EntityAuthoringSourceStore.MAX_RECORD_BYTES));
        var tooLarge = new EntityAuthoringSourceStore.Source(1, row.template(), row.hash(), row.board(), oversized);
        assertThrows(IllegalStateException.class, () -> store.save(tooLarge)); assertArrayEquals(original, Files.readAllBytes(file(row)));
        assertEquals(row, store.find(row.template(), row.hash()).orElseThrow());
        var backup = file(row).resolveSibling("original.backup"); Files.move(file(row), backup); Files.createDirectory(file(row));
        assertThrows(IOException.class, () -> store.save(row)); assertArrayEquals(original, Files.readAllBytes(backup));
        assertEquals(row, store.find(row.template(), row.hash()).orElseThrow());
    }

    @Test void corruptedSourceAndFilenameMismatchArePreservedWithoutGuessingTheTemplate() throws Exception {
        var row = source(ExternalEntityCompilerTest.document()); var store = new EntityAuthoringSourceStore(data); store.save(row);
        byte[] original = Files.readAllBytes(file(row)); Files.writeString(file(row), "{broken");
        assertThrows(IOException.class, () -> new EntityAuthoringSourceStore(data)); assertEquals("{broken", Files.readString(file(row)));
        Files.write(file(row), original); var wrong = file(row).resolveSibling(UUID.randomUUID() + "-" + row.hash() + ".json"); Files.move(file(row), wrong);
        assertThrows(IOException.class, () -> new EntityAuthoringSourceStore(data)); assertArrayEquals(original, Files.readAllBytes(wrong));
    }
}
