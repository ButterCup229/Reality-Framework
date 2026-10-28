package com.reality.core.creator.trigger;

import com.reality.core.creator.media.CanvasVoiceAction;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasVoicePitchTest {
    private static CanvasVoiceAction action(Double input, Double output) {
        return new CanvasVoiceAction(false, "keep", "keep", null, null, null, null,
                "keep", "", "NORMAL", false, List.of(), List.of(), input, output);
    }

    @Test void oldConstructorsLeavePitchUnclaimed() {
        var shortForm = new CanvasVoiceAction(false, "keep", "keep", null, null, null, null,
                "keep", "", "NORMAL", false);
        var withLists = new CanvasVoiceAction(false, "keep", "keep", null, null, null, null,
                "keep", "", "NORMAL", false, List.of("PlayerB"), List.of());
        assertNull(shortForm.inputPitch());
        assertNull(shortForm.outputPitch());
        assertNull(withLists.inputPitch());
        assertNull(withLists.outputPitch());
        assertEquals(List.of("playerb"), withLists.sendTo());
    }

    @Test void semitoneRangeIncludesBothOctaveEndpointsAndFractionalPitch() {
        assertEquals(-12d, action(-12d, 12d).inputPitch());
        assertEquals(12d, action(-12d, 12d).outputPitch());
        assertEquals(-3.5, action(-3.5, 2.25).inputPitch());
        assertEquals(2.25, action(-3.5, 2.25).outputPitch());
    }

    @Test void explicitOriginalPitchIsDifferentFromUnclaimedPitch() {
        assertNotEquals(action(null, null), action(0d, 0d));
        assertEquals(0d, action(0d, null).inputPitch());
        assertNull(action(0d, null).outputPitch());
    }

    @Test void bothPitchFieldsRejectNonFiniteAndOutOfRangeValues() {
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, -12.000001, 12.000001, Double.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> action(invalid, null));
            assertThrows(IllegalArgumentException.class, () -> action(null, invalid));
        }
    }
}
