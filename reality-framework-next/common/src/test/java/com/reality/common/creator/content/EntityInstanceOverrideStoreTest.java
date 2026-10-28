package com.reality.common.creator.content;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.trigger.CanvasItemProgram;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EntityInstanceOverrideStoreTest {
    @TempDir Path data;
    private EntityInstanceOverrideStore.Locator locator() { return new EntityInstanceOverrideStore.Locator(UUID.randomUUID(), UUID.randomUUID()); }
    private static EntityBlueprint entity(UUID template, String label, List<VisualAssetReference> textures) {
        var nodes = new ArrayList<CanvasItemProgram.Node>(); var properties = new LinkedHashMap<UUID, EntityBlueprint.Properties>();
        int count = Math.max(1, textures.size());
        for (int i = 0; i < count; i++) {
            var id = UUID.randomUUID(); properties.put(id, EntityBlueprint.Properties.defaults());
            nodes.add(new CanvasItemProgram.Node(id, label, "minecraft:pig", null, true, List.of(), 0,
                    i + 1 < count ? List.of(new CanvasItemProgram.Edge(i + 1, true)) : List.of(), null, null, null,
                    textures.isEmpty() ? null : textures.get(i)));
        }
        return new EntityBlueprint(template, "独立生物", "minecraft:pig", new CanvasItemProgram(nodes), properties, Map.of("instance:own", 7d));
    }
    private static VisualAssetReference texture(int index, int width, int height) {
        String hash = String.format(Locale.ROOT, "%064x", index);
        return new VisualAssetReference(VisualAssetReference.ENTITY_TEXTURE, "reality:external/" + "b".repeat(64) + "/" + hash + ".png", hash, width, height);
    }
    private Path file(EntityInstanceOverrideStore.Locator locator) { return data.resolve("entity-instance-overrides").resolve(locator.instance() + ".json"); }

    @Test void revisionsPersistAndRestoringInheritanceRetainsABATombstone() throws Exception {
        var store = new EntityInstanceOverrideStore(data); var target = locator(); var definition = entity(target.template(), "A", List.of());
        assertEquals(0, store.revision(target)); var saved = store.replace(target, 0, definition);
        assertEquals(1, saved.revision()); assertTrue(saved.overridden()); assertEquals(definition, saved.definition());
        var reloaded = new EntityInstanceOverrideStore(data); assertEquals(saved, reloaded.find(target).orElseThrow());
        assertThrows(IllegalStateException.class, () -> reloaded.replace(target, 0, definition));
        var inherited = reloaded.replace(target, 1, null); assertEquals(2, inherited.revision()); assertFalse(inherited.overridden());
        var restarted = new EntityInstanceOverrideStore(data); assertEquals(inherited, restarted.find(target).orElseThrow());
        assertThrows(IllegalStateException.class, () -> restarted.replace(target, 0, definition));
        assertThrows(IllegalStateException.class, () -> restarted.replace(target, 1, definition));
        assertEquals(3, restarted.replace(target, 2, definition).revision());
    }

    @Test void sameTemplateInstancesStaySeparateAndNativeUUIDHasNoDimensionOrCoordinate() throws Exception {
        UUID template = UUID.randomUUID(); var a = new EntityInstanceOverrideStore.Locator(UUID.randomUUID(), template);
        var b = new EntityInstanceOverrideStore.Locator(UUID.randomUUID(), template); var store = new EntityInstanceOverrideStore(data);
        var definition = entity(template, "A 的配置", List.of()); store.replace(a, 0, definition);
        assertTrue(store.find(b).isEmpty()); store.replace(b, 0, entity(template, "B 的配置", List.of()));
        // Transfer adapters need only the same native UUID and template, not historical location.
        var afterDimensionTransfer = new EntityInstanceOverrideStore.Locator(a.instance(), template);
        assertEquals(definition, new EntityInstanceOverrideStore(data).find(afterDimensionTransfer).orElseThrow().definition());
        assertEquals(Set.of("instance", "template"), com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(a).getAsJsonObject().keySet());
        assertNotEquals(store.find(a).orElseThrow().definition(), store.find(b).orElseThrow().definition());
        var wrongTemplate = new EntityInstanceOverrideStore.Locator(a.instance(), UUID.randomUUID());
        assertThrows(IllegalStateException.class, () -> store.find(wrongTemplate));
        assertThrows(IllegalArgumentException.class, () -> store.replace(a, 1, entity(UUID.randomUUID(), "wrong", List.of())));
    }

    @Test void preflightDoesNotCreateStorageAndFailedSaveKeepsPriorRevisionAndBytes() throws Exception {
        var store = new EntityInstanceOverrideStore(data); var target = locator(); var definition = entity(target.template(), "A", List.of());
        assertEquals(1, store.validateReplace(target, 0, definition).revision());
        assertEquals(0, store.size()); assertEquals(0, store.writes()); assertFalse(Files.exists(file(target).getParent()));
        var saved = store.replace(target, 0, definition); byte[] original = Files.readAllBytes(file(target));
        var oversized = entity(target.template(), "x".repeat(EntityInstanceOverrideStore.MAX_RECORD_BYTES), List.of());
        assertThrows(IllegalStateException.class, () -> store.validateReplace(target, 1, oversized));
        assertThrows(IllegalStateException.class, () -> store.replace(target, 1, oversized));
        assertArrayEquals(original, Files.readAllBytes(file(target))); assertEquals(saved, store.find(target).orElseThrow()); assertEquals(1, store.writes());
        assertFalse(store.validateReplace(target, 1, null).overridden()); assertEquals(saved, store.find(target).orElseThrow());
        var other = locator(); Files.createDirectory(file(other));
        assertThrows(IOException.class, () -> store.replace(other, 0, entity(other.template(), "B", List.of())));
        assertEquals(1, store.size()); assertEquals(1, store.writes());
    }

    @Test void savedUnloadedInstancesCountTowardTextureBudgetAndPureRestoreExcludesOnlyOne() throws Exception {
        var store = new EntityInstanceOverrideStore(data); var a = locator(); var b = locator();
        var images = java.util.stream.IntStream.range(0, 128).mapToObj(i -> texture(i, 1, 1)).toList();
        store.replace(a, 0, entity(a.template(), "A", images)); store.replace(b, 0, entity(b.template(), "B", List.of(images.getFirst())));
        var reloaded = new EntityInstanceOverrideStore(data); assertEquals(Set.copyOf(images), reloaded.visualAssets());
        assertEquals(Set.copyOf(images), reloaded.visualAssetsAfter(b.instance(), null));
        assertEquals(Set.of(images.getFirst()), reloaded.visualAssetsAfter(a.instance(), null));
        var extra = entity(b.template(), "extra", List.of(texture(128, 1, 1))); byte[] original = Files.readAllBytes(file(b));
        assertThrows(IllegalArgumentException.class, () -> reloaded.replace(b, 1, extra));
        assertArrayEquals(original, Files.readAllBytes(file(b))); assertEquals(0, reloaded.writes());
        reloaded.replace(a, 1, null); assertEquals(2, reloaded.replace(b, 1, extra).revision());
        assertEquals(Set.of(texture(128, 1, 1)), reloaded.visualAssets());
    }

    @Test void conflictingHashDimensionsAndCombinedPixelBudgetFailWithoutWriting() throws Exception {
        var store = new EntityInstanceOverrideStore(data); var a = locator(); var b = locator(); var full = texture(1, 4096, 4096);
        store.replace(a, 0, entity(a.template(), "A", List.of(full)));
        assertThrows(IllegalArgumentException.class, () -> store.validateReplace(b, 0, entity(b.template(), "B", List.of(texture(2, 1, 1)))));
        assertThrows(IllegalArgumentException.class, () -> store.validateReplace(b, 0, entity(b.template(), "B", List.of(texture(1, 4096, 4095)))));
        assertFalse(Files.exists(file(b))); assertEquals(1, store.writes());
        var replacement = entity(a.template(), "new", List.of(texture(3, 4096, 4096)));
        assertDoesNotThrow(() -> store.validateReplace(a, 1, replacement)); assertEquals(Set.of(full), store.visualAssets());
    }

    @Test void corruptionAndWrongFilenameArePreservedInsteadOfGuessedFromTemplate() throws Exception {
        var target = locator(); var store = new EntityInstanceOverrideStore(data); store.replace(target, 0, entity(target.template(), "A", List.of()));
        byte[] valid = Files.readAllBytes(file(target)); Files.writeString(file(target), "{broken");
        assertThrows(IOException.class, () -> new EntityInstanceOverrideStore(data)); assertEquals("{broken", Files.readString(file(target)));
        Files.write(file(target), valid); var renamed = file(target).resolveSibling(UUID.randomUUID() + ".json"); Files.move(file(target), renamed);
        assertThrows(IOException.class, () -> new EntityInstanceOverrideStore(data)); assertArrayEquals(valid, Files.readAllBytes(renamed));
    }

    @Test void lookupsDoNotReadOrWriteDiskAfterStartup() throws Exception {
        var target = locator(); var store = new EntityInstanceOverrideStore(data); var saved = store.replace(target, 0, entity(target.template(), "A", List.of()));
        Files.move(file(target), file(target).resolveSibling("kept.backup"));
        for (int i = 0; i < 100; i++) assertSame(saved, store.find(target).orElseThrow()); assertEquals(1, store.writes());
    }

    @Test void redirectedParentsAreRejectedBeforeEitherEntityStoreCreatesDirectories() throws Exception {
        var outside = Files.createDirectory(data.resolve("outside")); var link = data.resolve("redirect");
        try { Files.createSymbolicLink(link, outside); }
        catch (IOException | UnsupportedOperationException | SecurityException unavailable) { org.junit.jupiter.api.Assumptions.assumeTrue(false, "Host cannot create symbolic links"); }
        var through = link.resolve("missing-data");
        assertThrows(IOException.class, () -> new EntityInstanceOverrideStore(through));
        assertThrows(IOException.class, () -> new EntityAuthoringSourceStore(through));
        assertFalse(Files.exists(outside.resolve("missing-data")));
    }
}
