package com.reality.common.creator.editor;

import com.google.gson.Gson;
import com.reality.common.path.DefaultRealityPathService;
import com.reality.common.storage.SafeFileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** Explicit authoring snapshots, separate from the rolling draft and executable game data. */
public final class ExternalEditorBackupStore {
    private static final Gson JSON = new Gson();
    private static final Pattern ID = Pattern.compile("[0-9]{13}-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    public static final int MAX_RECORDS = 256;
    private static final int MAX_FILE_BYTES = ExternalEditorDraftStore.MAX_BYTES + 1024;
    public record Entry(String id, long createdAt, long bytes) {}
    private final Path root, directory;

    /** realityRoot is world/reality, not the data or client cache directory. */
    public ExternalEditorBackupStore(Path realityRoot) throws IOException {
        root = realityRoot.toAbsolutePath().normalize();
        directory = root.resolve("backups/editor-drafts");
        safe(directory);
    }

    public List<Entry> list() throws IOException {
        safe(directory);
        if (!Files.exists(directory)) return List.of();
        var entries = new ArrayList<Entry>();
        try (var files = Files.newDirectoryStream(directory, "*.json")) {
            for (Path file : files) {
                String name = file.getFileName().toString(), id = name.substring(0, name.length() - 5);
                if (!ID.matcher(id).matches()) continue;
                safe(file);
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("备份路径不是普通文件，原件保留");
                entries.add(new Entry(id, Long.parseLong(id.substring(0, 13)), Files.size(file)));
                if (entries.size() > MAX_RECORDS) throw new IOException("备份记录超过读取上限，请先在服务器归档旧备份");
            }
        }
        entries.sort(Comparator.comparingLong(Entry::createdAt).reversed().thenComparing(Entry::id, Comparator.reverseOrder()));
        return List.copyOf(entries);
    }

    public Entry create(ExternalEditorDraftStore.Snapshot snapshot) throws IOException {
        validate(snapshot);
        if (list().size() >= MAX_RECORDS) throw new IOException("已有 256 份备份，未覆盖旧记录；请先归档或导出文件备份");
        long time = System.currentTimeMillis();
        String id = time + "-" + UUID.randomUUID();
        Path file = resolve(id);
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("备份身份冲突，未覆盖");
        String encoded = JSON.toJson(snapshot);
        if (encoded.getBytes(StandardCharsets.UTF_8).length > MAX_FILE_BYTES) throw new IllegalArgumentException("备份超过容量");
        SafeFileWriter.writeUtf8(root, file, encoded, new DefaultRealityPathService() {
            @Override public void validatePathSafety(Path target, Path allowed, Path forbidden) {
                super.validatePathSafety(target, allowed, forbidden);
                try { safe(target); } catch (IOException error) { throw new SecurityException("备份写入路径不安全", error); }
            }
        });
        return new Entry(id, time, Files.size(file));
    }

    public ExternalEditorDraftStore.Snapshot read(String id) throws IOException {
        Path file = resolve(id);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > MAX_FILE_BYTES)
            throw new IOException("备份不存在、不是普通文件或超过容量，未恢复");
        try {
            var snapshot = JSON.fromJson(Files.readString(file), ExternalEditorDraftStore.Snapshot.class);
            validate(snapshot);
            return snapshot;
        } catch (RuntimeException e) { throw new IOException("备份内容无效，未恢复；原件保留", e); }
    }

    private static void validate(ExternalEditorDraftStore.Snapshot snapshot) {
        if (snapshot == null || snapshot.format() != 1 || snapshot.revision() < 1 || snapshot.state() == null)
            throw new IllegalArgumentException("请先完成当前草稿的自动保存");
        EditorDocumentFormat.requireCurrent(snapshot.state());
        if (JSON.toJson(snapshot.state()).getBytes(StandardCharsets.UTF_8).length > ExternalEditorDraftStore.MAX_BYTES)
            throw new IllegalArgumentException("备份草稿超过容量");
    }
    private Path resolve(String id) throws IOException {
        if (id == null || !ID.matcher(id).matches()) throw new IllegalArgumentException("无效备份身份");
        Path file = directory.resolve(id + ".json");safe(file);return file;
    }
    private void safe(Path path) throws IOException {
        new DefaultRealityPathService().validatePathSafety(path, root, null);
        Path current = root;
        checkLink(current);
        for (Path segment : root.relativize(path)) { current = current.resolve(segment);checkLink(current); }
    }
    private static void checkLink(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
        var attrs = Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attrs.isSymbolicLink() || attrs.isOther()) throw new IOException("备份路径含链接或重解析点，拒绝访问：" + path);
    }
}
