package com.reality.neoforge.compat.sceneentry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** One current camera per viewer. A failed send preserves the previous ownership record.
 * No completion acknowledgement exists in v1, so records live until replacement or cleanup. */
final class SceneEntrySessions<T> {
    interface Sender<T> {
        boolean play(T viewer, UUID playback, String animation);
        boolean stop(T viewer, UUID playback);
    }
    private record Session<T>(T viewer, String source, UUID playback) {}
    private final Sender<T> sender;
    private final Map<UUID, Session<T>> playing = new HashMap<>();

    SceneEntrySessions(Sender<T> sender) { this.sender = sender; }

    boolean play(UUID viewerId, T viewer, String source, UUID playback, String animation) {
        var previous = playing.get(viewerId);
        if (previous != null && previous.playback().equals(playback)) return true;
        if (!sender.play(viewer, playback, animation)) return false;
        playing.put(viewerId, new Session<>(viewer, source, playback));
        return true;
    }

    void stop(UUID viewerId, String source) {
        var current = playing.get(viewerId);
        if (current != null && current.source().equals(source)) {
            sender.stop(current.viewer(), current.playback());
            playing.remove(viewerId);
        }
    }

    void stopSource(String source) {
        for (var viewer : new ArrayList<>(playing.keySet())) stop(viewer, source);
    }

    void logout(UUID viewer) { playing.remove(viewer); }

    void clear() {
        for (var current : playing.values()) sender.stop(current.viewer(), current.playback());
        playing.clear();
    }
}
