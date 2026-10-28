package com.reality.common.resource.manifest;

import com.reality.core.resource.ResourceDescriptor;
import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceManifest;
import com.reality.core.resource.ResourceTransferPolicy;
import com.reality.core.resource.ResourceType;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * Server-side manager that scans local world assets, caches SHA-256 hashes incrementally
 * based on file modification times, and produces ResourceManifest.
 */
public class ServerResourceManager {

    private final Path assetsDir;
    private final ResourceTransferPolicy policy;
    private final Map<Path, FileHashCache> hashCache = new ConcurrentHashMap<>();
    private final AtomicLong manifestVersion = new AtomicLong(1);

    private record FileHashCache(long lastModified, long size, String hash) {}

    public ServerResourceManager(Path assetsDir, ResourceTransferPolicy policy) {
        this.assetsDir = Objects.requireNonNull(assetsDir, "assetsDir must not be null").toAbsolutePath().normalize();
        this.policy = Objects.requireNonNull(policy, "policy must not be null");
    }

    public synchronized ResourceManifest buildManifest() throws IOException {
        if (!Files.exists(assetsDir)) {
            Files.createDirectories(assetsDir);
            return ResourceManifest.empty();
        }

        List<ResourceDescriptor> descriptors = new ArrayList<>();
        long totalWorldSize = 0;

        try (Stream<Path> stream = Files.walk(assetsDir)) {
            List<Path> files = stream.filter(Files::isRegularFile).toList();
            for (Path file : files) {
                if (descriptors.size() >= 1024) break;
                if (!file.toRealPath().startsWith(assetsDir.toRealPath())) continue;
                Path relative = assetsDir.relativize(file);
                String relPathStr = relative.toString().replace('\\', '/');

                if (relPathStr.startsWith(".") || relPathStr.contains("/.")) {
                    continue; // Skip hidden files
                }

                long size = Files.size(file);
                if (size > policy.maxSingleResourceSize()) {
                    System.err.println("[Reality Resource] Skipping oversized resource: " + relPathStr + " (" + size + " bytes)");
                    continue;
                }

                totalWorldSize += size;
                if (totalWorldSize > policy.maxWorldTotalSize()) {
                    System.err.println("[Reality Resource] World total asset size exceeded limit (" + policy.maxWorldTotalSize() + " bytes)");
                    break;
                }

                long lastModified = Files.getLastModifiedTime(file).toMillis();
                String hash = getOrComputeHash(file, lastModified, size);

                ResourceId id;
                try { id = ResourceId.of("reality", relPathStr); }
                catch (IllegalArgumentException invalidName) { continue; }
                ResourceType type = ResourceType.fromPath(relPathStr);

                descriptors.add(new ResourceDescriptor(id, relPathStr, hash, size, type, manifestVersion.get()));
            }
        }

        return ResourceManifest.of(manifestVersion.get(), descriptors);
    }

    public void incrementVersion() {
        manifestVersion.incrementAndGet();
    }

    public Optional<byte[]> getResourceBytes(ResourceId id) throws IOException {
        Path target = resolvePath(id);
        if (target != null && Files.isRegularFile(target)) {
            if (!target.toRealPath().startsWith(assetsDir.toRealPath())) throw new IOException("Resource escapes assets directory");
            int limit = (int)Math.min(policy.maxSingleResourceSize(), 10L * 1024 * 1024);
            try (var input = Files.newInputStream(target)) {
                byte[] data = input.readNBytes(limit + 1);
                if (data.length > limit) throw new IOException("Resource grew beyond size limit");
                return Optional.of(data);
            }
        }
        return Optional.empty();
    }

    public Path resolvePath(ResourceId id) {
        if (id == null || !id.namespace().equals("reality")) return null;
        String path = id.path();
        Path candidate = assetsDir.resolve(path).normalize();
        if (!candidate.startsWith(assetsDir)) {
            return null; // Prevent path traversal attack
        }
        return candidate;
    }

    private String getOrComputeHash(Path file, long lastModified, long size) throws IOException {
        FileHashCache cached = hashCache.get(file);
        if (cached != null && cached.lastModified == lastModified && cached.size == size) {
            return cached.hash;
        }

        String hash = computeSha256(file);
        hashCache.put(file, new FileHashCache(lastModified, size, hash));
        return hash;
    }

    public static String computeSha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm not available", e);
        }
    }

    public static String computeSha256(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm not available", e);
        }
    }
}
