package com.reality.common.resource.transfer;

import com.reality.core.resource.ResourceId;

import java.util.Objects;

/**
 * A single transferable chunk of a resource.
 */
public record ResourceChunk(
        ResourceId resourceId,
        String expectedHash,
        int chunkIndex,
        int totalChunks,
        byte[] data
) {
    public static final int MAX_CHUNK_BYTES = 32 * 1024;
    public static final int MAX_CHUNKS = 8192;
    public ResourceChunk {
        Objects.requireNonNull(resourceId, "resourceId must not be null");
        Objects.requireNonNull(expectedHash, "expectedHash must not be null");
        Objects.requireNonNull(data, "data must not be null");
        if (chunkIndex < 0 || chunkIndex >= totalChunks) {
            throw new IllegalArgumentException("Invalid chunk index: " + chunkIndex + " of " + totalChunks);
        }
        if (totalChunks <= 0 || totalChunks > MAX_CHUNKS) {
            throw new IllegalArgumentException("totalChunks must be > 0: " + totalChunks);
        }
        if (data.length > MAX_CHUNK_BYTES || !expectedHash.matches("[a-fA-F0-9]{64}"))
            throw new IllegalArgumentException("Invalid chunk bytes/hash");
        data = data.clone();
    }
    @Override public byte[] data() { return data.clone(); }
}
