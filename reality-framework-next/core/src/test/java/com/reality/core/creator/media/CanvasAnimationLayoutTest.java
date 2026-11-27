package com.reality.core.creator.media;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasAnimationLayoutTest {
    @Test void screenPixelsAndAnchorsSurviveGuiScale() {
        var layout = new CanvasAnimationLayout(400, 200, "center", 20, -10);
        assertEquals(new CanvasAnimationLayout.Bounds(780, 430, 400, 200), layout.bounds(1920, 1080, 1));
        assertEquals(new CanvasAnimationLayout.Bounds(390, 215, 200, 100), layout.bounds(1920, 1080, 2));
        assertEquals(new CanvasAnimationLayout.Bounds(460, 250, 400, 200), layout.bounds(1280, 720, 1));
        assertEquals(new CanvasAnimationLayout.Bounds(10, 20, 100, 50),
                new CanvasAnimationLayout(200, 100, "top_left", 20, 40).bounds(1920, 1080, 2));
        assertEquals(new CanvasAnimationLayout.Bounds(850, 470, 100, 50),
                new CanvasAnimationLayout(200, 100, "bottom_right", -20, -40).bounds(1920, 1080, 2));
    }

    @Test void invalidGeometryIsRejected() {
        for (double size : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new CanvasAnimationLayout(size, 100, "center", 0, 0));
        }
        assertThrows(IllegalArgumentException.class, () -> new CanvasAnimationLayout(100, 100, "unknown", 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new CanvasAnimationLayout(100, 100, "center", 0, 0).bounds(1920, 1080, 0));
    }
}
