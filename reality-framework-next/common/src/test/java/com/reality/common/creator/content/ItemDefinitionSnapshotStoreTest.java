package com.reality.common.creator.content;
import com.reality.common.creator.assets.AssetPayloads;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalGroundCompilerTest;

import com.google.gson.*;
import com.reality.core.creator.content.ItemBlueprint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ItemDefinitionSnapshotStoreTest {
    @TempDir Path data;
    private static ItemBlueprint renamed(ItemBlueprint item) {
        return new ItemBlueprint(item.id(), "只改这一件", item.appearance(), item.description(), item.capabilities());
    }
    private Path file(String hash) { return data.resolve("item-definition-snapshots").resolve(hash + ".json"); }
    private static byte[] encoded(ItemBlueprint item) {
        return com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ItemDefinitionSnapshotStore.Entry(1,
                ItemDefinitionSnapshotStore.fingerprint(item), item.id(), item)).getBytes(StandardCharsets.UTF_8);
    }
    private static void seed(Path directory, ItemBlueprint item) throws IOException {
        Files.createDirectories(directory);
        Files.write(directory.resolve(ItemDefinitionSnapshotStore.fingerprint(item) + ".json"), encoded(item));
    }
    private static ItemBlueprint payload(int characters) {
        return new ItemBlueprint(UUID.randomUUID(), "capacity", "minecraft:apple", "",
                new ItemBlueprint.Capabilities(null, null, null, Set.of("x".repeat(characters))));
    }

    @Test void readonlyPreflightCowAndIdempotentSaveKeepOldSnapshots() throws Exception {
        var store = new ItemDefinitionSnapshotStore(data); var original = ItemBlueprint.create();
        var hash = store.validateSave(original); assertFalse(Files.exists(file(hash).getParent()));
        assertEquals(hash, store.save(original)); byte[] bytes = Files.readAllBytes(file(hash)); var modified = Files.getLastModifiedTime(file(hash));
        assertEquals(hash, store.save(original)); assertArrayEquals(bytes, Files.readAllBytes(file(hash))); assertEquals(modified, Files.getLastModifiedTime(file(hash)));
        var changed = renamed(original); var changedHash = store.save(changed); assertNotEquals(hash, changedHash); assertEquals(original.id(), changed.id());
        var restored = new ItemDefinitionSnapshotStore(data); assertEquals(original, restored.find(hash).orElseThrow()); assertEquals(changed, restored.find(changedHash).orElseThrow());
        assertArrayEquals(bytes, Files.readAllBytes(file(hash))); assertEquals(2, restored.all().size());
        assertThrows(UnsupportedOperationException.class, () -> restored.entries().clear()); assertThrows(UnsupportedOperationException.class, () -> restored.all().clear());
        try (var files = Files.list(file(hash).getParent())) { assertEquals(2, files.count()); }
    }

    @Test void canonicalFingerprintSortsObjectKeysAndSemanticSetsButNotOrderedEvents() {
        var item = new ItemBlueprint(UUID.randomUUID(), "fingerprint", "minecraft:apple", "",
                new ItemBlueprint.Capabilities(null, null, null, Set.of("use_air", "attack", "use")), List.of(), Map.of("test:z", 1d, "test:a", 2d));
        var tree = com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(item).getAsJsonObject(); var actions = new JsonArray();
        List.of("attack", "use", "use_air").forEach(actions::add); tree.getAsJsonObject("capabilities").add("actions", actions);
        assertEquals(AssetPayloads.sha256(sortKeys(tree).toString().getBytes(StandardCharsets.UTF_8)), ItemDefinitionSnapshotStore.fingerprint(item));
        var doc = ExternalGroundCompilerTest.document(); var withEvents = ExternalContentCompiler.compile(doc, "direct").item();
        var reversed = com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(withEvents).getAsJsonObject(); var events = reversed.getAsJsonArray("events");
        assertEquals(2, events.size()); var swapped = new JsonArray(); swapped.add(events.get(1)); swapped.add(events.get(0)); reversed.add("events", swapped);
        assertNotEquals(ItemDefinitionSnapshotStore.fingerprint(withEvents), ItemDefinitionSnapshotStore.fingerprint(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(reversed, ItemBlueprint.class)));
    }
    private static JsonElement sortKeys(JsonElement value) {
        if (value.isJsonObject()) { var result = new JsonObject(); new TreeSet<>(value.getAsJsonObject().keySet()).forEach(k -> result.add(k, sortKeys(value.getAsJsonObject().get(k)))); return result; }
        if (value.isJsonArray()) { var result = new JsonArray(); value.getAsJsonArray().forEach(v -> result.add(sortKeys(v))); return result; }
        return value.deepCopy();
    }

    @Test void invalidHashTemplateAndFilenameNeverOverwriteOriginalData() throws Exception {
        var item = ItemBlueprint.create(); var hash = ItemDefinitionSnapshotStore.fingerprint(item); var store = new ItemDefinitionSnapshotStore(data); store.save(item);
        for (String key : List.of("../escape", "a".repeat(63), "A".repeat(64))) assertThrows(IllegalArgumentException.class, () -> store.find(key));
        assertThrows(IllegalArgumentException.class, () -> new ItemDefinitionSnapshotStore.Entry(1, hash, UUID.randomUUID(), item));
        assertThrows(IllegalArgumentException.class, () -> new ItemDefinitionSnapshotStore.Entry(1, "0".repeat(64), item.id(), item));
        var wrongTemplate = JsonParser.parseString(new String(encoded(item), StandardCharsets.UTF_8)).getAsJsonObject(); wrongTemplate.addProperty("template", UUID.randomUUID().toString());
        Files.writeString(file(hash), wrongTemplate.toString()); assertThrows(IOException.class, () -> new ItemDefinitionSnapshotStore(data)); assertEquals(wrongTemplate.toString(), Files.readString(file(hash)));
        Files.write(file(hash), encoded(item)); var wrongFile = file("0".repeat(64)); Files.move(file(hash), wrongFile);
        assertThrows(IOException.class, () -> new ItemDefinitionSnapshotStore(data)); assertArrayEquals(encoded(item), Files.readAllBytes(wrongFile));
    }

    @Test void corruptionMalformedUtf8AndUnindexedDestinationAreNotRepairedByGuessing() throws Exception {
        var item = ItemBlueprint.create(); var hash = ItemDefinitionSnapshotStore.fingerprint(item); var store = new ItemDefinitionSnapshotStore(data);
        Files.createDirectories(file(hash).getParent()); Files.writeString(file(hash), "external file");
        assertThrows(IOException.class, () -> store.save(item)); assertEquals("external file", Files.readString(file(hash))); assertTrue(store.all().isEmpty());
        for (byte[] invalid : List.of("{broken".getBytes(StandardCharsets.UTF_8), new byte[]{(byte) 0xc3, 0x28})) {
            Files.write(file(hash), invalid); assertThrows(IOException.class, () -> new ItemDefinitionSnapshotStore(data)); assertArrayEquals(invalid, Files.readAllBytes(file(hash)));
        }
    }

    @Test void recordAndTotalByteBudgetsRejectWithoutPruning() throws Exception {
        var empty = new ItemDefinitionSnapshotStore(data); var tooLarge = payload(ItemDefinitionSnapshotStore.MAX_RECORD_BYTES);
        assertThrows(IllegalStateException.class, () -> empty.validateSave(tooLarge)); assertThrows(IllegalStateException.class, () -> empty.save(tooLarge)); assertFalse(Files.exists(data.resolve("item-definition-snapshots")));
        Path root = data.resolve("item-definition-snapshots"); var nearLimit = payload(180_000); int rowBytes = encoded(nearLimit).length;
        int count = ItemDefinitionSnapshotStore.MAX_TOTAL_BYTES / rowBytes;
        for (int i = 0; i < count; i++) seed(root, payload(180_000));
        var full = new ItemDefinitionSnapshotStore(data); var overflow = payload(180_000);
        assertThrows(IllegalStateException.class, () -> full.validateSave(overflow)); assertEquals(count, full.all().size());
        try (var files = Files.list(root)) { assertEquals(count, files.count()); }
        seed(root, overflow); assertThrows(IOException.class, () -> new ItemDefinitionSnapshotStore(data)); assertTrue(Files.exists(file(ItemDefinitionSnapshotStore.fingerprint(overflow))));
    }

    @Test void entryLimitRejectsNewSnapshotsButAllowsExistingOnes() throws Exception {
        Path root = data.resolve("item-definition-snapshots"); ItemBlueprint first = ItemBlueprint.create(); seed(root, first);
        // Fixture writes avoid 512 fsync/atomic-publication operations; only the relevant preflight is exercised.
        for (int i = 1; i < ItemDefinitionSnapshotStore.MAX_ENTRIES; i++) seed(root, ItemBlueprint.create());
        var full = new ItemDefinitionSnapshotStore(data); assertEquals(ItemDefinitionSnapshotStore.MAX_ENTRIES, full.all().size());
        assertEquals(ItemDefinitionSnapshotStore.fingerprint(first), full.save(first)); assertThrows(IllegalStateException.class, () -> full.validateSave(ItemBlueprint.create()));
        seed(root, ItemBlueprint.create()); assertThrows(IOException.class, () -> new ItemDefinitionSnapshotStore(data));
    }

    @Test void unsafeFilesAndLinkedParentNeverEscapeWorldData() throws Exception {
        var blocked = data.resolve("blocked"); Files.createDirectories(blocked); Files.writeString(blocked.resolve("item-definition-snapshots"), "keep");
        assertThrows(IOException.class, () -> new ItemDefinitionSnapshotStore(blocked)); assertEquals("keep", Files.readString(blocked.resolve("item-definition-snapshots")));
        var outside = Files.createDirectory(data.resolve("outside")); var link = data.resolve("linked-parent");
        try { Files.createSymbolicLink(link, outside); }
        catch (IOException | UnsupportedOperationException | SecurityException unsupported) { assumeTrue(false, "Host cannot create test symlink"); }
        assertThrows(IOException.class, () -> new ItemDefinitionSnapshotStore(link.resolve("world-data")));
        try (var files = Files.list(outside)) { assertEquals(0, files.count()); }
    }
}
