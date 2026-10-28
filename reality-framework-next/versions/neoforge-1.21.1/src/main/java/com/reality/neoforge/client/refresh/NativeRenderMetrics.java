package com.reality.neoforge.client.refresh;

/**
 * Opt-in measurement only. Sums compilation wall spans (workers may overlap), and
 * VertexBuffer glBufferData call spans, NOT GPU execution time or VRAM residency.
 * No world references, mesh ownership, futures, GL queries or per-block accounting.
 */
public final class NativeRenderMetrics {
    public static final boolean ENABLED = Boolean.getBoolean("reality.nativeRenderMetrics");
    public static final NativeRenderMetrics TOTALS = new NativeRenderMetrics();
    private long started, completed, failed, compileNanos, maxCompileNanos;
    private long uploads, failedUploads, bytes, uploadNanos, maxUploadNanos;

    public synchronized void compilationStarted() { started++; }

    public synchronized void compilationFinished(long nanos, boolean success) {
        if (completed + failed >= started) throw new IllegalStateException("Unbalanced compilation metric");
        if (success) completed++; else failed++;
        long elapsed = Math.max(0, nanos);
        compileNanos += elapsed;
        maxCompileNanos = Math.max(maxCompileNanos, elapsed);
    }

    public synchronized void uploaded(long byteCount, long nanos, boolean success) {
        uploads++;
        if (success) bytes += Math.max(0, byteCount); else failedUploads++;
        long elapsed = Math.max(0, nanos);
        uploadNanos += elapsed;
        maxUploadNanos = Math.max(maxUploadNanos, elapsed);
    }

    public record Snapshot(long started, long completed, long failed, long inFlight,
            long compileNanos, long maxCompileNanos, long uploads, long failedUploads,
            long bytes, long uploadNanos, long maxUploadNanos) {}

    public synchronized Snapshot snapshot() {
        return new Snapshot(started, completed, failed, started - completed - failed,
                compileNanos, maxCompileNanos, uploads, failedUploads, bytes, uploadNanos, maxUploadNanos);
    }
}
