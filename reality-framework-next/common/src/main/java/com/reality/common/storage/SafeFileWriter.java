package com.reality.common.storage;

import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.TimeUnit;
import java.nio.file.LinkOption;
import java.nio.file.AccessDeniedException;
import java.io.InterruptedIOException;
import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.path.RealityPathService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Same-directory transactional text writes. Domain stores retain schema and size validation. */
public final class SafeFileWriter {
    private SafeFileWriter() {}

    @FunctionalInterface
    public interface Move {
        void run() throws IOException;
    }

    /** Retry a transient sharing violation only while the original temporary file still exists. */
    public static void retryAccessDenied(Path temporary, String interruptionMessage, Move move) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                move.run();
                return;
            } catch (AccessDeniedException denied) {
                if (attempt >= 3 || !Files.isRegularFile(temporary, LinkOption.NOFOLLOW_LINKS)) throw denied;
                checkInterrupted(interruptionMessage, denied);
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(2L << attempt));
                checkInterrupted(interruptionMessage, denied);
            }
        }
    }

    private static void checkInterrupted(String message, AccessDeniedException cause) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) {
            var error = new InterruptedIOException(message);
            error.initCause(cause);
            throw error;
        }
    }

    public static void writeUtf8(Path root, Path target, String content) throws IOException {
        writeUtf8(root, target, content, new DefaultRealityPathService());
    }

    // 创建目录前后都验证路径，临时文件放在目标同目录；具体格式和容量仍由各领域 store 校验。
    // 不支持原子移动时会退普通替换，因此严格原子账本不能据此假设任意文件系统都能原子提交。
    public static void writeUtf8(Path root, Path target, String content, RealityPathService paths) throws IOException {
        java.util.Objects.requireNonNull(paths, "path policy");
        paths.validatePathSafety(target, root, null);
        Files.createDirectories(target.getParent());
        paths.validatePathSafety(target, root, null);
        Path temporary = Files.createTempFile(target.getParent(), ".reality-write-", ".tmp");
        Throwable failure = null;
        try {
            paths.validatePathSafety(temporary, root, null);
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            paths.validatePathSafety(target, root, null);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException error) {
            failure = error;
            throw error;
        } finally {
            try { Files.deleteIfExists(temporary); }
            catch (IOException cleanup) { if (failure != null) failure.addSuppressed(cleanup); else throw cleanup; }
        }
    }
}
