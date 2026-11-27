package com.reality.common.creator.building.storage;

import com.reality.common.path.SafePathAncestors;
import java.io.*;
import java.nio.channels.ClosedByInterruptException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;

/** IO-owner-only positional reader. Both backends return identical owned bytes;
 * neither parses data, touches a world, nor bypasses the caller's content hashes. */
public interface BuildingFileReader extends AutoCloseable {
    int MAX_BATCH_BYTES = 16 * 1024 * 1024;
    record Range(long offset, int length) {
        public Range {
            if (offset < 0 || length < 1 || length > MAX_BATCH_BYTES || offset > Long.MAX_VALUE - length)
                throw new IllegalArgumentException("Invalid building read range");
        }
    }
    List<byte[]> read(List<Range> ranges) throws IOException;
    String backend();
    @Override void close() throws IOException;

    /** Opt-in native reads. Non-cancellation IO failures retire the native queue
     * before retrying the entire batch with ordinary IO for this reader's lifetime.
     * The caller still validates the returned content hashes. */
    static BuildingFileReader open(Path file) throws IOException {
        safe(file);
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Building read cancelled");
        String directory = System.getProperty("reality.buildingDirectStorageDirectory", "").trim();
        if (!directory.isEmpty()) {
            try {
                long size = Files.size(file);
                return new FailoverBuildingFileReader(file, size, new WindowsDirectStorageReader(file, Path.of(directory)));
            } catch (IOException | LinkageError | RuntimeException failure) {
                if (FailoverBuildingFileReader.cancelled(failure)) throw failure;
                System.getLogger(BuildingFileReader.class.getName()).log(System.Logger.Level.WARNING,
                        "DirectStorage unavailable; using FileChannel: " + failure.getMessage());
            }
        }
        return ordinary(file);
    }
    static BuildingFileReader ordinary(Path file) throws IOException {
        safe(file);
        return new FileChannelBuildingReader(file, 64);
    }
    static void safe(Path file) throws IOException {
        SafePathAncestors.validateRealAncestors(file);
        if (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Building data must be a regular, non-link file");
    }
    static int validate(List<Range> ranges, long size) throws IOException {
        if (ranges.size() > 64) throw new IOException("Too many building ranges in one batch");
        int total = 0;
        for (var range : ranges) {
            if (range.offset() + range.length() > size || (total += range.length()) > MAX_BATCH_BYTES)
                throw new IOException("Building read exceeds file or batch budget");
        }
        return total;
    }
}

/** Package-private backend seam: tests inject an owned fake without loading a DLL. */
final class FailoverBuildingFileReader implements BuildingFileReader {
    private final Path path;
    private final long size;
    private BuildingFileReader delegate;
    private boolean ordinary, closed;

    FailoverBuildingFileReader(Path path, long size, BuildingFileReader nativeReader) {
        this.path = path;this.size = size;this.delegate = Objects.requireNonNull(nativeReader);
    }

    @Override public List<byte[]> read(List<Range> ranges) throws IOException {
        if (closed) throw new IOException("Building reader closed");
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Building read cancelled");
        var batch = List.copyOf(ranges);
        // Invalid requests are not backend failures and must not trigger a retry.
        BuildingFileReader.validate(batch, size);
        if (ordinary) return delegate.read(batch);
        try {
            return delegate.read(batch);
        } catch (IOException failure) {
            closed = true;
            try { delegate.close(); }
            catch (IOException | RuntimeException | Error closeFailure) {
                failure.addSuppressed(closeFailure);
                throw failure; // Never retry if native shutdown was not confirmed.
            }
            if (cancelled(failure)) throw failure;
            try {
                delegate = BuildingFileReader.ordinary(path);
                ordinary = true;closed = false;
                System.getLogger(BuildingFileReader.class.getName()).log(System.Logger.Level.WARNING,
                        "DirectStorage read failed; using FileChannel: " + failure.getMessage());
                return delegate.read(batch);
            } catch (IOException retryFailure) {
                retryFailure.addSuppressed(failure);
                throw retryFailure;
            }
        }
    }

    static boolean cancelled(Throwable failure) {
        if (Thread.currentThread().isInterrupted()) return true;
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable,Boolean>());
        for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
            if (cause instanceof InterruptedIOException || cause instanceof ClosedByInterruptException
                    || cause instanceof CancellationException) return true;
        }
        return false;
    }

    @Override public String backend() { return delegate.backend(); }
    @Override public void close() throws IOException {
        if (!closed) { closed = true;delegate.close(); }
    }
}
