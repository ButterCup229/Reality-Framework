package com.reality.common.script.javascript;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/** Versioned real JavaScript source; deliberately unrelated to the legacy Reality DSL. */
public record JavaScriptProgram(int sourceVersion, String apiVersion, String source, String sha256) {
    public static final int SOURCE_VERSION = 1;
    public static final String API_VERSION = "reality-js-1";
    public static final int MAX_SOURCE_CHARS = 16_384;

    public JavaScriptProgram {
        Objects.requireNonNull(source); Objects.requireNonNull(sha256);
        if (sourceVersion != SOURCE_VERSION || !API_VERSION.equals(apiVersion))
            throw new IllegalArgumentException("UNSUPPORTED_SCRIPT_VERSION");
        if (source.length() > MAX_SOURCE_CHARS) throw new IllegalArgumentException("SOURCE_LIMIT");
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i >= source.length() || !Character.isLowSurrogate(source.charAt(i)))
                    throw new IllegalArgumentException("INVALID_SOURCE_UNICODE");
            } else if (Character.isLowSurrogate(c)) throw new IllegalArgumentException("INVALID_SOURCE_UNICODE");
        }
        if (!sha256.matches("[0-9a-f]{64}") || !hash(source.getBytes(StandardCharsets.UTF_8)).equals(sha256))
            throw new IllegalArgumentException("SOURCE_HASH_MISMATCH");
    }

    public static JavaScriptProgram of(String source) {
        return new JavaScriptProgram(SOURCE_VERSION, API_VERSION, source, hash(source.getBytes(StandardCharsets.UTF_8)));
    }

    public static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
