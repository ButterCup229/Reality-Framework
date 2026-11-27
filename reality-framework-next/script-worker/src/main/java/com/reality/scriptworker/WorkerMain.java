package com.reality.scriptworker;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Private helper entrypoint. Protocol errors end the session; guest errors belong to the accepted request. */
public final class WorkerMain {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Generation required");
        long generation = Long.parseLong(args[0]);
        var session = new WorkerSession(generation);
        new GuestExecutor().checkSyntax("");
        sendReady(generation);
        for (byte[] frame; (frame = WorkerProtocol.read(System.in)) != null;) {
            var envelope = JsonParser.parseString(new String(frame, StandardCharsets.UTF_8)).getAsJsonObject();
            var request = session.accept(envelope);
            WorkerProtocol.send(session.result(request, execute(request.payload())));
        }
    }

    private static void sendReady(long generation) throws IOException {
        var ready = new JsonObject();
        ready.addProperty("type", "ready");
        ready.addProperty("protocol", WorkerProtocol.VERSION);
        ready.addProperty("generation", generation);
        ready.addProperty("apiVersion", WorkerProtocol.API_VERSION);
        ready.addProperty("sourceVersion", 1);
        ready.addProperty("engineVersion", "kubejs-rhino-2101");
        ready.addProperty("heapMaxBytes", Runtime.getRuntime().maxMemory());
        WorkerProtocol.send(ready);
    }

    private static JsonObject execute(JsonObject request) {
        try {
            var guest = new GuestExecutor();
            String source = request.get("source").getAsString();
            if (request.get("mode").getAsString().equals("syntax-check")) {
                guest.checkSyntax(source);
                var result = new JsonObject();
                result.addProperty("ok", true);
                result.add("actions", new JsonArray());
                return result;
            }
            return JsonParser.parseString(guest.execute(source, request.toString())).getAsJsonObject();
        } catch (Throwable failure) {
            if (failure instanceof OutOfMemoryError) Runtime.getRuntime().halt(73);
            return WorkerProtocol.error(failure.getClass().getSimpleName() + ": " + failure.getMessage());
        }
    }
}
