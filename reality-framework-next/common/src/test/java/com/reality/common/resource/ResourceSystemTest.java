package com.reality.common.resource;

import com.reality.common.resource.cache.ClientResourceCache;
import com.reality.common.resource.fallback.ResourceFallbackProvider;
import com.reality.common.resource.manifest.ManifestDiff;
import com.reality.common.resource.manifest.ServerResourceManager;
import com.reality.common.resource.transfer.ChunkAssembler;
import com.reality.common.resource.transfer.ResourceChunk;
import com.reality.common.resource.transfer.TokenBucketThrottler;
import com.reality.common.resource.transfer.TransferScheduler;
import com.reality.core.resource.ResourceDescriptor;
import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceManifest;
import com.reality.core.resource.ResourcePriority;
import com.reality.core.resource.ResourceTransferPolicy;
import com.reality.core.resource.ResourceType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ResourceSystemTest {

    @TempDir
    Path tempDir;

    private Path assetsDir;
    private Path cacheDir;
    private ResourceTransferPolicy policy;
    private ServerResourceManager serverManager;
    private ClientResourceCache clientCache;

    @BeforeEach
    void setUp() {
        assetsDir = tempDir.resolve("assets");
        cacheDir = tempDir.resolve("cache");
        policy = new ResourceTransferPolicy(
                1024 * 1024,      // 1 MB max single
                10 * 1024 * 1024, // 10 MB max world
                5 * 1024 * 1024,  // 5 MB max cache
                64 * 1024,        // 64 KB/s
                2,                // 2 concurrent transfers
                4,                // 4 in-flight chunks
                1024              // 1 KB chunk size for testing
        );
        serverManager = new ServerResourceManager(assetsDir, policy);
        clientCache = new ClientResourceCache(cacheDir, policy);
    }

    @Test
    void testManifestDiffCalculation() throws IOException {
        Files.createDirectories(assetsDir);
        Path testPng = assetsDir.resolve("textures/test.png");
        Files.createDirectories(testPng.getParent());
        Files.write(testPng, new byte[]{1, 2, 3, 4});

        ResourceManifest manifest = serverManager.buildManifest();
        assertEquals(1, manifest.size());

        ResourceId testId = ResourceId.of("reality", "textures/test.png");
        ResourceDescriptor desc = manifest.find(testId).orElseThrow();

        // 1. Missing in cache
        ManifestDiff diff1 = ManifestDiff.calculate(manifest, id -> Optional.empty());
        assertEquals(1, diff1.missing().size());
        assertEquals(0, diff1.updated().size());
        assertEquals(0, diff1.unchanged().size());
        assertFalse(diff1.isUpToDate());

        // 2. Exact match in cache
        ManifestDiff diff2 = ManifestDiff.calculate(manifest, id -> Optional.of(desc.hash()));
        assertEquals(0, diff2.missing().size());
        assertEquals(0, diff2.updated().size());
        assertEquals(1, diff2.unchanged().size());
        assertTrue(diff2.isUpToDate());

        // 3. Different hash in cache
        ManifestDiff diff3 = ManifestDiff.calculate(manifest, id -> Optional.of("old_stale_hash"));
        assertEquals(0, diff3.missing().size());
        assertEquals(1, diff3.updated().size());
        assertEquals(0, diff3.unchanged().size());
        assertFalse(diff3.isUpToDate());
    }

    @Test
    void testClientCacheHitAndEviction() throws IOException {
        ResourceId id1 = ResourceId.of("reality", "res1.bin");
        byte[] data1 = "resource data 1".getBytes(StandardCharsets.UTF_8);
        String hash1 = ServerResourceManager.computeSha256(data1);

        assertFalse(clientCache.hasResource(id1, hash1));
        clientCache.putResource(id1, hash1, data1);
        assertTrue(clientCache.hasResource(id1, hash1));

        Optional<byte[]> cached = clientCache.getResource(id1, hash1);
        assertTrue(cached.isPresent());
        assertArrayEquals(data1, cached.get());

        // Corrupted file test: write invalid bytes into cache file
        Path cacheFile = cacheDir.resolve(hash1.toLowerCase() + ".bin");
        Files.write(cacheFile, new byte[]{9, 9, 9});
        Optional<byte[]> corruptRead = clientCache.getResource(id1, hash1);
        assertTrue(corruptRead.isEmpty());
        assertFalse(Files.exists(cacheFile)); // Should have been deleted
    }

    @Test
    void testChunkSplittingAndReconstruction() {
        ChunkAssembler assembler = new ChunkAssembler();
        ResourceId id = ResourceId.of("reality", "bigfile.dat");
        byte[] original = new byte[3500]; // will split into 4 chunks (1024, 1024, 1024, 428)
        for (int i = 0; i < original.length; i++) {
            original[i] = (byte) (i % 127);
        }
        String expectedHash = ServerResourceManager.computeSha256(original);

        int chunkSize = 1024;
        int totalChunks = (int) Math.ceil((double) original.length / chunkSize);

        // Feed chunks in out-of-order sequence (e.g. 2, 0, 3, 1)
        int[] order = new int[]{2, 0, 3, 1};
        Optional<byte[]> result = Optional.empty();

        for (int idx : order) {
            int start = idx * chunkSize;
            int end = Math.min(start + chunkSize, original.length);
            byte[] part = new byte[end - start];
            System.arraycopy(original, start, part, 0, part.length);

            ResourceChunk chunk = new ResourceChunk(id, expectedHash, idx, totalChunks, part);
            result = assembler.acceptChunk(chunk);
        }

        assertTrue(result.isPresent());
        assertArrayEquals(original, result.get());
    }

    @Test
    void testInvalidHashRejection() {
        ChunkAssembler assembler = new ChunkAssembler();
        ResourceId id = ResourceId.of("reality", "tampered.dat");
        byte[] actual = "tampered data".getBytes(StandardCharsets.UTF_8);
        String fakeHash = "0000000000000000000000000000000000000000000000000000000000000000";

        ResourceChunk chunk = new ResourceChunk(id, fakeHash, 0, 1, actual);
        assertThrows(SecurityException.class, () -> assembler.acceptChunk(chunk));
    }

    @Test
    void testTokenBucketThrottler() {
        TokenBucketThrottler throttler = new TokenBucketThrottler(1000); // 1000 bytes/sec
        assertTrue(throttler.tryConsume(500));
        assertTrue(throttler.tryConsume(500));
        assertFalse(throttler.tryConsume(500)); // Out of tokens
    }

    @Test
    void testTransferSchedulerPriority() {
        TransferScheduler scheduler = new TransferScheduler(policy);
        UUID client = UUID.randomUUID();

        byte[] lowPriorityData = "low priority data".getBytes(StandardCharsets.UTF_8);
        byte[] highPriorityData = "high priority data".getBytes(StandardCharsets.UTF_8);

        ResourceId lowId = ResourceId.of("reality", "low.dat");
        ResourceId highId = ResourceId.of("reality", "high.dat");

        // Enqueue LOW first, then HIGH
        scheduler.enqueue(client, new TransferScheduler.TransferRequest(
                lowId, ServerResourceManager.computeSha256(lowPriorityData), lowPriorityData,
                ResourcePriority.FAR, System.currentTimeMillis()
        ));

        scheduler.enqueue(client, new TransferScheduler.TransferRequest(
                highId, ServerResourceManager.computeSha256(highPriorityData), highPriorityData,
                ResourcePriority.HELD_OR_UI, System.currentTimeMillis() + 10
        ));

        // When polling, HIGH priority should be scheduled first!
        Optional<ResourceChunk> chunk1 = scheduler.pollNextChunk(client);
        assertTrue(chunk1.isPresent());
        assertEquals(highId, chunk1.get().resourceId());
    }

    @Test
    void testFallbackProviderSafety() {
        byte[] tex = ResourceFallbackProvider.getFallbackData(ResourceId.of("reality", "missing.png"), ResourceType.TEXTURE);
        assertNotNull(tex);
        assertTrue(tex.length > 0);

        byte[] model = ResourceFallbackProvider.getFallbackData(ResourceId.of("reality", "missing.json"), ResourceType.MODEL);
        assertNotNull(model);
        assertTrue(new String(model, StandardCharsets.UTF_8).contains("minecraft:block/cube_all"));
    }
}
