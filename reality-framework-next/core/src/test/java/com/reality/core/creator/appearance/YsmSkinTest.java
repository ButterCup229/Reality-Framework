package com.reality.core.creator.appearance;

import com.reality.core.creator.player.CanvasPlayerView;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class YsmSkinTest {
    @Test void acceptsCatalogNamesWithoutMinecraftDependencies() {
        assertEquals("模型/variant", new YsmSkin("模型/variant", "default").model());
        var skin = new CanvasPlayerView.Skin(false, false, "original", null, null, new YsmSkin("fox", "red"));
        assertEquals("fox", skin.ysm().model());
    }
    @Test void rejectsBlankControlAndOversizedNames() {
        for (String invalid : new String[]{"", " ", " fox", "fox\n", "x".repeat(129)}) {
            assertThrows(IllegalArgumentException.class, () -> new YsmSkin(invalid, "default"));
            assertThrows(IllegalArgumentException.class, () -> new YsmSkin("fox", invalid));
        }
    }
    @Test void doesNotMixRandomAndYsmPolicies() {
        assertThrows(IllegalArgumentException.class, () -> new CanvasPlayerView.Skin(true, true, "keep", null, null, new YsmSkin("fox", "default")));
        assertThrows(IllegalArgumentException.class, () -> new CanvasPlayerView.Skin(false, false, "original", null, "slim", new YsmSkin("fox", "default")));
    }
}
