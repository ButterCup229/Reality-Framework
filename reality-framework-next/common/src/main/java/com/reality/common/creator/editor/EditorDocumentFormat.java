package com.reality.common.creator.editor;

import com.google.gson.JsonObject;

/** Current draft envelope. Graph semantics are validated by the relevant publish compiler. */
public final class EditorDocumentFormat {
    public static final int VERSION = 4;
    public static final int CANVAS_SCHEMA = 1;
    public static final String FILE_NAME = "external-editor-v4-draft.json";

    private EditorDocumentFormat() {}

    public static void requireCurrent(JsonObject state) {
        try {
            var studio = state.getAsJsonObject("privateContent").getAsJsonObject("studio");
            var canvas = studio.getAsJsonObject("canvas");
            if (!version(studio, "version", VERSION) || !version(canvas, "schemaVersion", CANVAS_SCHEMA)
                    || !canvas.has("boards") || !canvas.get("boards").isJsonArray()) {
                throw new IllegalArgumentException("草稿格式不匹配");
            }
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("只接受当前创作室 v4 草稿；旧格式不会转换或覆盖，请新建项目", error);
        }
    }

    private static boolean version(JsonObject owner, String key, int expected) {
        var value = owner.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                && value.getAsBigDecimal().compareTo(java.math.BigDecimal.valueOf(expected)) == 0;
    }
}
