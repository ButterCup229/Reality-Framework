package com.reality.neoforge.creator.script;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.reality.common.script.javascript.JavaScriptCausality;
import com.reality.common.script.javascript.ProcessJavaScriptService;
import com.reality.common.script.javascript.WorkerBundleInstaller;
import com.reality.common.script.javascript.WorkerDistribution;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.compat.KubeJsRuntime;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Owns one world's worker, pending requests and diagnostics. Opening an ordinary world starts no worker. */
final class JavaScriptWorldSession {
    private static final String RESOURCE = "/META-INF/reality/javascript/";
    private final UUID id = UUID.randomUUID();
    private final Path directory;
    final MinecraftServer server;
    final JavaScriptCausality causality = new JavaScriptCausality();
    final ConcurrentMap<UUID, CompletableFuture<Void>> pending = new ConcurrentHashMap<>();
    final ConcurrentMap<UUID, UUID> clockPending = new ConcurrentHashMap<>();
    record ClockStamp(long generation, long tick) {}
    final Map<UUID, ClockStamp> lastClock = new HashMap<>();
    final AtomicLong submitted = new AtomicLong();
    final AtomicLong validations = new AtomicLong();
    final AtomicLong skippedBusy = new AtomicLong();
    private final AtomicLong committed = new AtomicLong();
    private final AtomicLong rejected = new AtomicLong();
    private final AtomicLong warnings = new AtomicLong();
    volatile boolean closed;
    private volatile String phase = "lazy";
    private volatile String lastError = "";
    private volatile ProcessJavaScriptService worker;
    private CompletableFuture<ProcessJavaScriptService> initialization;

    JavaScriptWorldSession(MinecraftServer server, Path data) {
        this.server = java.util.Objects.requireNonNull(server);
        this.directory = data.toAbsolutePath().normalize().resolve("javascript-runtime");
    }

    synchronized CompletableFuture<ProcessJavaScriptService> service() {
        if (closed) return CompletableFuture.failedFuture(new IllegalStateException("JavaScript 会话已关闭"));
        if (initialization != null) return initialization;
        final Path engine;
        try {
            engine = KubeJsRuntime.rhinoJar();
        } catch (IllegalStateException missing) {
            phase = "unavailable";
            lastError = missing.getMessage();
            initialization = CompletableFuture.failedFuture(missing);
            return initialization;
        }
        phase = "loading";
        var executor = Executors.newSingleThreadExecutor(task -> {
            var thread = new Thread(task, "reality-js-install");
            thread.setDaemon(true);
            return thread;
        });
        try {
            initialization = CompletableFuture.supplyAsync(() -> install(engine), executor);
        } finally {
            executor.shutdown();
        }
        return initialization;
    }

    private ProcessJavaScriptService install(Path engine) {
        try {
            if (!System.getProperty("os.name", "").startsWith("Windows"))
                throw new IOException("当前只提供 Windows x64 受限 JavaScript 服务；不会降级到无限额执行");
            String hash;
            try (var resource = getClass().getResourceAsStream(RESOURCE + "runtime-manifest.sha256")) {
                if (resource == null) throw new IOException("发行包缺少 JavaScript 可信清单");
                byte[] bytes = resource.readNBytes(129);
                if (bytes.length > 128) throw new IOException("INVALID_TRUSTED_MANIFEST_HASH");
                hash = new String(bytes, StandardCharsets.US_ASCII).strip();
            }
            WorkerDistribution distribution;
            try (var archive = getClass().getResourceAsStream(RESOURCE + "runtime.zip")) {
                if (archive == null) throw new IOException("发行包缺少独立 JavaScript Worker");
                distribution = WorkerBundleInstaller.install(directory, archive, hash);
            }
            var options = ProcessJavaScriptService.Options.defaults(directory.resolve("scratch").resolve(id.toString()));
            var ready = new ProcessJavaScriptService(distribution.withExternalEngine(engine), options);
            synchronized (this) {
                if (closed) {
                    ready.close();
                    throw new IllegalStateException("JavaScript 会话已关闭");
                }
                worker = ready;
                phase = "ready";
            }
            return ready;
        } catch (Exception failure) {
            phase = "unavailable";
            lastError = message(failure);
            throw new CompletionException(failure);
        }
    }

    void close() {
        synchronized (this) {
            closed = true;
            phase = "closed";
        }
        for (var entry : List.copyOf(pending.entrySet())) {
            finish(entry.getKey(), entry.getValue(), new IllegalStateException("世界已关闭；未完成的代码批次不会重放"), false);
        }
        if (worker != null) {
            try {
                worker.close();
            } catch (RuntimeException error) {
                RealityMod.LOGGER.warn("JavaScript helper cleanup failed: {}", message(error));
            }
        }
    }

    void restart() {
        if (!pending.isEmpty()) throw new IllegalStateException("代码批次尚未结束，不能重启");
        if (worker == null) throw new IllegalStateException("独立代码服务尚未加载成功；请先检查运行包或重新加载世界");
        worker.restart();
        phase = "ready";
        lastError = "";
    }

    void finish(UUID token, CompletableFuture<Void> future, Throwable error, boolean applied) {
        if (!pending.remove(token, future)) return;
        if (error != null) {
            reject(error);
            future.completeExceptionally(error);
            return;
        }
        if (applied) committed.incrementAndGet();
        future.complete(null);
    }

    void reject(Throwable error) {
        rejected.incrementAndGet();
        lastError = message(error);
        long now = System.currentTimeMillis();
        long previous = warnings.get();
        if (now - previous >= 5000 && warnings.compareAndSet(previous, now))
            RealityMod.LOGGER.warn("JavaScript batch rejected; no replay: {}", lastError);
    }

    private static String message(Throwable error) {
        while ((error instanceof CompletionException || error instanceof ExecutionException) && error.getCause() != null)
            error = error.getCause();
        String text = java.util.Objects.toString(error.getMessage(), error.getClass().getSimpleName());
        return text.substring(0, Math.min(512, text.length()));
    }

    JsonObject status() {
        var out = new JsonObject();
        out.addProperty("session", id.toString());
        out.addProperty("phase", phase);
        out.addProperty("pending", pending.size());
        out.addProperty("submitted", submitted.get());
        out.addProperty("committed", committed.get());
        out.addProperty("rejected", rejected.get());
        out.addProperty("validations", validations.get());
        out.addProperty("clockPending", clockPending.size());
        out.addProperty("skippedBusyClockPulses", skippedBusy.get());
        out.addProperty("lastError", lastError);
        if (worker != null) out.add("worker", new Gson().toJsonTree(worker.snapshot()));
        return out;
    }
}
