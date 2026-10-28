package com.reality.common.resource.transfer;

import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourcePriority;
import com.reality.core.resource.ResourceTransferPolicy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side priority-based transfer scheduler with concurrency, in-flight limits,
 * and bandwidth throttling.
 */
public class TransferScheduler {

    private final ResourceTransferPolicy policy;
    private final Map<UUID, ClientTransferQueue> clientQueues = new ConcurrentHashMap<>();

    public record TransferRequest(
            ResourceId resourceId,
            String hash,
            byte[] data,
            ResourcePriority priority,
            long requestTime
    ) {
        public TransferRequest {
            Objects.requireNonNull(resourceId); Objects.requireNonNull(priority); Objects.requireNonNull(data);
            if (hash == null || !hash.matches("[a-fA-F0-9]{64}")) throw new IllegalArgumentException("Invalid transfer hash");
            data = data.clone();
        }
        @Override public byte[] data() { return data.clone(); }
    }

    public static class ClientTransferQueue {
        final UUID clientId;
        final PriorityQueue<TransferSession> pendingQueue = new PriorityQueue<>(
                Comparator.comparing((TransferSession s) -> s.request.priority())
                          .thenComparingLong(s -> s.request.requestTime())
        );
        final List<TransferSession> activeSessions = new ArrayList<>();
        final TokenBucketThrottler throttler;

        ClientTransferQueue(UUID clientId, ResourceTransferPolicy policy) {
            this.clientId = clientId;
            this.throttler = new TokenBucketThrottler(policy.bytesPerSecondPerClient(), Math.max((long)policy.bytesPerSecondPerClient() * 2, policy.chunkSize()));
        }
    }

    public static class TransferSession {
        final TransferRequest request;
        final int totalChunks;
        final int chunkSize;
        int nextChunkIndex = 0;
        int inFlightChunks = 0;
        final boolean[] acknowledged;
        long lastActivity = System.currentTimeMillis();

        TransferSession(TransferRequest request, int chunkSize) {
            this.request = request;
            this.chunkSize = chunkSize;
            this.totalChunks = Math.max(1, (int) Math.ceil((double) request.data.length / chunkSize));
            this.acknowledged = new boolean[totalChunks];
        }

        public boolean isFinished() {
            for (boolean ack : acknowledged) {
                if (!ack) return false;
            }
            return true;
        }
    }

    public TransferScheduler(ResourceTransferPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy must not be null");
    }

    public synchronized void enqueue(UUID clientId, TransferRequest request) {
        if (request.data.length > Math.min(policy.maxSingleResourceSize(), ChunkAssembler.MAX_RESOURCE_BYTES)) throw new IllegalArgumentException("Resource too large");
        if (policy.chunkSize() > ResourceChunk.MAX_CHUNK_BYTES) throw new IllegalArgumentException("Chunk policy exceeds wire limit");
        ClientTransferQueue queue = clientQueues.computeIfAbsent(clientId, id -> new ClientTransferQueue(id, policy));
        queue.activeSessions.removeIf(s -> s.request.resourceId().equals(request.resourceId()) && !s.request.hash().equals(request.hash()));
        queue.pendingQueue.removeIf(s -> s.request.resourceId().equals(request.resourceId()) && !s.request.hash().equals(request.hash()));

        // Avoid duplicate active/pending transfers for the exact same resource
        for (TransferSession active : queue.activeSessions) {
            if (active.request.resourceId().equals(request.resourceId())) {
                return;
            }
        }
        for (TransferSession pending : queue.pendingQueue) {
            if (pending.request.resourceId().equals(request.resourceId())) {
                return;
            }
        }

        long queuedBytes = queue.activeSessions.stream().mapToLong(s -> s.request.data.length).sum()
                + queue.pendingQueue.stream().mapToLong(s -> s.request.data.length).sum();
        if (queue.activeSessions.size() + queue.pendingQueue.size() >= 16 || queuedBytes + request.data.length > 32L * 1024 * 1024)
            throw new IllegalArgumentException("Client resource queue is full");
        queue.pendingQueue.add(new TransferSession(request, policy.chunkSize()));
    }

