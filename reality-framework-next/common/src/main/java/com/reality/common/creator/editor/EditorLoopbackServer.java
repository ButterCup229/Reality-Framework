package com.reality.common.creator.editor;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

/** Local browser gateway. Session secret is in the URL fragment, never an HTTP query or log. */
public final class EditorLoopbackServer implements AutoCloseable {
    @FunctionalInterface public interface Gateway { CompletableFuture<String> request(String method, String body); }
    private final HttpServer server;
    private final ExecutorService workers;
    private final String token, origin;
    public EditorLoopbackServer(byte[] page, Gateway gateway) throws IOException {
        byte[] secret = new byte[32]; new SecureRandom().nextBytes(secret);
        token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 8);
        origin = "http://127.0.0.1:" + server.getAddress().getPort();
        workers = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(8), r -> {
            Thread t = new Thread(r, "Reality editor browser"); t.setDaemon(true); return t;
        }, new ThreadPoolExecutor.AbortPolicy());
        server.setExecutor(workers);
        server.createContext("/", exchange -> {
            try {
                if (!Objects.equals(exchange.getRequestHeaders().getFirst("Host"), "127.0.0.1:" + server.getAddress().getPort())) {
                    send(exchange, 403, "text/plain", "Invalid host".getBytes(StandardCharsets.UTF_8)); return;
                }
                String path = exchange.getRequestURI().getPath(), method = exchange.getRequestMethod();
                if (path.equals("/") && method.equals("GET")) { send(exchange, 200, "text/html", page); return; }
                if (!EditorOperation.knownPath(path)) { send(exchange, 404, "text/plain", new byte[0]); return; }
                String requestOrigin = exchange.getRequestHeaders().getFirst("Origin");
                if (!Objects.equals("Bearer " + token, exchange.getRequestHeaders().getFirst("Authorization"))
                        || requestOrigin != null && !origin.equals(requestOrigin)) {
                    send(exchange, 403, "text/plain", "当前编辑会话无效，请从游戏重新打开".getBytes(StandardCharsets.UTF_8)); return;
                }
                var operation = EditorOperation.route(path, method).orElse(null);
                if (operation == null) { send(exchange, 405, "text/plain", new byte[0]); return; }
                if (method.equals("PUT") && !"application/json".equals(exchange.getRequestHeaders().getFirst("Content-Type"))) {
                    send(exchange, 415, "text/plain", new byte[0]); return;
                }
                int limit = operation.bodyLimit();
                byte[] body = exchange.getRequestBody().readNBytes(limit + 1);
                if (body.length > limit) { send(exchange, 413, "text/plain", new byte[0]); return; }
                if(operation.emptyBody()&&body.length!=0){send(exchange,400,"text/plain",new byte[0]);return;}
                String result = gateway.request(operation.gateway(), new String(body, StandardCharsets.UTF_8)).get(25, TimeUnit.SECONDS);
                send(exchange, 200, "application/json", result.getBytes(StandardCharsets.UTF_8));
            } catch (Exception error) {
                Throwable cause = error instanceof ExecutionException ? error.getCause() : error;
                String message = cause instanceof TimeoutException ? "游戏连接超时，请回到游戏检查连接，再重试保存" : Objects.toString(cause.getMessage(), "编辑器请求失败");
                try { send(exchange, 409, "text/plain", message.getBytes(StandardCharsets.UTF_8)); } catch (IOException ignored) {}
            } finally { exchange.close(); }
        });
        server.start();
    }
    private static void send(HttpExchange exchange, int code, String type, byte[] bytes) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
        exchange.getResponseHeaders().set("X-Frame-Options", "DENY");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(code, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
    public URI uri() { return URI.create(origin + "/#" + token); }
    @Override public void close() { server.stop(0); workers.shutdownNow(); }
}
