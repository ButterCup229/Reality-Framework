package com.reality.common.creator.content;
import com.reality.common.creator.schema.CreatorJson;
import com.reality.common.creator.schema.TimeConditionSchema;

import com.reality.common.creator.authoring.ExternalBlockEventTest;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalEntityCompilerTest;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.authoring.ExternalRuleCompilerTest;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.rule.ExternalRule;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.board;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.node;
import static org.junit.jupiter.api.Assertions.*;

/** Persisted envelopes, not another runtime clock test. Old records stay byte-for-byte
 * untouched on read, and mutable records back up the exact old bytes on their first save. */
class TimeConditionStoreMigrationTest {
    @TempDir Path data;
    private static final FileTime OLD_MODIFIED = FileTime.fromMillis(1_700_000_000_000L);

    private static JsonObject legacyWindow() {
        return JsonParser.parseString("""
            {"timer":{"enabled":true,"mode":"window","unit":"tick","ticks":1,
            "exit":"continue","windowStart":1200,"windowEnd":1800}}
            """).getAsJsonObject();
    }
    private static JsonObject independentWindow(boolean enabled) {
        var result = JsonParser.parseString("""
            {"window":{"enabled":true,"startTick":1200,"endTick":1800}}
            """).getAsJsonObject();
        result.getAsJsonObject("window").addProperty("enabled", enabled);
        return result;
    }
    private static JsonObject windowAndDelay() {
        var result = independentWindow(true);
        result.add("timer", JsonParser.parseString("""
            {"enabled":true,"mode":"delay","unit":"tick","ticks":20,"exit":"continue"}
            """));
        return result;
    }
    private static JsonObject itemDocument(JsonObject mounts) {
        var doc = ExternalDirectTriggerTest.document();
        node(board(doc), "trigger").add("mounts", mounts.deepCopy());
        return doc;
    }
    private static ItemBlueprint item(JsonObject mounts) {
        return ExternalDirectTriggerTest.item(itemDocument(mounts));
    }
    private static JsonObject blockDocument(JsonObject mounts) {
        var doc = ExternalBlockEventTest.document();
        var trigger = ExternalBlockEventTest.node(doc, "change");
        trigger.addProperty("event", "interact");
        trigger.remove("watchMode"); trigger.remove("watches");
        trigger.add("players", JsonParser.parseString("{\"mode\":\"user\"}"));
        trigger.add("mounts", mounts.deepCopy());
        return doc;
    }
    private static BlockBlueprint block(JsonObject mounts) {
        return ExternalBlockEventTest.block(blockDocument(mounts));
    }
    private static JsonObject entityDocument(JsonObject mounts) {
        var doc = ExternalEntityCompilerTest.eventDocument("interact", "{\"mode\":\"user\"}", "self", "add");
        node(board(doc), "event").add("mounts", mounts.deepCopy());
        return doc;
    }
    private static EntityBlueprint entity(JsonObject mounts) {
        return ExternalContentCompiler.compile(entityDocument(mounts), "entity-content").entity();
    }
    private static JsonObject ruleDocument(JsonObject mounts) {
        var doc = ExternalRuleCompilerTest.document(); var b = board(doc);
        b.addProperty("scope", "event");
        node(b, "trigger").addProperty("event", "eat");
        node(b, "trigger").add("mounts", mounts.deepCopy());
        return doc;
    }
    private static ExternalRule rule(JsonObject mounts) {
        return ExternalRuleCompiler.compile(ruleDocument(mounts), "daily").rule();
    }
    private static void periodic(JsonObject doc) {
        var trigger = node(board(doc), "trigger");
        trigger.add("events", JsonParser.parseString("[\"eat\",\"tick\"]"));
        trigger.addProperty("eventMode", "all"); trigger.addProperty("ticks", 20);
    }
    private static ItemAuthoringSourceStore.Source itemSource(JsonObject mounts) {
        var doc = itemDocument(mounts); var accepted = ExternalDirectTriggerTest.item(doc);
        return ItemAuthoringSourceStore.create(accepted.id(), doc, "direct", accepted);
    }
    private static EntityAuthoringSourceStore.Source entitySource(JsonObject mounts) {
        var doc = entityDocument(mounts); var accepted = ExternalContentCompiler.compile(doc, "entity-content").entity();
        return EntityAuthoringSourceStore.create(accepted.id(), doc, "entity-content", accepted);
    }
    private static BlockAuthoringSourceStore.Source blockSource(JsonObject mounts) {
        var doc = blockDocument(mounts); var product = ExternalContentCompiler.compile(doc, "place-test");
        return BlockAuthoringSourceStore.create(product.id(), doc, "place-test",
                product.item().placements().values().iterator().next(), Map.of());
    }
    private static BlockInstanceOverrideStore.Locator blockLocator(BlockBlueprint definition) {
        return new BlockInstanceOverrideStore.Locator(UUID.randomUUID(), "minecraft:overworld", 37,
                ExternalContentCompiler.compile(blockDocument(legacyWindow()), "place-test").id(), definition.id());
    }
    private static <T> T withFormat(T value, Class<T> type, int format) {
        var json = com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(value).getAsJsonObject(); json.addProperty("format", format);
        return com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json, type);
    }
    private static <T> void rejectsOldFormat(T current, Class<T> type, int oldFormat) {
        assertEquals(current, com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(current), type));
        // Gson wraps a record constructor rejection; also test the actual persisted JSON path.
        assertThrows(RuntimeException.class, () -> withFormat(current, type, oldFormat));
    }
    private static byte[] seed(Path file, Object value) throws Exception {
        Files.createDirectories(file.getParent());
        byte[] bytes = ("\r\n  " + com.reality.common.creator.schema.CreatorJson.JSON.toJson(value) + " \r\n").getBytes(StandardCharsets.UTF_8);
        Files.write(file, bytes); Files.setLastModifiedTime(file, OLD_MODIFIED); return bytes;
    }
    private static List<Path> backups(Path directory) throws Exception {
        try (var files = Files.list(directory)) {
            return files.filter(p -> p.getFileName().toString().endsWith(".backup")).toList();
        }
    }
    private static long jsonRecords(Path directory) throws Exception {
        try (var files = Files.newDirectoryStream(directory, "*.json")) {
            long count = 0; for (var ignored : files) count++; return count;
        }
    }
    private static void readOnly(Path file, byte[] original) throws Exception {
        assertArrayEquals(original, Files.readAllBytes(file));
        assertEquals(OLD_MODIFIED, Files.getLastModifiedTime(file), "reading must not rewrite even equivalent JSON");
        assertTrue(backups(file.getParent()).isEmpty(), "reading must not create migration backups");
    }
    private static void upgraded(Path file, byte[] original, int format) throws Exception {
        assertEquals(format, JsonParser.parseString(Files.readString(file)).getAsJsonObject().get("format").getAsInt());
        var copies = backups(file.getParent()); assertEquals(1, copies.size());
        assertArrayEquals(original, Files.readAllBytes(copies.getFirst()), "backup includes original whitespace and bytes");
        assertEquals(1, jsonRecords(file.getParent()), "backup is not a second indexed JSON record");
    }

    @Test void oldCatalogsAcceptLegacyWindowsButRejectExpandedSemantics() {
        assertDoesNotThrow(() -> new ItemBlueprintStore.Catalog(23, List.of(item(legacyWindow()))));
        assertDoesNotThrow(() -> new ExternalRuleStore.Catalog(10, 4, List.of(rule(legacyWindow()))));
        assertDoesNotThrow(() -> new EntityBlueprintStore.Catalog(6, List.of(entity(legacyWindow()))));

        var periodicItem = itemDocument(independentWindow(true)); periodic(periodicItem);
        var placed = ExternalContentCompiler.compile(blockDocument(windowAndDelay()), "place-test").item();
        for (var expanded : List.of(item(windowAndDelay()), ExternalDirectTriggerTest.item(periodicItem), placed)) {
            assertTrue(TimeConditionSchema.expanded(expanded));
            rejectsOldFormat(new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT, List.of(expanded)), ItemBlueprintStore.Catalog.class, 23);
        }
        var periodicRule = ruleDocument(independentWindow(true)); periodic(periodicRule);
        for (var expanded : List.of(rule(windowAndDelay()), ExternalRuleCompiler.compile(periodicRule, "daily").rule()))
            rejectsOldFormat(new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT, 4, List.of(expanded)), ExternalRuleStore.Catalog.class, 10);
        rejectsOldFormat(new EntityBlueprintStore.Catalog(EntityBlueprintStore.FORMAT, List.of(entity(windowAndDelay()))), EntityBlueprintStore.Catalog.class, 6);
    }

    @Test void oldPrivateRuntimeRecordsCannotHideNewTimeConditions() {
        var oldItem = item(legacyWindow()); var newItem = item(windowAndDelay());
        assertDoesNotThrow(() -> new ItemDefinitionSnapshotStore.Entry(1, ItemDefinitionSnapshotStore.fingerprint(oldItem), oldItem.id(), oldItem));
        rejectsOldFormat(new ItemDefinitionSnapshotStore.Entry(ItemDefinitionSnapshotStore.FORMAT,
                ItemDefinitionSnapshotStore.fingerprint(newItem), newItem.id(), newItem), ItemDefinitionSnapshotStore.Entry.class, 1);

        var oldBlock = block(legacyWindow()); var blockTarget = blockLocator(oldBlock);
        assertDoesNotThrow(() -> new BlockInstanceOverrideStore.Entry(1, blockTarget, 3, oldBlock));
        assertDoesNotThrow(() -> new BlockInstanceOverrideStore.Entry(1, blockTarget, 3, null));
        rejectsOldFormat(new BlockInstanceOverrideStore.Entry(BlockInstanceOverrideStore.FORMAT, blockTarget, 3, block(windowAndDelay())), BlockInstanceOverrideStore.Entry.class, 1);

        var oldEntity = entity(legacyWindow()); var entityTarget = new EntityInstanceOverrideStore.Locator(UUID.randomUUID(), oldEntity.id());
        assertDoesNotThrow(() -> new EntityInstanceOverrideStore.Entry(1, entityTarget, 3, oldEntity));
        assertDoesNotThrow(() -> new EntityInstanceOverrideStore.Entry(1, entityTarget, 3, null));
        rejectsOldFormat(new EntityInstanceOverrideStore.Entry(EntityInstanceOverrideStore.FORMAT, entityTarget, 3, entity(windowAndDelay())), EntityInstanceOverrideStore.Entry.class, 1);
    }

    @Test void authorSourcesRejectNewSyntaxUnderOldVersionEvenWhenTheWindowIsDisabled() {
        assertDoesNotThrow(() -> withFormat(itemSource(legacyWindow()), ItemAuthoringSourceStore.Source.class, 1));
        assertDoesNotThrow(() -> withFormat(entitySource(legacyWindow()), EntityAuthoringSourceStore.Source.class, 1));
        assertDoesNotThrow(() -> withFormat(blockSource(legacyWindow()), BlockAuthoringSourceStore.Source.class, 2));
        // No new runtime gate remains after compiling a disabled standalone window. The
        // source-format boundary must still preserve the author's disabled settings.
        assertFalse(TimeConditionSchema.expanded(item(independentWindow(false))));
        assertFalse(TimeConditionSchema.expanded(entity(independentWindow(false))));
        assertFalse(TimeConditionSchema.expanded(block(independentWindow(false))));
        for (var mounts : List.of(windowAndDelay(), independentWindow(false))) {
            rejectsOldFormat(itemSource(mounts), ItemAuthoringSourceStore.Source.class, 1);
            rejectsOldFormat(entitySource(mounts), EntityAuthoringSourceStore.Source.class, 1);
            rejectsOldFormat(blockSource(mounts), BlockAuthoringSourceStore.Source.class, 2);
        }
    }

    @Test void itemCatalogReadsOldBytesAndBacksThemUpOnlyOnFirstSave() throws Exception {
        var root = data.resolve("items"); var file = root.resolve("creator-items.json");
        var old = item(legacyWindow()); var next = item(windowAndDelay());
        byte[] original = seed(file, new ItemBlueprintStore.Catalog(23, List.of(old)));
        var store = new ItemBlueprintStore(root); assertEquals(old, store.find(old.id()).orElseThrow()); readOnly(file, original);
        store.save(next, old, ignored -> {}); upgraded(file, original, ItemBlueprintStore.FORMAT);
        var reopened = new ItemBlueprintStore(root); assertEquals(next, reopened.find(next.id()).orElseThrow());
        reopened.save(next, next, ignored -> {}); upgraded(file, original, ItemBlueprintStore.FORMAT);
    }

    @Test void ruleCatalogReadsOldBytesAndBacksThemUpOnlyOnFirstSave() throws Exception {
        var root = data.resolve("rules"); var file = root.resolve("external-rules.json");
        var old = rule(legacyWindow()).generation(4); var next = rule(windowAndDelay());
        byte[] original = seed(file, new ExternalRuleStore.Catalog(10, 4, List.of(old)));
        var store = new ExternalRuleStore(root); assertEquals(old, store.catalog().rules().getFirst()); readOnly(file, original);
        store.save(next); upgraded(file, original, ExternalRuleStore.FORMAT);
        var reopened = new ExternalRuleStore(root); assertEquals(next.generation(5), reopened.catalog().rules().getFirst());
        reopened.save(next.enabled(false)); upgraded(file, original, ExternalRuleStore.FORMAT);
        assertEquals(next.enabled(false).generation(6), new ExternalRuleStore(root).catalog().rules().getFirst());
    }

    @Test void entityCatalogReadsOldBytesAndBacksThemUpOnlyOnFirstSave() throws Exception {
        var root = data.resolve("entities"); var file = root.resolve("creator-entities.json");
        var old = entity(legacyWindow()); var next = entity(windowAndDelay());
        byte[] original = seed(file, new EntityBlueprintStore.Catalog(6, List.of(old)));
        var store = new EntityBlueprintStore(root); assertEquals(old, store.find(old.id()).orElseThrow()); readOnly(file, original);
        store.save(next, old); upgraded(file, original, EntityBlueprintStore.FORMAT);
        var reopened = new EntityBlueprintStore(root); assertEquals(next, reopened.find(next.id()).orElseThrow());
        reopened.save(next, next); upgraded(file, original, EntityBlueprintStore.FORMAT);
    }

    @Test void itemSourceUpgradesInPlaceWithoutIndexingItsExactBackup() throws Exception {
        var current = itemSource(legacyWindow()); var old = withFormat(current, ItemAuthoringSourceStore.Source.class, 1);
        var file = data.resolve("item-author-sources").resolve(old.key() + ".json"); byte[] original = seed(file, old);
        var store = new ItemAuthoringSourceStore(data); assertEquals(old, store.find(old.template(), old.definitionHash()).orElseThrow()); readOnly(file, original);
        store.save(old); upgraded(file, original, ItemAuthoringSourceStore.FORMAT);
        var reopened = new ItemAuthoringSourceStore(data); assertEquals(current, reopened.find(old.template(), old.definitionHash()).orElseThrow());
        reopened.save(current); upgraded(file, original, ItemAuthoringSourceStore.FORMAT);
    }

    @Test void entitySourceUpgradesInPlaceWithoutIndexingItsExactBackup() throws Exception {
        var current = entitySource(legacyWindow()); var old = withFormat(current, EntityAuthoringSourceStore.Source.class, 1);
        var file = data.resolve("entity-author-sources").resolve(old.key() + ".json"); byte[] original = seed(file, old);
        var store = new EntityAuthoringSourceStore(data); assertEquals(old, store.find(old.template(), old.hash()).orElseThrow()); readOnly(file, original);
        store.save(old); upgraded(file, original, EntityAuthoringSourceStore.FORMAT);
        var reopened = new EntityAuthoringSourceStore(data); assertEquals(current, reopened.find(old.template(), old.hash()).orElseThrow());
        reopened.save(current); upgraded(file, original, EntityAuthoringSourceStore.FORMAT);
    }

    @Test void blockSourceUpgradesInPlaceWithoutIndexingItsExactBackup() throws Exception {
        var current = blockSource(legacyWindow()); var old = withFormat(current, BlockAuthoringSourceStore.Source.class, 2);
        var file = data.resolve("block-author-sources").resolve(old.key() + ".json"); byte[] original = seed(file, old);
        var store = new BlockAuthoringSourceStore(data); assertEquals(old, store.find(old.item(), old.hash()).orElseThrow()); readOnly(file, original);
        store.save(old); upgraded(file, original, BlockAuthoringSourceStore.FORMAT);
        var reopened = new BlockAuthoringSourceStore(data); assertEquals(current, reopened.find(old.item(), old.hash()).orElseThrow());
        reopened.save(current); upgraded(file, original, BlockAuthoringSourceStore.FORMAT);
    }

    @Test void blockOverrideFirstChangeBacksUpOldRecordAndRestoreDoesNotBackUpAgain() throws Exception {
        var old = block(legacyWindow()); var next = block(windowAndDelay()); var target = blockLocator(old);
        var file = data.resolve("block-instance-overrides").resolve(target.instance() + ".json");
        var row = new BlockInstanceOverrideStore.Entry(1, target, 3, old); byte[] original = seed(file, row);
        var store = new BlockInstanceOverrideStore(data); assertEquals(row, store.find(target).orElseThrow()); readOnly(file, original);
        store.validateReplace(target, 3, next); readOnly(file, original);
        var accepted = store.replace(target, 3, next); upgraded(file, original, BlockInstanceOverrideStore.FORMAT);
        var reopened = new BlockInstanceOverrideStore(data); assertEquals(accepted, reopened.find(target).orElseThrow()); assertEquals(4, accepted.revision());
        var restored = reopened.replace(target, 4, null); upgraded(file, original, BlockInstanceOverrideStore.FORMAT);
        assertFalse(restored.overridden()); assertEquals(restored, new BlockInstanceOverrideStore(data).find(target).orElseThrow());
    }

    @Test void entityOverrideFirstChangeBacksUpOldRecordAndRestoreDoesNotBackUpAgain() throws Exception {
        var old = entity(legacyWindow()); var next = entity(windowAndDelay());
        var target = new EntityInstanceOverrideStore.Locator(UUID.randomUUID(), old.id());
        var file = data.resolve("entity-instance-overrides").resolve(target.instance() + ".json");
        var row = new EntityInstanceOverrideStore.Entry(1, target, 3, old); byte[] original = seed(file, row);
        var store = new EntityInstanceOverrideStore(data); assertEquals(row, store.find(target).orElseThrow()); readOnly(file, original);
        store.validateReplace(target, 3, next); readOnly(file, original);
        var accepted = store.replace(target, 3, next); upgraded(file, original, EntityInstanceOverrideStore.FORMAT);
        var reopened = new EntityInstanceOverrideStore(data); assertEquals(accepted, reopened.find(target).orElseThrow()); assertEquals(4, accepted.revision());
        var restored = reopened.replace(target, 4, null); upgraded(file, original, EntityInstanceOverrideStore.FORMAT);
        assertFalse(restored.overridden()); assertEquals(restored, new EntityInstanceOverrideStore(data).find(target).orElseThrow());
    }

    @Test void immutableSnapshotsKeepOldHashFileAndWriteNewSemanticsToANewRecord() throws Exception {
        var old = item(legacyWindow()); String oldHash = ItemDefinitionSnapshotStore.fingerprint(old);
        var file = data.resolve("item-definition-snapshots").resolve(oldHash + ".json");
        byte[] original = seed(file, new ItemDefinitionSnapshotStore.Entry(1, oldHash, old.id(), old));
        var store = new ItemDefinitionSnapshotStore(data); assertEquals(old, store.find(oldHash).orElseThrow()); readOnly(file, original);
        assertEquals(oldHash, store.validateSave(old)); assertEquals(oldHash, store.save(old)); readOnly(file, original);
        assertEquals(1, JsonParser.parseString(Files.readString(file)).getAsJsonObject().get("format").getAsInt(), "immutable records are not upgraded in place");

        var next = item(windowAndDelay()); String nextHash = store.save(next); assertNotEquals(oldHash, nextHash);
        var nextFile = file.resolveSibling(nextHash + ".json");
        assertEquals(ItemDefinitionSnapshotStore.FORMAT, JsonParser.parseString(Files.readString(nextFile)).getAsJsonObject().get("format").getAsInt());
        readOnly(file, original); assertEquals(2, jsonRecords(file.getParent()));
        var reopened = new ItemDefinitionSnapshotStore(data);
        assertEquals(old, reopened.find(oldHash).orElseThrow()); assertEquals(next, reopened.find(nextHash).orElseThrow()); assertEquals(2, reopened.entries().size());
    }
}
