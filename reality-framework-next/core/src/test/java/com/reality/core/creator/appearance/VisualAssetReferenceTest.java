package com.reality.core.creator.appearance;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasItemProgram;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class VisualAssetReferenceTest {
    private static final String HASH = "a".repeat(64);
    private static final String RESOURCE = "reality:external/" + "b".repeat(64) + "/" + HASH + ".png";
    private static VisualAssetReference texture(String hash) {
        return new VisualAssetReference("item_texture", "reality:external/" + "b".repeat(64) + "/" + hash + ".png", hash, 16, 16);
    }
    private static CanvasItemProgram.Node object(String name, VisualAssetReference asset, List<CanvasItemProgram.Edge> outputs) {
        return new CanvasItemProgram.Node(UUID.randomUUID(), name, "minecraft:apple", null, true, List.of(), 0,
                outputs, null, "same-behavior", "minecraft:bread", asset);
    }

    @Test void acceptsOnlyCanonicalPublishedItemBlockOrEntityTexturesAndBoundedDimensions() {
        assertEquals(RESOURCE, texture(HASH).resource());
        assertEquals(RESOURCE, new VisualAssetReference(VisualAssetReference.BLOCK_TEXTURE, RESOURCE, HASH, 16, 16).resource());
        assertEquals(RESOURCE, new VisualAssetReference(VisualAssetReference.ENTITY_TEXTURE, RESOURCE, HASH, 64, 32).resource());
        for (String category : List.of("entity_model", "model", ""))
            assertThrows(IllegalArgumentException.class, () -> new VisualAssetReference(category, RESOURCE, HASH, 16, 16));
        for (String path : List.of("https://example.invalid/texture.png", "reality:external/../" + HASH + ".png",
                "other:external/" + "b".repeat(64) + "/" + HASH + ".png", RESOURCE.replace(HASH, "c".repeat(64))))
            assertThrows(IllegalArgumentException.class, () -> new VisualAssetReference("item_texture", path, HASH, 16, 16));
        for (int size : List.of(0, -1, 4097))
            assertThrows(IllegalArgumentException.class, () -> new VisualAssetReference("item_texture", RESOURCE, HASH, size, 16));
        assertThrows(IllegalArgumentException.class, () -> new VisualAssetReference("item_texture", RESOURCE, HASH.toUpperCase(), 16, 16));
        assertThrows(IllegalArgumentException.class, () -> new VisualAssetReference("item_texture", RESOURCE, null, 16, 16));
    }

    @Test void resolvedSelectionPreservesTextureAndSeparateNativeHandFallback() {
        var asset = texture(HASH); var node = object("custom", asset, List.of());
        var result = new CanvasItemProgram(List.of(node)).resolve("item", "", null);
        assertEquals(asset, result.visualAsset()); assertEquals("minecraft:apple", result.appearance());
        assertEquals("minecraft:bread", result.handAppearance()); assertEquals(node.id(), result.stateId());
        var legacy = new CanvasItemProgram.Node(UUID.randomUUID(), "legacy", "minecraft:apple", null, true, List.of(), 0, List.of());
        assertNull(legacy.visualAsset()); assertEquals("minecraft:apple", legacy.handAppearance());
        assertNull(new ItemBlueprint.Resolved(null, "legacy", "item", "minecraft:apple", "", ItemBlueprint.Capabilities.empty(), List.of()).visualAsset());
    }

    @Test void differentAssetsWithEqualPriorityFailClosedEvenWhenNativeAppearanceMatches() {
        var asset = texture(HASH);
        var root = object("root", asset, List.of(new CanvasItemProgram.Edge(1, true), new CanvasItemProgram.Edge(2, true)));
        var first = object("first", asset, List.of()); var second = object("second", texture("c".repeat(64)), List.of());
        var conflict = new CanvasItemProgram(List.of(root, first, second)).resolve("item", "", null);
        assertEquals("条件冲突", conflict.stateName()); assertNull(conflict.stateId()); assertNull(conflict.visualAsset());
        assertEquals(ItemBlueprint.Capabilities.empty(), conflict.capabilities());
        assertNotNull(new CanvasItemProgram(List.of(root, first, object("same", asset, List.of()))).resolve("item", "", null).visualAsset());
    }

    @Test void textureCannotBeSmuggledIntoCheckOrWrongDomainContracts() {
        var asset = texture(HASH);
        assertThrows(IllegalArgumentException.class, () -> new CanvasItemProgram.Node(UUID.randomUUID(), "check", null,
                null, true, List.of(), 0, List.of(), null, null, null, asset));
        var canvas = new CanvasItemProgram(List.of(object("item", asset, List.of())));
        assertThrows(IllegalArgumentException.class, () -> new BlockBlueprint(UUID.randomUUID(), canvas, Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new EntityBlueprint(UUID.randomUUID(), "entity", "minecraft:apple", canvas, Map.of(), Map.of()));
        var blockAsset = new VisualAssetReference(VisualAssetReference.BLOCK_TEXTURE, RESOURCE, HASH, 16, 16);
        var blockCanvas = new CanvasItemProgram(List.of(object("block", blockAsset, List.of())));
        assertEquals(blockAsset, new BlockBlueprint(UUID.randomUUID(), blockCanvas, Map.of(), Map.of()).canvas().resolve("", "", null).visualAsset());
        assertThrows(IllegalArgumentException.class, () -> new EntityBlueprint(UUID.randomUUID(), "entity", "minecraft:apple", blockCanvas, Map.of(), Map.of()));
    }

    @Test void nativeEntityTextureStaysInEntityCanvasAndCannotEnterItemOrBlockFlows() {
        var asset = new VisualAssetReference(VisualAssetReference.ENTITY_TEXTURE, RESOURCE, HASH, 64, 32);
        var node = new CanvasItemProgram.Node(UUID.randomUUID(), "pig", "minecraft:pig", null, true,
                List.of(), 0, List.of(), null, null, null, asset);
        var canvas = new CanvasItemProgram(List.of(node));
        var entity = new EntityBlueprint(UUID.randomUUID(), "entity", "minecraft:pig", canvas,
                Map.of(node.id(), EntityBlueprint.Properties.defaults()), Map.of());
        assertEquals(asset, entity.canvas().resolve("", "", null).visualAsset());
        assertEquals(EntityBlueprint.SharedBody.inherit(), entity.sharedBody());
        assertThrows(IllegalArgumentException.class, () -> new BlockBlueprint(UUID.randomUUID(), canvas, Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new ItemBlueprint(UUID.randomUUID(), "item", "minecraft:apple", "",
                ItemBlueprint.Capabilities.empty(), List.of(), Map.of(), Map.of(), canvas));
        assertThrows(IllegalArgumentException.class, () -> new ItemBlueprint(UUID.randomUUID(), "item", "minecraft:apple", "",
                ItemBlueprint.Capabilities.empty(), List.of(), Map.of(), Map.of(), null, List.of(), Map.of(), canvas));
    }
}
