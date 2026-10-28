package com.reality.common.creator.editor;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

/** Reassembles both successful and failed replies before exposing their text. */
public final class EditorReply {
    public record Result(boolean success, String body) {}
    private EditorTransfer transfer;
    private boolean success;

    public Optional<Result> accept(UUID id, boolean success, int part, int total, byte[] bytes, long now) {
        if (transfer == null) {
            this.success = success;
            transfer = new EditorTransfer(id, 0, total, now);
        } else if (this.success != success) {
            throw new IllegalStateException("编辑器回执状态发生变化，请重新读取实际状态");
        }
        return transfer.accept(id, 0, part, total, bytes, now)
                .map(body -> new Result(success, new String(body, StandardCharsets.UTF_8)));
    }
}
