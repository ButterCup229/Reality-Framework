package com.reality.common.creator.assets;

import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalAssetCompilerTest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PublishedAssetStoreTest {
    @TempDir Path temp;
    private AssetBundle prepared() throws Exception {
        return ExternalAssetCompiler.prepare(ExternalAssetCompilerTest.document(ExternalAssetCompilerTest.image("PNG"), "image/png"), "held");
    }
    @Test void publishesOneImmutableContentAddressedBundleAndReusesIt() throws Exception {
        Path root = temp.resolve("world/reality/assets"); var store = new PublishedAssetStore(root); var prepared = prepared();
        var plan = PublishedAssetStore.plan(prepared); assertFalse(Files.exists(root));
        var result = store.commit(prepared); assertEquals(plan, result); assertEquals(result, store.commit(prepared));
        var asset = prepared.assetsByHash().values().iterator().next(); var id = result.assetsByHash().get(asset.hash());
        assertEquals("reality", id.namespace()); assertTrue(id.path().matches("external/[a-f0-9]{64}/[a-f0-9]{64}\\.png"));
        assertArrayEquals(asset.bytes(), Files.readAllBytes(root.resolve(id.path())));
        assertEquals(1, result.references().size());
        try (var files = Files.walk(root)) { assertFalse(files.anyMatch(p -> p.getFileName().toString().startsWith(".staging-"))); }
    }
    @Test void changedExistingContentIsPreservedAndNeverOverwritten() throws Exception {
        Path root = temp.resolve("assets"); var store = new PublishedAssetStore(root); var prepared = prepared(); var published = store.commit(prepared);
        Path file = root.resolve(published.assetsByHash().values().iterator().next().path()); byte[] replaced = {7, 8, 9}; Files.write(file, replaced);
        assertThrows(IOException.class, () -> store.commit(prepared)); assertArrayEquals(replaced, Files.readAllBytes(file));
        try (var files = Files.walk(root)) { assertFalse(files.anyMatch(p -> p.getFileName().toString().startsWith(".staging-"))); }
    }
    @Test void unexpectedExistingFilesAndNonDirectoryParentsArePreserved() throws Exception {
        Path root = temp.resolve("assets"); var store = new PublishedAssetStore(root); var prepared = prepared(); var published = store.commit(prepared);
        Path extra = root.resolve("external").resolve(published.bundleHash()).resolve("do-not-delete.txt"); Files.writeString(extra, "keep");
        assertThrows(IOException.class, () -> store.commit(prepared)); assertEquals("keep", Files.readString(extra));
        Path blocked = temp.resolve("blocked"); Files.writeString(blocked, "keep");
        assertThrows(IOException.class, () -> new PublishedAssetStore(blocked.resolve("assets")).commit(prepared)); assertEquals("keep", Files.readString(blocked));
    }
    @Test void emptyPreparedAssetsDoNotCreateDirectories() throws Exception {
        Path root = temp.resolve("untouched/assets"); var result = new PublishedAssetStore(root).commit(new AssetBundle(Map.of(), Map.of(), List.of("held")));
        assertEquals("", result.bundleHash()); assertTrue(result.references().isEmpty()); assertFalse(Files.exists(root));
    }
    @Test void failedNewCommitCleansOnlyItsOwnStagingAndKeepsEarlierBundles() throws Exception {
        Path root = temp.resolve("assets"); var existing = new PublishedAssetStore(root).commit(prepared());
        Path historical = root.resolve(existing.assetsByHash().values().iterator().next().path()); byte[] original = Files.readAllBytes(historical);
        var different = ExternalAssetCompilerTest.document(ExternalAssetCompilerTest.image("PNG"), "image/png");
        var pixels = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB); pixels.setRGB(0, 0, 0xffff0000);
        var bytes = new java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(pixels, "PNG", bytes); pixels.flush();
        ExternalAssetCompilerTest.assets(different).set(0, ExternalAssetCompilerTest.asset("image", "texture", "image/png", bytes.toByteArray()));
        var next = ExternalAssetCompiler.prepare(different, "held");
        var failing = new PublishedAssetStore(root, staged -> { assertTrue(Files.isDirectory(staged)); throw new IOException("simulated pre-publish failure"); });
        assertThrows(IOException.class, () -> failing.commit(next)); assertArrayEquals(original, Files.readAllBytes(historical));
        try (var files = Files.list(root.resolve("external"))) {
            assertEquals(java.util.Set.of(existing.bundleHash(), ".publish.lock"), files.map(p -> p.getFileName().toString()).collect(java.util.stream.Collectors.toSet()));
        }
    }
    @Test void linkedRootOrPublishedFileCannotEscapeOrOverwriteHistoricalBytes() throws Exception {
        Path outside = temp.resolve("outside"); Files.createDirectories(outside); Path link = temp.resolve("linked-assets");
        try { Files.createSymbolicLink(link, outside); }
        catch (IOException | UnsupportedOperationException | SecurityException unsupported) { assumeTrue(false, "Host does not permit symbolic links"); }
        var prepared = prepared(); assertThrows(IOException.class, () -> new PublishedAssetStore(link).commit(prepared));
        try (var entries = Files.list(outside)) { assertEquals(0, entries.count()); }
        Path root = temp.resolve("actual-assets"); var store = new PublishedAssetStore(root); var published = store.commit(prepared);
        Path file = root.resolve(published.assetsByHash().values().iterator().next().path()); Files.delete(file);
        Path externalFile = outside.resolve("keep.bin"); Files.write(externalFile, new byte[]{9}); Files.createSymbolicLink(file, externalFile);
        assertThrows(IOException.class, () -> store.commit(prepared)); assertArrayEquals(new byte[]{9}, Files.readAllBytes(externalFile));
    }
    @Test void modifiedStagingContentIsNotPublishedAndRollbackPreservesChangedBytes() throws Exception {
        Path root = temp.resolve("assets"); var prepared = prepared(); var expected = PublishedAssetStore.plan(prepared);
        var modified = new java.util.concurrent.atomic.AtomicReference<Path>(); byte[] externalBytes = {9, 8, 7};
        var store = new PublishedAssetStore(root, staged -> {
            Path file = staged.resolve(prepared.assetsByHash().keySet().iterator().next() + ".png");
            Files.write(file, externalBytes); modified.set(file);
        });
        assertThrows(IOException.class, () -> store.commit(prepared));
        assertArrayEquals(externalBytes, Files.readAllBytes(modified.get()));
        assertFalse(Files.exists(root.resolve("external").resolve(expected.bundleHash())));
    }
    @Test void failedCommitCannotDeleteReplacementFileOrInjectedForeignEntries() throws Exception {
        Path root = temp.resolve("assets"); var prepared = prepared(); var replaced = new java.util.concurrent.atomic.AtomicReference<Path>();
        var injected = new java.util.concurrent.atomic.AtomicReference<Path>();
        var store = new PublishedAssetStore(root, staged -> {
            Path file = staged.resolve(prepared.assetsByHash().keySet().iterator().next() + ".png");
            Path replacement = staged.resolve("replacement.tmp"); Files.writeString(replacement, "foreign replacement");
            Files.move(replacement, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING); replaced.set(file);
            Path extra = staged.resolve("foreign.txt"); Files.writeString(extra, "keep me"); injected.set(extra);
            throw new IOException("original publication failure");
        });
        var failure = assertThrows(IOException.class, () -> store.commit(prepared)); assertEquals("original publication failure", failure.getMessage());
        assertEquals("foreign replacement", Files.readString(replaced.get())); assertEquals("keep me", Files.readString(injected.get()));
        assertTrue(failure.getSuppressed().length > 0);
    }
    @Test void newlyAppearedTargetIsVerifiedNotReplaced() throws Exception {
        Path root = temp.resolve("assets"); var prepared = prepared(); Path target = root.resolve("external").resolve(PublishedAssetStore.plan(prepared).bundleHash());
        var store = new PublishedAssetStore(root, staged -> { Files.createDirectory(target); Files.writeString(target.resolve("foreign.txt"), "keep"); });
        assertThrows(IOException.class, () -> store.commit(prepared)); assertEquals("keep", Files.readString(target.resolve("foreign.txt")));
        try (var files = Files.list(root.resolve("external"))) { assertFalse(files.anyMatch(p -> p.getFileName().toString().startsWith(".staging-"))); }
    }
    @Test void byteIdenticalReplacementStillCannotAcquireOwnershipOfTheStagingTransaction() throws Exception {
        Path root = temp.resolve("assets"); var prepared = prepared(); var foreign = new java.util.concurrent.atomic.AtomicReference<Path>();
        byte[] bytes = prepared.assetsByHash().values().iterator().next().bytes();
        var store = new PublishedAssetStore(root, staged -> {
            Path file = staged.resolve(prepared.assetsByHash().keySet().iterator().next() + ".png");
            Path replacement = staged.resolve("replacement.tmp"); Files.write(replacement, bytes);
            Files.move(replacement, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING); foreign.set(file);
        });
        assertThrows(IOException.class, () -> store.commit(prepared)); assertArrayEquals(bytes, Files.readAllBytes(foreign.get()));
        assertFalse(Files.exists(root.resolve("external").resolve(PublishedAssetStore.plan(prepared).bundleHash())));
    }
}
