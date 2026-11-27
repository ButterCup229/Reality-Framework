package com.reality.common.path;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Reject filesystem aliases before a feature store creates or opens a child. */
public final class SafePathAncestors {
    private SafePathAncestors() {}

    public static void validateRealAncestors(Path path) throws IOException {
        Path absolute = path.toAbsolutePath().normalize(), current = absolute.getRoot();
        // Resolve an existing path once, including its ancestors. On Windows each
        // toRealPath call walks the full prefix; repeating it for every ancestor
        // turns a deep slice-file read into a quadratic number of native lookups.
        // Do not cache trust: a directory may be replaced between store operations.
        try {
            if (Files.exists(absolute, LinkOption.NOFOLLOW_LINKS)
                    && absolute.toRealPath().equals(absolute)) return;
        } catch (IOException | SecurityException ignored) {
            // Missing children are allowed. Preserve the original ancestor walk
            // for missing/redirected/inaccessible paths and its first error.
        }
        for (Path segment : absolute) {
            current = current.resolve(segment);
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)
                    && (Files.isSymbolicLink(current) || !current.toRealPath().equals(current)))
                throw new IOException("实例数据路径含符号链接或重定向目录，未读写：" + current);
        }
    }
}
