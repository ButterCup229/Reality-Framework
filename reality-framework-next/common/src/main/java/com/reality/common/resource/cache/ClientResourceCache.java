package com.reality.common.resource.cache;

import com.reality.common.resource.manifest.ServerResourceManager;
import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceTransferPolicy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * Manages client-side resource cache with SHA-256 validation and LRU eviction.
 */
public class ClientResourceCache {

    private final Path cacheDir;
    private final ResourceTransferPolicy policy;
    @FunctionalInterface interface FileReader { byte[] read(Path path) throws IOException; }
    private final FileReader reader;
    private final Map<String, CacheEntry> cacheByHash = new ConcurrentHashMap<>();
    private final Map<ResourceId, String> idToHash = new ConcurrentHashMap<>();
    private final AtomicLong currentTotalSize = new AtomicLong(0);

    public ClientResourceCache(Path cacheDir, ResourceTransferPolicy policy) {
        this(cacheDir, policy, Files::readAllBytes);
    }

    ClientResourceCache(Path cacheDir, ResourceTransferPolicy policy, FileReader reader) {
        this.cacheDir = Objects.requireNonNull(cacheDir, "cacheDir must not be null");
        this.policy = Objects.requireNonNull(policy, "policy must not be null");
        this.reader = Objects.requireNonNull(reader, "reader must not be null");
        init();
    }

    private synchronized void init() {
        try {
            Files.createDirectories(cacheDir);
            try (Stream<Path> stream = Files.list(cacheDir)) {
                List<Path> files = stream.filter(Files::isRegularFile).toList();
                for (Path file : files) {
                    String name = file.getFileName().toString();
                    if (name.endsWith(".bin")) {
                        String hash = name.substring(0, name.length() - 4);
                        long size = Files.size(file);
                        long lastModified = Files.getLastModifiedTime(file).toMillis();
                        cacheByHash.put(hash.toLowerCase(), new CacheEntry(null, hash, size, file, lastModified));
                        currentTotalSize.addAndGet(size);
                    }
                }
            }
        } catch (IOException e) {
            System.err.println("[Reality Cache] Failed to initialize cache directory: " + e.getMessage());
        }
    }

    public boolean hasResource(ResourceId id, String expectedHash) {
        if (expectedHash == null) return false;
        String lowerHash = expectedHash.toLowerCase();
        CacheEntry entry = cacheByHash.get(lowerHash);
        if (entry == null) return false;
        return Files.isRegularFile(entry.filePath());
    }

    public Optional<String> getCachedHash(ResourceId id) {
        return Optional.ofNullable(idToHash.get(id));
    }

    public synchronized void registerIdHashMapping(ResourceId id, String hash) {
        if (id != null && hash != null) {
            idToHash.put(id, hash.toLowerCase());
        }
    }

    public Optional<byte[]> getResource(ResourceId id, String expectedHash) {
        if (expectedHash == null) return Optional.empty();
        String lowerHash = expectedHash.toLowerCase();
        CacheEntry entry = cacheByHash.get(lowerHash);
        if (entry == null) return Optional.empty();

        try {
            if (Files.size(entry.filePath()) > policy.maxSingleResourceSize()) return Optional.empty();
            byte[] data = reader.read(entry.filePath());
            String computed = ServerResourceManager.computeSha256(data);
            if (!computed.equalsIgnoreCase(lowerHash)) {
                System.err.println("[Reality Cache] Hash mismatch on cache read for " + id + ", discarding corrupt read");
                deleteEntryIfCurrent(lowerHash, entry);
                return Optional.empty();
            }
            // IO stays off the owner lock. A concurrent eviction/clear/replacement must
            // not be undone by a late reader, nor change the counted cache size.
            touchIfCurrent(lowerHash, entry, id);
            return Optional.of(data);
        } catch (IOException e) {
            System.err.println("[Reality Cache] Failed to read cached file for " + id + ": " + e.getMessage());
            return Optional.empty();
        }
    }

    private synchronized void touchIfCurrent(String hash, CacheEntry entry, ResourceId id) {
        cacheByHash.replace(hash, entry,
                new CacheEntry(id, hash, entry.size(), entry.filePath(), System.currentTimeMillis()));
        // A hash-addressed read is not an authoritative ID update. In particular, an
        // old async read must not roll an ID back after putResource publishes a new hash.
    }

    private synchronized void deleteEntryIfCurrent(String hash, CacheEntry entry) {
        // A fresh validated download may already have repaired the file we read.
        if (cacheByHash.get(hash) == entry) deleteEntry(hash);
    }

    public synchronized void putResource(ResourceId id, String expectedHash, byte[] data) throws IOException {
        Objects.requireNonNull(expectedHash, "expectedHash must not be null");
        Objects.requireNonNull(data, "data must not be null");
        if (data.length > policy.maxSingleResourceSize()) throw new IOException("Resource exceeds cache single-file limit");

        String computedHash = ServerResourceManager.computeSha256(data);
        if (!computedHash.equalsIgnoreCase(expectedHash)) {
            throw new IllegalArgumentException("Resource data SHA-256 mismatch! Expected: " + expectedHash + ", computed: " + computedHash);
        }

        String lowerHash = expectedHash.toLowerCase();
        Path targetFile = cacheDir.resolve(lowerHash + ".bin");

        // Write atomically or direct
        Files.createDirectories(cacheDir);
        Path temporary = Files.createTempFile(cacheDir, "resource-", ".part");
        try {
            Files.write(temporary, data);
            try { Files.move(temporary,targetFile,java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
            catch (java.nio.file.AtomicMoveNotSupportedException e) { Files.move(temporary,targetFile,java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temporary); }

        long size = data.length;
        CacheEntry old = cacheByHash.put(lowerHash, new CacheEntry(id, lowerHash, size, targetFile, System.currentTimeMillis()));
        if (old != null) {
            currentTotalSize.addAndGet(size - old.size());
        } else {
            currentTotalSize.addAndGet(size);
        }

        if (id != null) {
            idToHash.put(id, lowerHash);
        }

        enforceCacheLimit();
    }

    private synchronized void deleteEntry(String hash) {
        CacheEntry entry = cacheByHash.remove(hash);
        if (entry != null) {
            currentTotalSize.addAndGet(-entry.size());
            idToHash.entrySet().removeIf(mapping -> mapping.getValue().equals(hash));
            try {
                Files.deleteIfExists(entry.filePath());
            } catch (IOException ignored) {}
        }
    }

    private synchronized void enforceCacheLimit() {
        long limit = policy.maxClientCacheSize();
        if (currentTotalSize.get() <= limit) {
            return;
        }

        List<CacheEntry> sorted = cacheByHash.values().stream()
                .sorted(Comparator.comparingLong(CacheEntry::lastAccessedTime))
                .toList();

        for (CacheEntry entry : sorted) {
            if (currentTotalSize.get() <= limit) {
                break;
            }
            deleteEntry(entry.hash());
        }
    }

    public long getTotalCacheSize() {
        return currentTotalSize.get();
    }

    public int getCachedEntriesCount() {
        return cacheByHash.size();
    }

    public synchronized void clear() {
        for (String hash : List.copyOf(cacheByHash.keySet())) {
            deleteEntry(hash);
        }
        idToHash.clear();
    }
}
