package com.reality.common.creator.editor;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Bounded peer uploads; owned by the server thread. Operations cannot share chunks. */
public final class EditorTransfers<A> {
    public record Messages(String busy, String capacity, String missing) {}
    private record Upload<A>(A operation, EditorTransfer transfer) {}
    private final Map<UUID, Upload<A>> uploads = new HashMap<>();
    private final int capacity;

    public EditorTransfers(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("Positive transfer capacity required");
        this.capacity = capacity;
    }

    public Optional<byte[]> accept(UUID peer, A operation, UUID id, long revision,
                                   int part, int total, byte[] data, long now, Messages messages) {
        Objects.requireNonNull(peer);
        Objects.requireNonNull(operation);
        Objects.requireNonNull(id);
        expire(now);
        try {
            if (part == 0) {
                if (uploads.containsKey(peer)) throw new IllegalStateException(messages.busy());
                if (uploads.size() >= capacity) throw new IllegalStateException(messages.capacity());
                uploads.put(peer, new Upload<>(operation, new EditorTransfer(id, revision, total, now)));
            }
            var upload = uploads.get(peer);
            if (upload == null) throw new IllegalStateException(messages.missing());
            if (!upload.operation().equals(operation))
                throw new IllegalStateException("传输操作已变化，未混合不同请求的数据，请重新发起");
            var complete = upload.transfer().accept(id, revision, part, total, data, now);
            if (complete.isPresent()) uploads.remove(peer);
            return complete;
        } catch (RuntimeException error) {
            // Discard only this peer's partial upload; unrelated users keep progress.
            uploads.remove(peer);
            throw error;
        }
    }

    public void expire(long now) { uploads.values().removeIf(upload -> upload.transfer().expired(now)); }
    public void remove(UUID peer) { uploads.remove(peer); }
    public void clear() { uploads.clear(); }
    public int size() { return uploads.size(); }
}
