package com.reality.core.resource;

/**
 * Transfer and bandwidth policy limits for custom resource distribution.
 */
public record ResourceTransferPolicy(
        long maxSingleResourceSize,
        long maxWorldTotalSize,
        long maxClientCacheSize,
        int bytesPerSecondPerClient,
        int maxConcurrentTransfersPerClient,
        int maxInFlightChunks,
        int chunkSize
) {
    public static final ResourceTransferPolicy DEFAULT = new ResourceTransferPolicy(
            10L * 1024L * 1024L,       // 10 MB single resource limit
            100L * 1024L * 1024L,     // 100 MB world total limit
            500L * 1024L * 1024L,     // 500 MB client cache limit
            1024 * 1024,              // 1 MB/s per client bandwidth cap
            3,                        // Max 3 concurrent transfers per client
            4,                        // Max 4 in-flight chunks before ACK
            32 * 1024                 // 32 KB chunk size
    );

    public ResourceTransferPolicy {
        if (maxSingleResourceSize <= 0) throw new IllegalArgumentException("maxSingleResourceSize must be > 0");
        if (maxWorldTotalSize <= 0) throw new IllegalArgumentException("maxWorldTotalSize must be > 0");
        if (maxClientCacheSize <= 0) throw new IllegalArgumentException("maxClientCacheSize must be > 0");
        if (bytesPerSecondPerClient <= 0) throw new IllegalArgumentException("bytesPerSecondPerClient must be > 0");
        if (maxConcurrentTransfersPerClient <= 0) throw new IllegalArgumentException("maxConcurrentTransfersPerClient must be > 0");
        if (maxInFlightChunks <= 0) throw new IllegalArgumentException("maxInFlightChunks must be > 0");
        if (chunkSize <= 0) throw new IllegalArgumentException("chunkSize must be > 0");
    }
}
