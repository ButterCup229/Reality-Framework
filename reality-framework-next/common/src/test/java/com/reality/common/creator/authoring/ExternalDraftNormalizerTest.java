package com.reality.common.creator.authoring;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalDraftNormalizerTest {
    @Test void onlyObjectSubcardSwitchesAreRetiredOnAPrivateCopy() {
        var state = ExternalRuleCompilerTest.document();
        var board = ExternalContentCompilerTest.board(state);
        board.addProperty("enabled", false);
        board.getAsJsonArray("nodes").add(JsonParser.parseString("""
                {"id":"old-subcard","type":"function","ability":"eat","enabled":false}
                """));
        board.getAsJsonArray("nodes").add(JsonParser.parseString("""
                {"id":"clear","type":"effect","effect":"status","enabled":false}
                """));
        var original = state.deepCopy();
        var prepared = ExternalDraftNormalizer.normalize(state);
        var normalizedBoard = ExternalContentCompilerTest.board(prepared);
        assertTrue(node(normalizedBoard, "old-subcard").get("enabled").getAsBoolean());
        assertFalse(node(normalizedBoard, "clear").get("enabled").getAsBoolean());
        assertFalse(normalizedBoard.get("enabled").getAsBoolean());
        assertEquals(original, state);
        node(normalizedBoard, "root").addProperty("name", "local compiler change");
        assertEquals(original, state, "The compiler snapshot must not alias authored nodes");
    }

    private static JsonObject node(JsonObject board, String id) {
        return board.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject)
                .filter(node -> node.get("id").getAsString().equals(id)).findFirst().orElseThrow();
    }
}
