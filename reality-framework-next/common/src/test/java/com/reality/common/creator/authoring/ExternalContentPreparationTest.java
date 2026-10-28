package com.reality.common.creator.authoring;

import com.reality.common.creator.assets.GltfModelCompilerTest;
import com.reality.common.creator.assets.PublishedAssetStore;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalContentPreparationTest {
    @Test void ordinaryItemKeepsIdentityAndIndependentActivation() {
        var draft = ExternalContentCompilerTest.document();
        ExternalContentCompilerTest.board(draft).addProperty("enabled", false);
        var result = assertEquivalent(draft, "board");
        assertEquals("item", result.product().kind());
        assertEquals("minecraft:dirt", result.product().appearance());
        assertTrue(result.references().isEmpty());
        assertFalse(ExternalContentCompilerTest.board(draft).get("enabled").getAsBoolean());
    }

    @Test void placementKeepsBlockStateAndInitialValues() {
        var result = assertEquivalent(ExternalPlacementCompilerTest.document(), "place-test");
        var block = result.product().item().placements().values().iterator().next();
        assertEquals(10, block.initialValues().get("place:energy"));
        assertEquals("minecraft:dirt", block.canvas().resolve("", "",
                new ExternalPlacementCompilerTest.Context(10)).appearance());
        assertEquals("minecraft:stone", block.canvas().resolve("", "",
                new ExternalPlacementCompilerTest.Context(0)).appearance());
    }

    @Test void standaloneBlockKeepsItsCarrierAndBlockProgram() {
        var draft = ExternalPlacementCompilerTest.document();
        var board = ExternalPlacementCompilerTest.board(draft);
        board.getAsJsonArray("nodes").remove(0);
        board.getAsJsonArray("nodes").remove(0);
        board.getAsJsonArray("edges").remove(0);
        board.getAsJsonArray("edges").remove(0);
        var result = assertEquivalent(draft, "place-test");
        // Standalone blocks are delivered as a placeable item carrier.
        assertEquals("item", result.product().kind());
        assertEquals(1, result.product().item().placements().size());
        var block = result.product().item().placements().values().iterator().next();
        assertEquals(10, block.initialValues().get("place:energy"));
        assertEquals("minecraft:dirt", block.canvas().resolve("", "",
                new ExternalPlacementCompilerTest.Context(10)).appearance());
    }

    @Test void entityKeepsItsOwnProgramInsteadOfAnItemSnapshot() {
        var result = assertEquivalent(ExternalEntityCompilerTest.document(), "entity-content");
        assertEquals("entity", result.product().kind());
        assertNull(result.product().item());
        assertNotNull(result.product().entity());
    }

    @Test void modelAndTextureKeepTypedBindingsAndPreparedBytes() throws Exception {
        var draft = GltfModelCompilerTest.document();
        ExternalAssetCompilerTest.root(draft).getAsJsonObject("props").remove("modelAsset");
        ExternalAppearanceModulesTest.mount(draft, "model", "{\"inventory\":\"mesh\",\"rotationY\":30}");
        ExternalAppearanceModulesTest.mount(draft, "texture", "{\"inventory\":\"image\"}");
        var result = assertEquivalent(draft, "held");
        assertTrue(result.product().item().resolve(null).visualAsset().model());
        assertFalse(result.assets().assetsByHash().isEmpty());
        assertThrows(UnsupportedOperationException.class, result.references()::clear);
        // A later editor change cannot rewrite an already prepared operation.
        var original = result.product();
        ExternalAssetCompilerTest.root(draft).getAsJsonObject("props").addProperty("appearance", "minecraft:diamond");
        assertNotEquals(original, ExternalContentPreparation.prepare(draft, "held").product());
        assertEquals(original, result.product());
    }

    @Test void missingAssetsAreRejectedWithTheSameFailureAndNoDraftMutation() {
        var draft = ExternalContentCompilerTest.document();
        ExternalContentCompilerTest.board(draft).getAsJsonArray("nodes").get(0)
                .getAsJsonObject().getAsJsonObject("props").addProperty("modelAsset", "missing");
        assertSameRejection(draft, "board");
    }

    @Test void duplicateBoardIdentityIsStillRejected() {
        var draft = ExternalContentCompilerTest.document();
        var boards = draft.getAsJsonObject("privateContent").getAsJsonObject("studio")
                .getAsJsonObject("canvas").getAsJsonArray("boards");
        boards.add(boards.get(0).deepCopy());
        assertSameRejection(draft, "board");
    }

    @Test void malformedMountIsStillRejected() {
        var draft = ExternalContentCompilerTest.document();
        ExternalAppearanceModulesTest.mount(draft, "model", "{\"inventory\":\"\"}");
        ExternalContentCompilerTest.board(draft).getAsJsonArray("edges").get(0)
                .getAsJsonObject().addProperty("mount", false);
        assertSameRejection(draft, "board");
    }

    private static ExternalContentPreparation.Prepared assertEquivalent(JsonObject draft, String boardId) {
        var before = draft.deepCopy();
        var expected = previousPreparationSequence(draft, boardId);
        var actual = ExternalContentPreparation.prepare(draft, boardId);
        assertEquals(expected.product(), actual.product());
        assertEquals(expected.assetPlan(), actual.assetPlan());
        assertEquals(expected.references(), actual.references());
        assertEquals(expected.assets().references(), actual.assets().references());
        assertEquals(expected.assets().categories(), actual.assets().categories());
        assertEquals(expected.assets().boardIds(), actual.assets().boardIds());
        assertEquals(expected.assets().assetsByHash().keySet(), actual.assets().assetsByHash().keySet());
        expected.assets().assetsByHash().forEach((hash, asset) ->
                assertArrayEquals(asset.bytes(), actual.assets().assetsByHash().get(hash).bytes()));
        assertEquals(before, draft, "Neither public entry may rewrite the authored draft");
        return actual;
    }

    private static void assertSameRejection(JsonObject draft, String boardId) {
        var before = draft.deepCopy();
        var previous = assertThrows(IllegalArgumentException.class, () -> previousPreparationSequence(draft, boardId));
        var current = assertThrows(IllegalArgumentException.class, () -> ExternalContentPreparation.prepare(draft, boardId));
        assertEquals(previous.getClass(), current.getClass());
        assertEquals(previous.getMessage(), current.getMessage());
        assertEquals(before, draft);
    }

    // The four-step sequence previously repeated in each platform entry. This is
    // an orchestration equivalence check, not an independent old compiler.
    private static ExternalContentPreparation.Prepared previousPreparationSequence(JsonObject draft, String boardId) {
        var assets = ExternalAssetCompiler.prepare(draft, boardId);
        var plan = PublishedAssetStore.plan(assets);
        var references = ExternalContentCompiler.assetReferences(assets, plan);
        var product = ExternalContentCompiler.compile(draft, boardId, references);
        return new ExternalContentPreparation.Prepared(assets, plan, references, product);
    }
}
