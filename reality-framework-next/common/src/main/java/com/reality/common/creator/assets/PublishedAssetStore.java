package com.reality.common.creator.assets;


import com.reality.core.resource.ResourceId;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable content-addressed bundles. Does not publish blueprints or mutate the authoring draft. */
public final class PublishedAssetStore {
    private final Path assetsDir, publishedDir;
    @FunctionalInterface interface BeforePublish { void run(Path stagedBundle) throws IOException; }
    private final BeforePublish beforePublish;
    public record Published(String bundleHash, Map<String, ResourceId> assetsByHash,
                            Map<AssetBundle.Reference, ResourceId> references) {
        public Published { assetsByHash = Map.copyOf(assetsByHash); references = Map.copyOf(references); }
    }
    private record FileIdentity(Object key, Path realPath, FileTime created, FileTime modified, long size, boolean directory) {}
    private record CreatedFile(Path path, FileIdentity identity, String hash) {}

    /** Pure address planning for blueprint validation. Does not create directories, locks or files. */
    public static Published plan(AssetBundle prepared) {
        Objects.requireNonNull(prepared);
        if (prepared.assetsByHash().isEmpty()) return new Published("", Map.of(), Map.of());
        var hashes = prepared.assetsByHash().keySet().stream().sorted().toList();
        String bundle = AssetPayloads.sha256(("reality-external-assets-v1\n" + String.join("\n", hashes)).getBytes(StandardCharsets.UTF_8));
        return result(prepared, bundle);
    }

    /** Pass the already-resolved world/reality/assets directory, never a client cache or source directory. */
    public PublishedAssetStore(Path assetsDir) {
        this(assetsDir, staged -> {});
    }
    PublishedAssetStore(Path assetsDir, BeforePublish beforePublish) {
        this.assetsDir = Objects.requireNonNull(assetsDir).toAbsolutePath().normalize();
        this.publishedDir = this.assetsDir.resolve("external");
        this.beforePublish = Objects.requireNonNull(beforePublish);
        if (this.assetsDir.getParent() == null) throw new IllegalArgumentException("Assets directory cannot be a filesystem root");
    }

