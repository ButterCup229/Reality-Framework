package com.reality.common.creator.content;

import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalEntityCompilerTest;
import com.reality.common.creator.authoring.ExternalEntityTextureCompilerTest;

import com.reality.core.creator.content.EntityBlueprint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class EntityTextureStoreMigrationTest {
    @TempDir Path directory;

    @Test void versionFiveReadIsUnchangedAndFirstTextureSaveBacksUpExactSourceOnce() throws Exception {
        var old = ExternalContentCompiler.compile(ExternalEntityCompilerTest.document(), "entity-content").entity();
        String original = "\n  " + com.reality.common.creator.schema.CreatorJson.JSON.toJson(new EntityBlueprintStore.Catalog(5, List.of(old))) + "\r\n";
        byte[] originalBytes = original.getBytes(StandardCharsets.UTF_8); var file = directory.resolve("creator-entities.json");
        Files.write(file, originalBytes); var store = new EntityBlueprintStore(directory);
        assertEquals(5, store.catalog().format()); assertArrayEquals(originalBytes, Files.readAllBytes(file));
        assertTrue(store.find(old.id()).orElseThrow().canvas().nodes().stream().allMatch(n -> n.visualAsset() == null));
        try (var files = Files.list(directory)) { assertEquals(1, files.count(), "read creates no migration or backup files"); }

        var doc = ExternalEntityTextureCompilerTest.document(); var prepared = ExternalAssetCompiler.prepare(doc, "entity-content");
        var plan = PublishedAssetStore.plan(prepared); var committed = new PublishedAssetStore(directory.resolve("assets")).commit(prepared);
        assertEquals(plan, committed);
        var updated = ExternalContentCompiler.compile(doc, "entity-content", ExternalContentCompiler.assetReferences(prepared, committed)).entity();
        store.save(updated, old);
        var restored = new EntityBlueprintStore(directory);
        assertEquals(EntityBlueprintStore.FORMAT, restored.catalog().format()); assertEquals(updated, restored.find(old.id()).orElseThrow());
        try (var files = Files.list(directory)) {
            var backups = files.filter(p -> p.getFileName().toString().endsWith(".backup")).toList();
            assertEquals(1, backups.size()); assertTrue(backups.getFirst().getFileName().toString().startsWith("creator-entities-v5-"));
            assertArrayEquals(originalBytes, Files.readAllBytes(backups.getFirst()));
        }
        restored.save(updated, updated);
        try (var files = Files.list(directory)) { assertEquals(1, files.filter(p -> p.toString().endsWith(".backup")).count()); }
    }

    @Test void oldFormatCannotSmuggleTextureOnALaterStateAndBadSourceIsPreserved() throws Exception {
        var doc = ExternalEntityTextureCompilerTest.document();
        ExternalEntityCompilerTest.board(doc).getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("props").remove("textureAsset");
        var entity = ExternalEntityTextureCompilerTest.compile(doc);
        assertNull(entity.canvas().nodes().getFirst().visualAsset());
        assertThrows(IllegalArgumentException.class, () -> new EntityBlueprintStore.Catalog(5, List.of(entity)));
        var old = com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(new EntityBlueprintStore.Catalog(6, List.of(entity))).getAsJsonObject(); old.addProperty("format", 5);
        String original = old.toString(); var file = directory.resolve("creator-entities.json"); Files.writeString(file, original);
        assertThrows(IOException.class, () -> new EntityBlueprintStore(directory)); assertEquals(original, Files.readString(file));
        try (var files = Files.list(directory)) { assertEquals(1, files.count()); }
    }

    @Test void entityRoundTripRejectsItemBlockCategoriesAndUncontrolledResourcePaths() throws Exception {
        var entity = ExternalEntityTextureCompilerTest.compile(ExternalEntityTextureCompilerTest.document());
        String json = com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity);
        for (String category : new String[]{"item_texture", "block_texture"})
            assertThrows(RuntimeException.class, () -> com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json.replace("entity_texture", category), EntityBlueprint.class));
        var reference = entity.canvas().nodes().getFirst().visualAsset();
        assertThrows(RuntimeException.class, () -> com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json.replace(reference.resource(), "file:///C:/private/pig.png"), EntityBlueprint.class));
    }
}
