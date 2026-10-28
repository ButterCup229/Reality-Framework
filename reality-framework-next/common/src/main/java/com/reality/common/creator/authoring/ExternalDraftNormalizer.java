package com.reality.common.creator.authoring;

import com.google.gson.JsonObject;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.text;

/**
 * Shared preparation of an editor draft for all three compiler entry points.
 * Owns one private copy; each pass only mutates that copy, in the order below.
 * No permission checks, world access, publication or persistence happen here.
 */
final class ExternalDraftNormalizer {
    private ExternalDraftNormalizer() {}

    static JsonObject normalize(JsonObject authored) {
        JsonObject prepared = authored.deepCopy();
        var boards = prepared.getAsJsonObject("privateContent")
                .getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");

        for (var raw : boards) {
            JsonObject board = raw.getAsJsonObject();
            if (!board.has("nodes") || !board.has("edges")) continue;

            ExternalTriggerQuota.board(board);
            normalizeObjectSubcards(board);
            ExternalEmptyTriggerDrafts.prune(board);
            // Freeze media host identity before later passes create or rename nodes.
            ExternalMediaActions.board(board);
            ExternalCheckIdentity.board(board);
            ExternalScreenEffects.board(board);
            ExternalRandomOutputs.board(board);
        }
        return prepared;
    }

    private static void normalizeObjectSubcards(JsonObject board) {
        for (var raw : board.getAsJsonArray("nodes")) {
            JsonObject node = raw.getAsJsonObject();
            // Object subcards are present-or-absent. effect.enabled remains an action.
            if (text(node, "type", "").equals("function")) node.addProperty("enabled", true);
        }
    }
}
