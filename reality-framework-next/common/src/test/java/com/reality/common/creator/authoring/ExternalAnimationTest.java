package com.reality.common.creator.authoring;

import com.google.gson.JsonObject;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.schema.CreatorJson;
import com.reality.core.creator.media.CanvasAnimationLayout;
import com.reality.core.creator.media.CanvasMediaAction;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ExternalAnimationTest {
    private static JsonObject animation() {
        var node = new JsonObject();
        node.addProperty("effect", "animation");
        node.addProperty("mediaHash", "a".repeat(64));
        node.addProperty("mediaResource", "reality:media/" + "a".repeat(64) + ".rfm");
        node.addProperty("animationWidth", 320);
        node.addProperty("animationHeight", 160);
        node.addProperty("animationAnchor", "bottom_right");
        node.addProperty("animationX", -20);
        node.addProperty("animationY", -30);
        return node;
    }

    @Test void pixelLayoutCompilesAndRoundTripsWhileVideoKeepsPercentages() {
        var node = animation();
        var action = ExternalMediaActions.action(node);
        assertEquals(new CanvasAnimationLayout(320, 160, "bottom_right", -20, -30), action.animation());
        assertEquals(0, action.volume());
        assertEquals(action, CreatorJson.JSON.fromJson(CreatorJson.JSON.toJson(action), CanvasMediaAction.class));
        assertEquals(action.animation(), action.gameSoundPriority(4).animation());
        node.addProperty("effect", "video");
        node.addProperty("mediaWidth", 40);
        var video = ExternalMediaActions.action(node);
        assertNull(video.animation());
        assertEquals(40, video.width());
        assertFalse(CreatorJson.JSON.toJson(video).contains("animation"));
        assertFalse(video.toString().contains("animation"));
    }

    @Test void fullAreaGraphKeepsAnimationAndRejectsOldStorageFormat() {
        var document = ExternalItemAreaTest.document();
        var board = document.getAsJsonObject("privateContent").getAsJsonObject("studio")
                .getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        var effect = board.getAsJsonArray("nodes").get(3).getAsJsonObject();
        animation().entrySet().forEach(entry -> effect.add(entry.getKey(), entry.getValue()));
        var item = ExternalContentCompiler.compile(document, "area-board").item();
        assertTrue(item.events().stream().flatMap(program -> program.nodes().stream())
                .anyMatch(node -> node.effect() != null && node.effect().mediaAction() != null
                        && node.effect().mediaAction().animation() != null));
        assertThrows(IllegalArgumentException.class, () -> new ItemBlueprintStore.Catalog(53, List.of(item)));
        assertDoesNotThrow(() -> new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT, List.of(item)));
    }
}
