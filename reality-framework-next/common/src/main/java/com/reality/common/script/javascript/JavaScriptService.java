package com.reality.common.script.javascript;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/** Completion only returns proposals. The caller must revalidate and commit on its owning game thread. */
public interface JavaScriptService extends AutoCloseable {
    java.util.concurrent.CompletableFuture<JavaScriptResult> check(JavaScriptProgram program,java.time.Duration deadline);
    CompletableFuture<JavaScriptResult> submit(JavaScriptInvocation invocation, Duration runtimeDeadline);
    void restart();
    ServiceSnapshot snapshot();
    @Override void close();
    record ServiceSnapshot(long generation, int queued, boolean active, boolean closed, String failure) {}
}
