package com.reality.common.storage;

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

    public static void writeUtf8(Path root, Path target, String content) throws IOException {
        writeUtf8(root, target, content, new DefaultRealityPathService());
    }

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
