package com.reality.common.creator.authoring;

import com.reality.common.creator.media.VoiceControlState;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.media.CanvasVoiceAction;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static com.reality.common.creator.authoring.VoiceControlTest.media;
import static org.junit.jupiter.api.Assertions.*;

class VoicePitchPolicyTest {
    private static CanvasVoiceAction action(Double input, Double output) {
        return new CanvasVoiceAction(false, "keep", "keep", null, null, null, null,
                "keep", "", "NORMAL", false, List.of(), List.of(), input, output);
    }

    @Test void editorFieldsCompileAndRoundTripWithExplicitZeroDistinctFromMissing() {
        var json = new JsonObject();
        json.addProperty("voiceInputPitch", -4.5);
        json.addProperty("voiceOutputPitch", 0);
        var parsed = ExternalVoiceEffects.action(json);
        assertEquals(-4.5, parsed.voice().inputPitch());
        assertEquals(0d, parsed.voice().outputPitch());
        assertEquals(parsed, com.reality.common.creator.schema.CreatorJson.JSON.fromJson(
                com.reality.common.creator.schema.CreatorJson.JSON.toJson(parsed), CanvasMediaAction.class));
        json.add("voiceInputPitch", JsonNull.INSTANCE);
        json.remove("voiceOutputPitch");
        var unclaimed = ExternalVoiceEffects.action(json).voice();
        assertNull(unclaimed.inputPitch());
        assertNull(unclaimed.outputPitch());
    }

    @Test void oldSerializedVoiceHasNoNewDefaultFieldsAndLoadsUnclaimedPitch() {
        var original = ExternalVoiceEffects.action(new JsonObject());
        var tree = com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(original).getAsJsonObject();
        var voice = tree.getAsJsonObject("voice");
        assertFalse(voice.has("inputPitch"));
        assertFalse(voice.has("outputPitch"));
        var loaded = com.reality.common.creator.schema.CreatorJson.JSON.fromJson(tree, CanvasMediaAction.class);
        assertEquals(original, loaded);
        assertNull(loaded.voice().inputPitch());
        assertNull(loaded.voice().outputPitch());
    }

    @Test void editorRejectsInvalidPitchInsteadOfClampingOrIgnoring() {
        for (String key : List.of("voiceInputPitch", "voiceOutputPitch")) {
            for (double invalid : new double[]{-12.01, 12.01, Double.NaN, Double.POSITIVE_INFINITY}) {
                var json = new JsonObject();
                json.addProperty(key, invalid);
                assertThrows(IllegalArgumentException.class, () -> ExternalVoiceEffects.action(json));
            }
        }
    }

    @Test void pitchOverridesPerFieldAndExplicitZeroRestoresOriginalPitch() {
        var state = new VoiceControlState();
        UUID player = UUID.randomUUID(), other = UUID.randomUUID();
        state.apply(player, "low", media(action(-7d, 4d), "voice", "replace", 10), 1, 0);
        state.apply(player, "high", media(action(null, 0d), "voice", "replace", 10), 2, 0);
        state.apply(other, "other", media(action(3d, null), "voice", "replace", 10), 1, 0);
        var snapshot = state.snapshot(0);
        assertEquals(-7, snapshot.get(player).inputPitch());
        assertEquals(0, snapshot.get(player).outputPitch());
        assertEquals(3, snapshot.get(other).inputPitch());
        assertEquals(0, snapshot.get(other).outputPitch());
        assertTrue(snapshot.get(player).send());
        assertTrue(snapshot.get(player).receive());
        state.stopSource("high");
        assertEquals(4, state.snapshot(1).get(player).outputPitch());
        assertEquals(0, snapshot.get(player).outputPitch());
    }

    @Test void unchangedRenewalDoesNotStealPriorityAndStopExpiryRestoreLowerLayer() {
        var state = new VoiceControlState();
        UUID player = UUID.randomUUID();
        var low = media(action(-5d, null), "voice", "replace", 10);
        var high = media(action(6d, null), "voice", "replace", 1);
        state.apply(player, "first", low, 1, 0);
        state.apply(player, "last", high, 1, 1);
        state.apply(player, "first", low, 1, 10);
        assertEquals(6, state.snapshot(20).get(player).inputPitch());
        assertEquals(-5, state.snapshot(21).get(player).inputPitch());
        state.apply(player, "last", high, 1, 22);
        state.apply(player, "last", media(high.voice(), "voice", "stop", 1), 1, 23);
        assertEquals(-5, state.snapshot(23).get(player).inputPitch());
        state.remove(player);
        assertTrue(state.snapshot(24).isEmpty());
    }

    @Test void legacyPolicyConstructorsAreNeutralAndNewPitchCannotBeNonFinite() {
        assertEquals(0, VoiceControlState.Policy.DEFAULT.inputPitch());
        assertEquals(0, VoiceControlState.Policy.DEFAULT.outputPitch());
        var old = new VoiceControlState.Policy(true, false, 32d, 8d, 1, .5,
                null, List.of("playerb"), List.of());
        assertEquals(0, old.inputPitch());
        assertEquals(0, old.outputPitch());
        assertFalse(old.receive());
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -13, 13}) {
            assertThrows(IllegalArgumentException.class, () -> new VoiceControlState.Policy(
                    true, true, null, null, 1, 1, null, List.of(), List.of(), invalid, 0));
            assertThrows(IllegalArgumentException.class, () -> new VoiceControlState.Policy(
                    true, true, null, null, 1, 1, null, List.of(), List.of(), 0, invalid));
        }
    }
}
