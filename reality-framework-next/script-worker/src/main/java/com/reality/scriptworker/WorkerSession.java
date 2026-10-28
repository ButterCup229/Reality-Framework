package com.reality.scriptworker;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** One ordered host connection. Envelope validation is independent of the guest engine. */
final class WorkerSession {
    record Request(long id, String hash, JsonObject payload) {}
    private final long generation;
    private long previousId;

    WorkerSession(long generation) {
        if (generation < 1) throw new IllegalArgumentException("Invalid generation");
        this.generation = generation;
    }

    Request accept(JsonObject envelope) throws Exception {
        WorkerProtocol.exact(envelope, "type", "protocol", "generation", "id", "sourceHash", "payload");
        long id = WorkerProtocol.integer(envelope, "id");
        if (!WorkerProtocol.string(envelope.get("type"), 16).equals("run")
                || WorkerProtocol.integer(envelope, "protocol") != WorkerProtocol.VERSION
                || WorkerProtocol.integer(envelope, "generation") != generation || id <= previousId)
            throw new IOException("REQUEST_ORDER_OR_VERSION");
        JsonObject payload = envelope.getAsJsonObject("payload");
        String hash = WorkerProtocol.validate(payload);
        if (!hash.equals(WorkerProtocol.string(envelope.get("sourceHash"), 64)))
            throw new IOException("ENVELOPE_SOURCE_HASH_MISMATCH");
        previousId = id;
        return new Request(id, hash, payload);
    }

    JsonObject result(Request request, JsonObject payload) {
        var response = new JsonObject();
        response.addProperty("type", "result");
        response.addProperty("protocol", WorkerProtocol.VERSION);
        response.addProperty("generation", generation);
        response.addProperty("id", request.id());
        response.addProperty("sourceHash", request.hash());
        response.add("payload", payload);
        if (response.toString().getBytes(StandardCharsets.UTF_8).length > WorkerProtocol.MAX_FRAME - 1)
            response.add("payload", WorkerProtocol.error("OUTPUT_FRAME_LIMIT"));
        return response;
    }
}
