package com.reality.common.creator.authoring;
import com.reality.common.creator.rule.ExternalPlayerRuleCompilerTest;


import com.google.gson.*;
import java.util.Set;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Empty authoring rows never become runtime cards or prevent publishing. */
class ExternalEmptySubcardsTest {
    private void unchanged(JsonObject state, Function<JsonObject, Object> compile) {
        var expected = com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(compile.apply(state));
        var boards = state.getAsJsonObject("privateContent").getAsJsonObject("studio")
                .getAsJsonObject("canvas").getAsJsonArray("boards");
        for (var board : boards) for (var raw : board.getAsJsonObject().getAsJsonArray("nodes")) {
            var node = raw.getAsJsonObject();
            if (Set.of("object", "trigger", "effect").contains(node.get("type").getAsString()))
                node.add("draftChildren", JsonParser.parseString("[{\"id\":\"empty-a\"},{\"id\":\"empty-b\"}]"));
        }
        var saved = state.deepCopy();
        assertEquals(expected, com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(compile.apply(state)),
                "empty subcards must not add effects, conditions, event steps or capabilities");
        assertEquals(saved, state, "compilation must preserve unfinished authoring rows");
    }
    @Test void itemPublicationIgnoresEmptySubcards() {
        unchanged(ExternalCanvasCompilerTest.document(), d -> ExternalContentCompiler.compile(d, "conditional"));
    }
    @Test void worldRulePublicationIgnoresEmptySubcards() {
        unchanged(ExternalRuleCompilerTest.document(), d -> ExternalRuleCompiler.compile(d, "daily"));
    }
    @Test void mixedPlayerRulePublicationIgnoresEmptySubcards() {
        unchanged(ExternalPlayerRuleCompilerTest.mixed(), d -> ExternalPlayerRuleCompiler.compile(d, "sight"));
    }
    @Test void behaviorPublicationIgnoresEmptySubcards() {
        unchanged(ExternalPlayerBehaviorTest.document(), d -> ExternalPlayerBehaviorCompiler.compile(d, "behavior"));
    }
    @Test void inventoryPublicationIgnoresEmptySubcards() {
        unchanged(ExternalPlayerInventoryCompilerTest.document(), d -> ExternalPlayerInventoryCompiler.compile(d, "inventory-qa"));
    }
}
