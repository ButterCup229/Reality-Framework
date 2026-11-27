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

    // 转换会添加／删除节点，因此先复制整个作者源；各分支不能把自己的中间态写回原草稿。
    // 阶段顺序是编译契约，尤其视听宿主身份必须在后续展开节点前确定。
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

    // 仅 function 子卡按“存在即启用”兼容旧草稿；effect.enabled 可能是给予／清除动作，不能一起归一化。
    private static void normalizeObjectSubcards(JsonObject board) {
        for (var raw : board.getAsJsonArray("nodes")) {
            JsonObject node = raw.getAsJsonObject();
            // Object subcards are present-or-absent. effect.enabled remains an action.
            if (text(node, "type", "").equals("function")) node.addProperty("enabled", true);
        }
    }
}
