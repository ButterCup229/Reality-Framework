package com.reality.common.resource.cache;

import com.reality.common.resource.manifest.ServerResourceManager;
import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceTransferPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class ClientResourceCacheConcurrencyTest {
    @TempDir Path directory;

    @Test void lateSuccessfulReadCannotResurrectAClearedEntryOrMapping() throws Exception {
        var read = new CountDownLatch(1); var resume = new CountDownLatch(1);
        var cache = blockingCache(read, resume); var id = ResourceId.parse("reality:test.png");
        byte[] bytes = {1, 2, 3}; var hash = ServerResourceManager.computeSha256(bytes);
        cache.putResource(id, hash, bytes);
        try (var worker = Executors.newSingleThreadExecutor()) {
            var future = worker.submit(() -> cache.getResource(id, hash));
            try {
                assertTrue(read.await(5, TimeUnit.SECONDS));
                cache.clear();
            } finally { resume.countDown(); }
            assertArrayEquals(bytes, future.get(5, TimeUnit.SECONDS).orElseThrow());
        }
        assertEquals(0, cache.getCachedEntriesCount()); assertEquals(0, cache.getTotalCacheSize());
        assertTrue(cache.getCachedHash(id).isEmpty());
        cache.putResource(id, hash, bytes);
        assertEquals(bytes.length, cache.getTotalCacheSize()); assertEquals(1, cache.getCachedEntriesCount());
    }

    @Test void corruptOldReadCannotDeleteARepairedDownload() throws Exception {
        var read = new CountDownLatch(1); var resume = new CountDownLatch(1);
        var cache = blockingCache(read, resume); var id = ResourceId.parse("reality:test.png");
        byte[] bytes = {1, 2, 3}; var hash = ServerResourceManager.computeSha256(bytes);
        cache.putResource(id, hash, bytes);
        Files.write(directory.resolve(hash + ".bin"), new byte[]{9, 9, 9});
        try (var worker = Executors.newSingleThreadExecutor()) {
            var future = worker.submit(() -> cache.getResource(id, hash));
            try {
                assertTrue(read.await(5, TimeUnit.SECONDS));
                cache.putResource(id, hash, bytes);
            } finally { resume.countDown(); }
            assertTrue(future.get(5, TimeUnit.SECONDS).isEmpty());
        }
        assertEquals(bytes.length, cache.getTotalCacheSize()); assertEquals(1, cache.getCachedEntriesCount());
        assertArrayEquals(bytes, cache.getResource(id, hash).orElseThrow());
        assertEquals(hash, cache.getCachedHash(id).orElseThrow());
    }

    @Test void lateReadOfOldHashCannotRollBackAnIdsNewMapping() throws Exception {
        var read = new CountDownLatch(1); var resume = new CountDownLatch(1);
        var cache = blockingCache(read, resume); var id = ResourceId.parse("reality:test.png");
        byte[] original = {1, 2, 3}, replacement = {4, 5, 6};
        var oldHash = ServerResourceManager.computeSha256(original);
        var newHash = ServerResourceManager.computeSha256(replacement);
        cache.putResource(id, oldHash, original);
        try (var worker = Executors.newSingleThreadExecutor()) {
            var future = worker.submit(() -> cache.getResource(id, oldHash));
            try {
                assertTrue(read.await(5, TimeUnit.SECONDS));
                cache.putResource(id, newHash, replacement);
            } finally { resume.countDown(); }
            assertArrayEquals(original, future.get(5, TimeUnit.SECONDS).orElseThrow());
        }
        assertEquals(2, cache.getCachedEntriesCount()); assertEquals(6, cache.getTotalCacheSize());
        assertEquals(newHash, cache.getCachedHash(id).orElseThrow());
        assertArrayEquals(replacement, cache.getResource(id, newHash).orElseThrow());
    }

    private ClientResourceCache blockingCache(CountDownLatch read, CountDownLatch resume) {
        return new ClientResourceCache(directory, ResourceTransferPolicy.DEFAULT, path -> {
            byte[] bytes = Files.readAllBytes(path);
            read.countDown();
            try {
                if (!resume.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("Timed out waiting for test writer");
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt(); throw new java.io.IOException(error);
            }
            return bytes;
        });
    }
}
