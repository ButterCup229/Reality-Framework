package com.reality.common.creator.editor;

import com.google.gson.*;
import com.reality.common.path.DefaultRealityPathService;
import com.reality.common.storage.SafeFileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** Server-owned authoring document. Never interpreted as an executable game rule. */
public final class ExternalEditorDraftStore {
    public static final int MAX_BYTES = 2_000_000;
    public record Snapshot(int format, long revision, JsonObject state) {}
    private static final Gson JSON = new Gson();
    private final Path root, file;
    private Snapshot current = new Snapshot(1, 0, null);

    public ExternalEditorDraftStore(Path data) throws IOException {
        root = data.toAbsolutePath().normalize();
        file = root.resolve(EditorDocumentFormat.FILE_NAME);
        safe(file);
        if (Files.exists(file)) {
            if (Files.size(file) > MAX_BYTES + 1024) throw new IOException("编辑器草稿过大，原件已保留");
            try {
                current = JSON.fromJson(Files.readString(file), Snapshot.class);
                if (current == null || current.format != 1 || current.revision < 1 || current.state == null)
                    throw new IllegalArgumentException("草稿格式无效");
                validate(current.state);
            } catch (RuntimeException e) { throw new IOException("编辑器草稿损坏，禁止覆盖原件", e); }
        }
    }
    // JSON 是可变对象，读者必须拿防御副本，不能绕过 revision 直接改掉服务端当前草稿。
    public Snapshot snapshot() { return new Snapshot(1, current.revision, current.state == null ? null : current.state.deepCopy()); }
    public long revision() { return current.revision; }
    // revision 是预期旧版本，冲突先拒绝；保存仅更新草稿，不编译或启用游戏规则。
    // 在调用方串行调度下先落盘再换内存；此方法本身不是跨线程的 CAS。
    public Snapshot save(long revision, JsonObject state) throws IOException {
        if (revision != current.revision) throw new IllegalStateException("其他编辑页面已保存新版本。请先导出当前修改，再刷新页面，避免覆盖。");
        validate(state);
        Snapshot next = new Snapshot(1, Math.addExact(revision, 1), state.deepCopy());
        SafeFileWriter.writeUtf8(root, file, JSON.toJson(next));
        current = next;
        return snapshot();
    }
    private static void validate(JsonObject state) {
        EditorDocumentFormat.requireCurrent(state);
        if (JSON.toJson(state).getBytes(StandardCharsets.UTF_8).length > MAX_BYTES)
            throw new IllegalArgumentException("草稿超过 2 MB，请先导出备份并缩减素材或内容");
    }
    private void safe(Path path) throws IOException { new DefaultRealityPathService().validatePathSafety(path, root, null); }
}