    /** All images become visible through one same-filesystem directory rename, or no bundle is published. */
    public Published commit(AssetBundle prepared) throws IOException {
        Objects.requireNonNull(prepared);
        var result = plan(prepared);
        if (prepared.assetsByHash().isEmpty()) return result;
        var hashes = prepared.assetsByHash().keySet().stream().sorted().toList();
        String bundle = result.bundleHash();
        // Serialize in this JVM as overlapping FileLocks throw instead of waiting. The file lock also
        // coordinates independent publishers using this store in another process.
        synchronized (PublishedAssetStore.class) {
            createDirectoriesSafely(publishedDir);
            Path lockPath = publishedDir.resolve(".publish.lock"); assertSafe(lockPath);
            try (var channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                 var ignored = channel.lock()) {
                assertSafe(publishedDir); assertSafe(lockPath);
                Path target = publishedDir.resolve(bundle); assertSafe(target);
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) { verifyExisting(target, prepared); return result; }
                Path staging = Files.createTempDirectory(publishedDir, ".staging-");
                FileIdentity stagingKey = identity(staging);
                var createdFiles = new ArrayList<CreatedFile>();
                Throwable primaryFailure = null;
                try {
                    assertSafe(staging);
                    for (String hash : hashes) {
                        var asset = prepared.assetsByHash().get(hash); byte[] bytes = asset.bytes();
                        if (!hash.equals(AssetPayloads.sha256(bytes))) throw new IOException("Prepared asset hash changed");
                        Path file = staging.resolve(hash + asset.extension()); assertSafe(file);
                        try (var output = FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                            FileIdentity key = identity(file);
                            createdFiles.add(new CreatedFile(file, key, null));
                            ByteBuffer data = ByteBuffer.wrap(bytes);
                            while (data.hasRemaining()) output.write(data);
                            output.force(true);
                        }
                        // Windows may finalize last-write time only when the writing handle closes.
                        createdFiles.set(createdFiles.size() - 1, new CreatedFile(file, identity(file), hash));
                    }
                    // Recheck immediately before publication. Never use REPLACE_EXISTING and never
                    // fall back to per-file copying, which would expose a partially valid bundle.
                    beforePublish.run(staging);
                    assertSafe(staging); assertSafe(target);
                    requireSameFile(staging, stagingKey);
                    for (CreatedFile created : createdFiles) {
                        assertSafe(created.path()); requireSameFile(created.path(), created.identity());
                    }
                    // The staged bytes/list may have changed since creation (including via a local
                    // watcher). Never publish altered or injected files as a verified bundle.
                    verifyExisting(staging, prepared);
                    if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) { verifyExisting(target, prepared); return result; }
                    try { Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE); }
                    catch (FileAlreadyExistsException raced) { verifyExisting(target, prepared); }
                    catch (AtomicMoveNotSupportedException unsupported) { throw new IOException("World assets filesystem does not support atomic bundle publication", unsupported); }
                    return result;
                } catch (IOException | RuntimeException | Error failure) {
                    primaryFailure = failure;
                    throw failure;
                } finally {
                    // Delete only exact paths created by this invocation. A completed bundle and any
                    // pre-existing files are never rollback targets, even if blueprint publishing fails later.
                    try { cleanup(staging, stagingKey, createdFiles); }
                    catch (IOException cleanupFailure) {
                        if (primaryFailure != null) primaryFailure.addSuppressed(cleanupFailure);
                        else throw cleanupFailure;
                    }
                }
            }
        }
    }

    private static Published result(AssetBundle prepared, String bundle) {
        var assets = new LinkedHashMap<String, ResourceId>();
        prepared.assetsByHash().keySet().stream().sorted().forEach(hash ->
                assets.put(hash, ResourceId.of("reality", "external/" + bundle + "/" + hash + prepared.assetsByHash().get(hash).extension())));
        var references = new LinkedHashMap<AssetBundle.Reference, ResourceId>();
        prepared.references().forEach((reference, hash) -> references.put(reference, assets.get(hash)));
        return new Published(bundle, assets, references);
    }

    private void verifyExisting(Path target, AssetBundle prepared) throws IOException {
        assertSafe(target);
        if (!Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Published bundle path is not a directory");
        var expected = new java.util.HashSet<String>();
        for (var asset : prepared.assetsByHash().values()) {
            String name = asset.hash() + asset.extension(); expected.add(name); Path file = target.resolve(name); assertSafe(file);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !sameBytes(file, asset.bytes()))
                throw new IOException("Existing published asset differs; preserved without overwrite: " + name);
        }
        try (var entries = Files.list(target)) {
            var remaining = new java.util.HashSet<>(expected);
            var iterator = entries.iterator();
            while (iterator.hasNext()) {
                if (!remaining.remove(iterator.next().getFileName().toString()))
                    throw new IOException("Existing published bundle contains unexpected files; preserved");
            }
            if (!remaining.isEmpty()) throw new IOException("Existing published bundle is incomplete; preserved");
        }
    }

    private void createDirectoriesSafely(Path directory) throws IOException {
        assertSafe(directory);
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Assets parent is not a directory");
            return;
        }
        Path parent = directory.getParent();
        if (parent != null) createDirectoriesSafely(parent);
        try { Files.createDirectory(directory); } catch (FileAlreadyExistsException raced) { /* validate below */ }
        assertSafe(directory);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Assets path is not a directory");
    }

    /** Reject links in every existing ancestor, including redirected Windows junction paths. */
    private void assertSafe(Path path) throws IOException {
        Path normalized = path.toAbsolutePath().normalize();
        if (!(normalized.startsWith(assetsDir) || assetsDir.startsWith(normalized))) throw new IOException("Asset path escapes its root");
        for (Path current = normalized; current != null; current = current.getParent()) {
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) continue;
            var attributes = Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attributes.isSymbolicLink() || attributes.isOther() || !current.toRealPath().equals(current))
                throw new IOException("Linked or redirected asset path is not permitted: " + current);
        }
    }

    private static FileIdentity identity(Path path) throws IOException {
        var attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attrs.isSymbolicLink() || attrs.isOther()) throw new IOException("Linked staged path is not permitted");
        return new FileIdentity(attrs.fileKey(), path.toRealPath(), attrs.creationTime(), attrs.lastModifiedTime(), attrs.size(), attrs.isDirectory());
    }

    private static void requireSameFile(Path path, FileIdentity expected) throws IOException {
        var actual = identity(path);
        // Windows BasicFileAttributes intentionally has no fileKey. Retain conservative path,
        // creation/type and finalized-file timestamp/size checks there, then verify exact bytes.
        // This detects accidental replacement; it is not an OS sandbox against a hostile process
        // with write access to the same world and the ability to forge file timestamps.
        boolean same = expected.realPath().equals(actual.realPath()) && expected.directory() == actual.directory()
                && expected.created().equals(actual.created());
        if (expected.key() != null) same &= expected.key().equals(actual.key());
        if (!expected.directory()) same &= expected.modified().equals(actual.modified()) && expected.size() == actual.size();
        if (!same)
            throw new IOException("Cannot prove ownership of staged path; preserved: " + path.getFileName());
    }

    private static boolean sameBytes(Path file, byte[] expected) throws IOException {
        // A racing symlink or a concurrently enlarged file must not trigger external/unbounded reads.
        try (var input = FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            if (input.size() != expected.length) return false;
            var bytes = ByteBuffer.allocate(expected.length);
            while (bytes.hasRemaining()) if (input.read(bytes) < 0) return false;
            return input.size() == expected.length && Arrays.equals(bytes.array(), expected);
        }
    }

    private void cleanup(Path staging, FileIdentity stagingKey, List<CreatedFile> createdFiles) throws IOException {
        if (!Files.exists(staging, LinkOption.NOFOLLOW_LINKS)) return;
        assertSafe(staging);
        requireSameFile(staging, stagingKey);
        IOException failure = null;
        for (CreatedFile created : createdFiles) {
            Path path = created.path();
            try {
                if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) continue;
                assertSafe(path); requireSameFile(path, created.identity());
                if (created.hash() != null) {
                    long size = Files.size(path);
                    if (size > AssetPayloads.MAX_OUTPUT_BYTES) throw new IOException("Modified staged file preserved");
                    try (var input = Files.newInputStream(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                        byte[] bytes = input.readNBytes(AssetPayloads.MAX_OUTPUT_BYTES + 1);
                        if (!created.hash().equals(AssetPayloads.sha256(bytes))) throw new IOException("Modified staged file preserved");
                    }
                }
                Files.deleteIfExists(path);
            }
            catch (IOException e) { if (failure == null) failure = e; else failure.addSuppressed(e); }
        }
        try { assertSafe(staging); Files.deleteIfExists(staging); }
        catch (IOException e) { if (failure == null) failure = e; else failure.addSuppressed(e); }
        if (failure != null) throw failure;
    }
}
