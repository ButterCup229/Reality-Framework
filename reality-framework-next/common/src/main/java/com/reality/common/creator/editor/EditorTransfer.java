package com.reality.common.creator.editor;

import java.io.ByteArrayOutputStream;
import java.util.*;

/** Ordered, bounded transfer; all callers provide monotonic elapsed time. */
public final class EditorTransfer {
    public static final int CHUNK_BYTES = 24_000;
    public static final int MAX_BYTES = ExternalEditorDraftStore.MAX_BYTES + 4096;
    public static final int MAX_PARTS = (MAX_BYTES + CHUNK_BYTES - 1) / CHUNK_BYTES;
    private final UUID id;
    private final long revision, started;
    private final int total;
    private int next;
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    public EditorTransfer(UUID id, long revision, int total, long now) {
        check(0, total, new byte[0]);
        this.id = id; this.revision = revision; this.total = total; this.started = now;
    }
    public static void check(int part, int total, byte[] bytes) {
        if (total < 1 || total > MAX_PARTS || part < 0 || part >= total || bytes.length > CHUNK_BYTES)
            throw new IllegalArgumentException("编辑器传输大小或分片无效");
    }
    public Optional<byte[]> accept(UUID id, long revision, int part, int total, byte[] data, long now) {
        check(part, total, data);
        if (!this.id.equals(id) || this.revision != revision || this.total != total || part != next || expired(now))
            throw new IllegalStateException("编辑器传输顺序错误或已过期，请重新保存");
        if (bytes.size() + data.length > MAX_BYTES) throw new IllegalArgumentException("编辑器数据超过传输容量");
        bytes.writeBytes(data); next++;
        return next == total ? Optional.of(bytes.toByteArray()) : Optional.empty();
    }
    public boolean expired(long now) { return now - started > 30_000; }
    public static List<byte[]> split(byte[] bytes) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("编辑器数据超过传输容量");
        List<byte[]> parts = new ArrayList<>();
        for (int i = 0; i < bytes.length; i += CHUNK_BYTES)
            parts.add(Arrays.copyOfRange(bytes, i, Math.min(bytes.length, i + CHUNK_BYTES)));
        if (parts.isEmpty()) parts.add(new byte[0]);
        return parts;
    }
}
