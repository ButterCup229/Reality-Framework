package com.reality.common.resource.transfer;

import com.reality.common.resource.manifest.ServerResourceManager;
import com.reality.core.resource.ResourceId;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reassembles incoming chunks for resources on the client side, validating SHA-256 upon completion.
 */
public class ChunkAssembler {

    private final Map<ResourceId, AssemblySession> sessions = new ConcurrentHashMap<>();
    public static final int MAX_RESOURCE_BYTES = 10 * 1024 * 1024;
    public static final int MAX_SESSIONS = 3;

    private static class AssemblySession {
        final ResourceId resourceId;
        final String expectedHash;
        final int totalChunks;
        final byte[][] chunks;
        int receivedCount = 0;
        int bytes = 0;
        long lastActivityTime;

        AssemblySession(ResourceId resourceId, String expectedHash, int totalChunks) {
            this.resourceId = resourceId;
            this.expectedHash = expectedHash;
            this.totalChunks = totalChunks;
            this.chunks = new byte[totalChunks][];
            this.lastActivityTime = System.currentTimeMillis();
        }
    }

    /**
     * Accepts an incoming chunk. If this chunk completes the file, reassembles and validates it.
     *
     * @param chunk the incoming chunk
     * @return assembled and validated byte array if complete; Optional.empty() if waiting for more chunks
     * @throws SecurityException if assembled data does not match the expected SHA-256 hash
     */
    public synchronized Optional<byte[]> acceptChunk(ResourceChunk chunk) throws SecurityException {
        Objects.requireNonNull(chunk, "chunk must not be null");
        ResourceId id = chunk.resourceId();
        cleanupStale(60_000);
        if (!sessions.containsKey(id) && sessions.size() >= MAX_SESSIONS) throw new SecurityException("Too many resource sessions");

        AssemblySession session = sessions.computeIfAbsent(
                id,
                k -> new AssemblySession(id, chunk.expectedHash(), chunk.totalChunks())
        );

        if (!session.expectedHash.equalsIgnoreCase(chunk.expectedHash()) || session.totalChunks != chunk.totalChunks()) {
            sessions.remove(id);
            throw new SecurityException("Chunk expectedHash changed mid-transfer for " + id);
        }

        if (session.chunks[chunk.chunkIndex()] == null) {
            if ((long)session.bytes + chunk.data().length > MAX_RESOURCE_BYTES) {
                sessions.remove(id); throw new SecurityException("Resource exceeds assembly limit");
            }
            session.chunks[chunk.chunkIndex()] = chunk.data();
            session.bytes += chunk.data().length;
            session.receivedCount++;
        } else if (!java.util.Arrays.equals(session.chunks[chunk.chunkIndex()], chunk.data())) {
            sessions.remove(id); throw new SecurityException("Conflicting duplicate chunk");
        }
        session.lastActivityTime = System.currentTimeMillis();

        if (session.receivedCount >= session.totalChunks) {
            sessions.remove(id);
            byte[] completeData = assemble(session);
            String actualHash = ServerResourceManager.computeSha256(completeData);
            if (!actualHash.equalsIgnoreCase(session.expectedHash)) {
                throw new SecurityException("SHA-256 mismatch for reassembled resource " + id
                        + ". Expected: " + session.expectedHash + ", Actual: " + actualHash);
            }
            return Optional.of(completeData);
        }

        return Optional.empty();
    }

    private byte[] assemble(AssemblySession session) {
        byte[] assembled = new byte[session.bytes];
        int offset = 0;
        for (int i = 0; i < session.totalChunks; i++) {
            byte[] part = session.chunks[i];
            if (part != null) {
                System.arraycopy(part, 0, assembled, offset, part.length);
                offset += part.length;
            }
        }
        return assembled;
    }

    public boolean hasActiveSession(ResourceId id) {
        return sessions.containsKey(id);
    }

    public synchronized void cancel(ResourceId id) {
        sessions.remove(id);
    }

    public synchronized void clear() { sessions.clear(); }

    public synchronized void cleanupStale(long maxAgeMillis) {
        long now = System.currentTimeMillis();
        sessions.entrySet().removeIf(entry -> (now - entry.getValue().lastActivityTime) > maxAgeMillis);
    }

    public int getActiveSessionCount() {
        return sessions.size();
    }
}
