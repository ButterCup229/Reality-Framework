package com.reality.common.script.javascript;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Package-private wire codec. No guest response is trusted merely because the helper created it. */
final class JavaScriptProtocol {
    static final int VERSION = 2, FRAME_BYTES = 131_072, MAX_ACTIONS = 500;
    static JsonObject request(JavaScriptInvocation invocation) {
        return request(invocation,JavaScriptMode.EXECUTE);
    }
    static JsonObject request(JavaScriptInvocation invocation,JavaScriptMode mode) {
        var result = new JsonObject(); var program = invocation.program();
        result.addProperty("mode",mode.wireName());
        result.addProperty("sourceVersion", program.sourceVersion()); result.addProperty("apiVersion", program.apiVersion());
        result.addProperty("source", program.source()); result.addProperty("sourceHash", program.sha256());
        var values = new JsonObject(); var bindings = new JsonObject(); var read = new JsonObject(); var write = new JsonObject();
        var nativeStatuses = new JsonObject(); var buffs = new JsonObject();
        for (var role : JavaScriptRole.values()) {
            var snapshot = invocation.snapshot(role); var access = invocation.permissions(role); var bag = new JsonObject();
            snapshot.values().forEach(bag::addProperty); values.add(role.wireName(), bag);
            bindings.add(role.wireName(), strings(snapshot.bindings())); read.add(role.wireName(), strings(access.read()));
            write.add(role.wireName(), strings(access.write())); nativeStatuses.add(role.wireName(), strings(access.nativeStatuses()));
            buffs.add(role.wireName(), strings(access.buffs()));
        }
        result.add("values", values); result.add("bindings", bindings); result.add("read", read); result.add("write", write);
        result.add("nativeStatuses", nativeStatuses); result.add("buffs", buffs);
        result.add("unavailable",strings(invocation.unavailable().stream().map(JavaScriptRole::wireName).collect(java.util.stream.Collectors.toSet())));
        if (result.toString().getBytes(StandardCharsets.UTF_8).length > FRAME_BYTES - 512) throw new IllegalArgumentException("INPUT_LIMIT");
        return result;
    }
    private static JsonArray strings(Set<String> values) { var array = new JsonArray(); values.stream().sorted().forEach(array::add); return array; }

    static List<JavaScriptAction> actions(JsonObject output, JavaScriptInvocation invocation) {
        if (!bool(output.get("ok"))) throw new IllegalArgumentException("INVALID_RESULT_OK");
        if (!output.get("ok").getAsBoolean()) {
            exact(output, "ok", "error"); text(output.get("error"), 512); return List.of();
        }
        exact(output, "ok", "actions"); var raw = output.getAsJsonArray("actions");
        if (raw == null || raw.size() > MAX_ACTIONS) throw new IllegalArgumentException("OUTPUT_LIMIT");
        var actions = new ArrayList<JavaScriptAction>();
        for (var element : raw) {
            var action = element.getAsJsonObject(); var role = JavaScriptRole.fromWire(text(action.get("target"), 16));
            if(invocation.unavailable().contains(role))throw new IllegalArgumentException("UNAVAILABLE_ROLE_OUTPUT");
            String operationName = text(action.get("effect"), 16);
            if (operationName.equals("rotation")) {
                exact(action, "target", "effect", "yaw", "pitch");
                actions.add(new JavaScriptAction(role, JavaScriptAction.Operation.ROTATION, "",
                        number(action.get("yaw")), "", 0, number(action.get("pitch"))));
                continue;
            }
            var operation = switch (operationName) {
                case "add" -> JavaScriptAction.Operation.ADD; case "set" -> JavaScriptAction.Operation.SET;
                case "grant" -> JavaScriptAction.Operation.GRANT; case "status" -> JavaScriptAction.Operation.STATUS;
                case "buff" -> JavaScriptAction.Operation.BUFF; default -> throw new IllegalArgumentException("UNKNOWN_ACTION");
            };
            boolean status = operation == JavaScriptAction.Operation.STATUS || operation == JavaScriptAction.Operation.BUFF;
            if (status) exact(action, "target", "effect", "ref", "value", "text", "duration", "enabled");
            else exact(action, "target", "effect", "ref", "value");
            String variable = text(action.get("ref"), 128); double value = number(action.get("value"));
            String statusId = status ? text(action.get("text"), 128) : "";
            int duration = status ? Math.toIntExact(integer(action, "duration")) : 0;
            if (status && (!bool(action.get("enabled")) || !action.get("enabled").getAsBoolean())) throw new IllegalArgumentException("INVALID_STATUS_ENABLED");
            var proposal = new JavaScriptAction(role, operation, variable, value, statusId, duration);
            var access = invocation.permissions(role); var snapshot = invocation.snapshot(role);
            if (operation == JavaScriptAction.Operation.STATUS) {
                if (!access.nativeStatuses().contains(statusId)) throw new IllegalArgumentException("NATIVE_STATUS_NOT_AUTHORIZED");
            } else {
                if (!access.write().contains(variable)) throw new IllegalArgumentException("WRITE_NOT_AUTHORIZED");
                if (operation != JavaScriptAction.Operation.GRANT && !snapshot.bindings().contains(variable)) throw new IllegalArgumentException("VARIABLE_NOT_BOUND");
                if (operation == JavaScriptAction.Operation.BUFF && !access.buffs().contains(statusId)) throw new IllegalArgumentException("BUFF_NOT_AUTHORIZED");
            }
            actions.add(proposal);
        }
        return List.copyOf(actions);
    }
    static String text(JsonElement value, int max) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString() || value.getAsString().length() > max)
            throw new IllegalArgumentException("INVALID_STRING");
        return value.getAsString();
    }
    static boolean bool(JsonElement value) { return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean(); }
    static double number(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber() || !Double.isFinite(value.getAsDouble())) throw new IllegalArgumentException("INVALID_NUMBER");
        return value.getAsDouble();
    }
    static long integer(JsonObject value, String key) {
        JsonElement number = value.get(key);
        if (number == null || !number.isJsonPrimitive() || !number.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("INTEGER_REQUIRED");
        return number.getAsBigDecimal().longValueExact();
    }
    static void exact(JsonObject object, String... fields) { if (!object.keySet().equals(Set.of(fields))) throw new IllegalArgumentException("UNEXPECTED_PROTOCOL_FIELDS"); }
    static byte[] readFrame(InputStream input) throws IOException {
        var out = new ByteArrayOutputStream();
        for (int b; (b = input.read()) != -1;) {
            if (b == '\n') return out.toByteArray();
            if (out.size() >= FRAME_BYTES) throw new IOException("FRAME_LIMIT");
            out.write(b);
        }
        if (out.size() != 0) throw new EOFException("TRUNCATED_FRAME"); return null;
    }
}
