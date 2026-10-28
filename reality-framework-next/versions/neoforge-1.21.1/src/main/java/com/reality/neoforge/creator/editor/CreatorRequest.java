package com.reality.neoforge.creator.editor;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/** In-process authoring operation. Not a packet and not a client-side permission boundary. */
public record CreatorRequest(UUID id, Operation operation, long revision, String body) {
    public enum Operation { REFRESH, SAVE_DEFINITION, SAVE_GRAPH, DELETE_GRAPH, ASSIGN, SET_VALUE, TOGGLE_AUTO, SAVE_ITEM, GIVE_ITEM }
    public CreatorRequest {
        Objects.requireNonNull(id);
        Objects.requireNonNull(operation);
        Objects.requireNonNull(body);
        if (body.getBytes(StandardCharsets.UTF_8).length > 24_000)
            throw new IllegalArgumentException("内容超过当前单次请求容量，请缩短说明或拆分规则");
    }
}
