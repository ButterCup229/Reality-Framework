package com.reality.neoforge.client.work;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/**
 * Own bounded workers for immutable composition inputs, never disk/world/GPU access.
 * Admission includes completed results waiting for the supplied commit executor: both
 * their key and their retained input allowance remain reserved until commit finishes.
 * The caller must supply the owning thread's executor and immutable compute inputs.
 */
public final class BoundedCompositionWork<T> implements AutoCloseable {
    private final Object lock = new Object();
    private final int maxThreads;
    private final long maxRetainedBytes;
    private final Executor commitExecutor;
    private final ThreadPoolExecutor workers;
    private final Map<String, Job> active = new HashMap<>();
    private long retainedBytes;
    private boolean closed;

    public BoundedCompositionWork(int maxThreads, long maxRetainedBytes, Executor commitExecutor) {
        if (maxThreads < 1 || maxThreads > 2) throw new IllegalArgumentException("Composition workers must be 1 or 2");
        if (maxRetainedBytes <= 0) throw new IllegalArgumentException("Positive retained byte budget required");
        this.maxThreads = maxThreads;
        this.maxRetainedBytes = maxRetainedBytes;
        this.commitExecutor = Objects.requireNonNull(commitExecutor, "commitExecutor");
        var sequence = new AtomicInteger();
        workers = new ThreadPoolExecutor(maxThreads, maxThreads, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(maxThreads), action -> {
                    var thread = new Thread(action, "Reality-building-compose-" + sequence.incrementAndGet());
                    thread.setDaemon(true);
                    thread.setPriority(Thread.NORM_PRIORITY - 1);
                    return thread;
                }, new ThreadPoolExecutor.AbortPolicy());
        workers.allowCoreThreadTimeOut(true);
    }

    /**
     * Does not wait for computation or commit. Zero allowance pauses new admissions;
     * lowering it never cancels work already admitted. Values above the hard limit
     * are capped. False means no task was accepted and no quota remains reserved.
     */
    public boolean submit(String key, long retainedBytes, int allowedConcurrency,
                          Callable<T> compute, BiConsumer<T, Throwable> commit) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(compute, "compute");
        Objects.requireNonNull(commit, "commit");
        if (retainedBytes < 0) throw new IllegalArgumentException("Negative retained bytes");
        if (allowedConcurrency < 0) throw new IllegalArgumentException("Negative concurrency allowance");
        synchronized (lock) {
            if (closed || active.size() >= Math.min(maxThreads, allowedConcurrency) || active.containsKey(key)
                    || retainedBytes > maxRetainedBytes - this.retainedBytes) return false;
            var job = new Job(key, retainedBytes, compute, commit);
            active.put(key, job);
            this.retainedBytes += retainedBytes;
            try {
                workers.execute(job);
                return true;
            } catch (RejectedExecutionException rejected) {
                release(job);
                return false;
            } catch (RuntimeException | Error failure) {
                release(job);
                throw failure;
            }
        }
    }

    public int inFlight() { synchronized (lock) { return active.size(); } }
    public long retainedBytes() { synchronized (lock) { return retainedBytes; } }

    private boolean current(Job job) {
        synchronized (lock) { return !closed && active.get(job.key) == job; }
    }

    private void release(Job job) {
        synchronized (lock) {
            if (active.remove(job.key, job)) retainedBytes -= job.bytes;
        }
    }

    private final class Job implements Runnable {
        private final String key;
        private final long bytes;
        private final Callable<T> compute;
        private final BiConsumer<T, Throwable> commit;
        private boolean committing;

        private Job(String key, long bytes, Callable<T> compute, BiConsumer<T, Throwable> commit) {
            this.key = key; this.bytes = bytes; this.compute = compute; this.commit = commit;
        }

        @Override public void run() {
            if (!current(this)) { release(this); return; }
            T result = null;
            Throwable error = null;
            try { result = compute.call(); }
            catch (Throwable failure) { error = failure; }
            if (!current(this)) { release(this); return; }
            T completed = result;
            Throwable failure = error;
            try { commitExecutor.execute(() -> deliver(completed, failure)); }
            catch (RejectedExecutionException rejected) { release(this); }
            catch (RuntimeException | Error rejected) { release(this); throw rejected; }
        }

        private void deliver(T result, Throwable error) {
            synchronized (lock) {
                if (closed || active.get(key) != this) { release(this); return; }
                // Even an executor which accidentally invokes a command twice must
                // not duplicate a world-thread commit or release another job's key.
                if (committing) return;
                committing = true;
            }
            try { commit.accept(result, error); }
            finally { release(this); }
        }
    }

    /**
     * Never waits for a running computation. Pending/late commits become invalid;
     * a commit which already entered its callback is allowed to finish. Use the
     * same owning thread for close and commits when that distinction matters.
     */
    @Override public void close() {
        synchronized (lock) { if (closed) return; closed = true; }
        for (var queued : workers.shutdownNow()) release((Job) queued);
    }
}
