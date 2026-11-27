package com.reality.common.creator.editor;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Browser routes and client dispatch names. Wire enum ordinals remain platform-owned. */
public enum EditorOperation {
    READ_DRAFT("/api/state", "GET", "GET", "READ_DRAFT"),
    SAVE_DRAFT("/api/state", "PUT", "PUT", "SAVE_DRAFT"),
    LIST_RULES("/api/rules", "GET", "GET_RULES", "LIST_RULES"),
    SET_RULE_ENABLED("/api/rules", "PUT", "PUT_RULES", "SET_RULE_ENABLED"),
    GIVE_CONTENT("/api/give", "PUT", "PUT_GIVE", "GIVE_CONTENT"),
    PUBLISH_CONTENT("/api/publish", "PUT", "PUT_PUBLISH", "PUBLISH_CONTENT"),
    INSTANCE_CONTENT("/api/instance", "PUT", "PUT_INSTANCE", "INSTANCE_CONTENT"),
    LIVE_VARIABLES("/api/variables", "PUT", "PUT_VARIABLES", "LIVE_VARIABLES"),
    READ_DIAGNOSTICS("/api/diagnostics", "GET", "GET_DIAGNOSTICS", "READ_DIAGNOSTICS"),
    ABANDON_WAIT("/api/recovery", "PUT", "PUT_RECOVERY", "ABANDON_WAIT"),
    DRAFT_BACKUPS("/api/backups", "PUT", "PUT_BACKUPS", "DRAFT_BACKUPS"),
    MEDIA_UPLOAD("/api/media", "PUT", "PUT_MEDIA", "MEDIA_UPLOAD"),
    YSM_MODELS("/api/ysm-models", "GET", "GET_YSM_MODELS", null),
    SKIN_PREVIEW("/api/skin-preview", "PUT", "PUT_SKIN_PREVIEW", null),
    RENDER_PREVIEW("/api/render-preview", "PUT", "PUT_RENDER_PREVIEW", null),
    CURRENT_CONTEXT("/api/context", "GET", "GET_CONTEXT", null);

    private final String path, method, gateway, wireAction;
    private static final Map<String, Map<String, EditorOperation>> ROUTES;
    private static final Map<String, EditorOperation> GATEWAYS;
    static {
        var routes = new HashMap<String, Map<String, EditorOperation>>();
        var gateways = new HashMap<String, EditorOperation>();
        for (var operation : values()) {
            var methods = routes.computeIfAbsent(operation.path, ignored -> new HashMap<>());
            if (methods.put(operation.method, operation) != null || gateways.put(operation.gateway, operation) != null)
                throw new IllegalStateException("Duplicate editor operation");
        }
        routes.replaceAll((path, methods) -> Map.copyOf(methods));
        ROUTES = Map.copyOf(routes);
        GATEWAYS = Map.copyOf(gateways);
    }

    EditorOperation(String path, String method, String gateway, String wireAction) {
        this.path = path;
        this.method = method;
        this.gateway = gateway;
        this.wireAction = wireAction;
    }

    public String path() { return path; }
    public String method() { return method; }
    public String gateway() { return gateway; }
    public String wireAction() {
        if (wireAction == null) throw new IllegalStateException("本地预览操作不能发往服务器");
        return wireAction;
    }
    public boolean local() { return wireAction == null; }
    public boolean writes() { return method.equals("PUT"); }
    public boolean emptyBody() { return this == READ_DIAGNOSTICS || this == YSM_MODELS || this == CURRENT_CONTEXT; }
    public int bodyLimit() {
        return this == ABANDON_WAIT || this == DRAFT_BACKUPS || this == SKIN_PREVIEW
                ? 2048 : EditorTransfer.MAX_BYTES;
    }

    public static boolean knownPath(String path) {
        return path != null && ROUTES.containsKey(path);
    }

    public static Optional<EditorOperation> route(String path, String method) {
        if (path == null || method == null) return Optional.empty();
        return Optional.ofNullable(ROUTES.getOrDefault(path, Map.of()).get(method));
    }

    public static EditorOperation fromGateway(String gateway) {
        var operation = gateway == null ? null : GATEWAYS.get(gateway);
        if (operation == null) throw new IllegalArgumentException("未知编辑器请求");
        return operation;
    }
}
