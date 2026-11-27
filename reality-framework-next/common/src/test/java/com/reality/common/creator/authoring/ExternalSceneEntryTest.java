package com.reality.common.creator.authoring;

import com.google.gson.JsonObject;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.schema.CreatorJson;
import com.reality.core.creator.media.CanvasMediaAction;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ExternalSceneEntryTest {
    private static JsonObject scene() {
        var node = new JsonObject();
        node.addProperty("effect", "scene_entry");
        node.addProperty("sceneAnimation", "clip/lantern-house-native");
        return node;
    }

    @Test void fullGraphCompilesAndNewCapabilityRequiresNewStoreFormat() {
        var document = ExternalItemAreaTest.document();
        var board = document.getAsJsonObject("privateContent").getAsJsonObject("studio")
                .getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        board.getAsJsonArray("nodes").get(2).getAsJsonObject().remove("itemArea");
        var effect = board.getAsJsonArray("nodes").get(3).getAsJsonObject();
        scene().entrySet().forEach(entry -> effect.add(entry.getKey(), entry.getValue()));
        effect.addProperty("target", "actor");
        var item = ExternalContentCompiler.compile(document, "area-board").item();
        var action = item.events().stream().flatMap(program -> program.nodes().stream())
                .filter(node -> node.effect() != null).findFirst().orElseThrow().effect().mediaAction();
        assertEquals("clip/lantern-house-native", action.scene());
        assertFalse(action.hasResource());
        assertEquals(action, CreatorJson.JSON.fromJson(CreatorJson.JSON.toJson(action), CanvasMediaAction.class));
        assertThrows(IllegalArgumentException.class, () -> new ItemBlueprintStore.Catalog(53, List.of(item)));
        assertDoesNotThrow(() -> new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT, List.of(item)));
    }

    @Test void idsAndModesFollowSceneEntryV1AndStopNeedsNoAsset() {
        var node = scene();
        for (var id : List.of("", "../test", "clip/../test", "clip/folder/file", "file:///test", "shot/" + "a".repeat(97))) {
            node.addProperty("sceneAnimation", id);
            assertThrows(IllegalArgumentException.class, () -> ExternalMediaActions.action(node));
        }
        node.addProperty("sceneMode", "stop");
        var stop = ExternalMediaActions.action(node);
        assertEquals("", stop.scene());
        assertTrue(stop.control());
        assertFalse(stop.hasResource());
        node.addProperty("sceneMode", "pause");
        assertThrows(IllegalArgumentException.class, () -> ExternalMediaActions.action(node));
    }
}
