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
        for (Path segment : absolute) {
            current = current.resolve(segment);
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)
                    && (Files.isSymbolicLink(current) || !current.toRealPath().equals(current)))
                throw new IOException("实例数据路径含符号链接或重定向目录，未读写：" + current);
        }
    }
}
