package com.reality.common.resource.transfer;

/**
 * Thread-safe Token Bucket rate limiter for bandwidth throttling.
 */
public class TokenBucketThrottler {

    private final long bytesPerSecond;
    private final long maxBurstBytes;
    private double availableTokens;
    private long lastRefillNanos;

    public TokenBucketThrottler(long bytesPerSecond) {
        this(bytesPerSecond, bytesPerSecond * 2);
    }

    public TokenBucketThrottler(long bytesPerSecond, long maxBurstBytes) {
        if (bytesPerSecond <= 0) throw new IllegalArgumentException("bytesPerSecond must be > 0");
        if (maxBurstBytes < bytesPerSecond) throw new IllegalArgumentException("maxBurstBytes must be >= bytesPerSecond");
        this.bytesPerSecond = bytesPerSecond;
        this.maxBurstBytes = maxBurstBytes;
        this.availableTokens = bytesPerSecond; // Start with 1 second's worth of tokens
        this.lastRefillNanos = System.nanoTime();
    }

    public synchronized boolean tryConsume(int bytes) {
        if (bytes < 0) throw new IllegalArgumentException("bytes must not be negative");
        refill();
        if (availableTokens >= bytes) {
            availableTokens -= bytes;
            return true;
        }
        return false;
    }

    public synchronized int getAvailableTokens() {
        refill();
        return (int) Math.min(Integer.MAX_VALUE, availableTokens);
    }

    private void refill() {
        long now = System.nanoTime();
        long elapsedNanos = now - lastRefillNanos;
        if (elapsedNanos <= 0) return;

        double addedTokens = (elapsedNanos / 1_000_000_000.0) * bytesPerSecond;
        availableTokens = Math.min(maxBurstBytes, availableTokens + addedTokens);
        lastRefillNanos = now;
    }

    public synchronized void reset() {
        this.availableTokens = bytesPerSecond;
        this.lastRefillNanos = System.nanoTime();
    }
}
