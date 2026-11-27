package com.reality.common.resource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Lowercase SHA-256 of the supplied bytes. Callers own the choice of encoding and canonical form. */
public final class ContentHash {
    private ContentHash() {}

    public static String sha256(byte[] bytes) {
        return HexFormat.of().formatHex(digest().digest(bytes));
    }

    public static String sha256Utf8(String text) {
        return sha256(text.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256File(Path file) throws IOException {
        var digest = digest();
        try (var input = Files.newInputStream(file)) {
            var buffer = new byte[16384];
            for (int count; (count = input.read(buffer)) != -1;) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