    public synchronized Optional<ResourceChunk> pollNextChunk(UUID clientId) {
        ClientTransferQueue queue = clientQueues.get(clientId);
        if (queue == null) return Optional.empty();
        queue.activeSessions.removeIf(s -> System.currentTimeMillis() - s.lastActivity > 60_000);
        queue.pendingQueue.removeIf(s -> System.currentTimeMillis() - s.lastActivity > 60_000);

        // 1. Promote pending sessions to active if capacity permits
        while (queue.activeSessions.size() < policy.maxConcurrentTransfersPerClient() && !queue.pendingQueue.isEmpty()) {
            queue.activeSessions.add(queue.pendingQueue.poll());
        }

        if (queue.activeSessions.isEmpty()) {
            return Optional.empty();
        }

        // 2. Iterate active sessions to find one ready to transmit a chunk
        for (TransferSession session : queue.activeSessions) {
            if (session.nextChunkIndex < session.totalChunks && session.inFlightChunks < policy.maxInFlightChunks()) {
                int start = session.nextChunkIndex * session.chunkSize;
                int end = Math.min(start + session.chunkSize, session.request.data.length);
                int chunkLen = Math.max(0, end - start);

                // Bandwidth check
                if (!queue.throttler.tryConsume(chunkLen)) {
                    // Throttled this tick
                    continue;
                }

                byte[] chunkData = Arrays.copyOfRange(session.request.data, start, end);
                int chunkIdx = session.nextChunkIndex;
                session.nextChunkIndex++;
                session.inFlightChunks++;
                session.lastActivity = System.currentTimeMillis();

                return Optional.of(new ResourceChunk(
                        session.request.resourceId(),
                        session.request.hash(),
                        chunkIdx,
                        session.totalChunks,
                        chunkData
                ));
            }
        }

        return Optional.empty();
    }

    public synchronized void acknowledgeChunk(UUID clientId, ResourceId resourceId, int chunkIndex) {
        acknowledgeChunk(clientId, resourceId, null, chunkIndex);
    }

    public synchronized void acknowledgeChunk(UUID clientId, ResourceId resourceId, String hash, int chunkIndex) {
        ClientTransferQueue queue = clientQueues.get(clientId);
        if (queue == null) return;

        for (int i = 0; i < queue.activeSessions.size(); i++) {
            TransferSession session = queue.activeSessions.get(i);
            if (session.request.resourceId().equals(resourceId) && (hash == null || hash.equals(session.request.hash()))) {
                if (chunkIndex >= 0 && chunkIndex < session.nextChunkIndex) {
                    if (!session.acknowledged[chunkIndex]) {
                        session.acknowledged[chunkIndex] = true;
                        session.inFlightChunks = Math.max(0, session.inFlightChunks - 1);
                        session.lastActivity = System.currentTimeMillis();
                    }
                }
                if (session.isFinished()) {
                    queue.activeSessions.remove(i);
                }
                break;
            }
        }
    }

    public synchronized void onClientDisconnect(UUID clientId) {
        clientQueues.remove(clientId);
    }
    public synchronized boolean hasTransfer(UUID client, ResourceId id, String hash) {
        var q = clientQueues.get(client);
        return q != null && (q.activeSessions.stream().anyMatch(s -> s.request.resourceId().equals(id) && s.request.hash().equals(hash))
                || q.pendingQueue.stream().anyMatch(s -> s.request.resourceId().equals(id) && s.request.hash().equals(hash)));
    }

    public synchronized int getPendingCount(UUID clientId) {
        ClientTransferQueue q = clientQueues.get(clientId);
        return q != null ? q.pendingQueue.size() : 0;
    }

    public synchronized int getActiveCount(UUID clientId) {
        ClientTransferQueue q = clientQueues.get(clientId);
        return q != null ? q.activeSessions.size() : 0;
    }
}
