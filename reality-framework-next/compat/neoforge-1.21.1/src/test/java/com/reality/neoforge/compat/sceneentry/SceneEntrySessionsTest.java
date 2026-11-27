package com.reality.neoforge.compat.sceneentry;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SceneEntrySessionsTest {
    private static final class Transport implements SceneEntrySessions.Sender<String> {
        final List<UUID> played = new ArrayList<>(), stopped = new ArrayList<>();
        boolean accepts = true;
        public boolean play(String viewer, UUID playback, String animation) {
            if (accepts) played.add(playback);
            return accepts;
        }
        public boolean stop(String viewer, UUID playback) { stopped.add(playback); return true; }
    }

    @Test void duplicateAndOldSourceStopCannotInterruptReplacement() {
        var transport = new Transport();
        var sessions = new SceneEntrySessions<>(transport);
        var viewer = UUID.randomUUID();
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        assertTrue(sessions.play(viewer, "A", "old-rule", first, "clip/test"));
        assertTrue(sessions.play(viewer, "A", "old-rule", first, "clip/test"));
        assertEquals(List.of(first), transport.played);
        assertTrue(sessions.play(viewer, "A", "new-rule", second, "shot/test"));
        sessions.stopSource("old-rule");
        assertTrue(transport.stopped.isEmpty());
        sessions.stop(viewer, "new-rule");
        assertEquals(List.of(second), transport.stopped);
    }

    @Test void failedReplacementKeepsOwnershipAndPlayersAreIndependent() {
        var transport = new Transport();
        var sessions = new SceneEntrySessions<>(transport);
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var first = UUID.randomUUID();
        var other = UUID.randomUUID();
        sessions.play(a, "A", "rule", first, "clip/test");
        sessions.play(b, "B", "rule", other, "clip/test");
        transport.accepts = false;
        assertFalse(sessions.play(a, "A", "new-rule", UUID.randomUUID(), "clip/test"));
        sessions.stop(a, "new-rule");
        assertTrue(transport.stopped.isEmpty());
        sessions.stop(a, "rule");
        assertEquals(List.of(first), transport.stopped);
        sessions.clear();
        assertEquals(List.of(first, other), transport.stopped);
    }

    @Test void logoutDropsOldConnectionWithoutStoppingAnotherPlayer() {
        var transport = new Transport();
        var sessions = new SceneEntrySessions<>(transport);
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var other = UUID.randomUUID();
        sessions.play(a, "A", "rule", UUID.randomUUID(), "clip/test");
        sessions.play(b, "B", "rule", other, "clip/test");
        sessions.logout(a);
        sessions.stopSource("rule");
        assertEquals(List.of(other), transport.stopped);
        sessions.clear();
        assertEquals(1, transport.stopped.size());
    }
}
