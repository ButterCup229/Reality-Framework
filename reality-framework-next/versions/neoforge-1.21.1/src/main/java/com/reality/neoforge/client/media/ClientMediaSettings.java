package com.reality.neoforge.client.media;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Objects;

/** Local listening preference only; never published or synchronized to a server. */
public final class ClientMediaSettings {
    private static final ClientMediaSettings INSTANCE = new ClientMediaSettings();
    private volatile double volume = 1;
    private Path file;
    private boolean dirty, readOnly;

    private record Saved(int format, Double volume) {
        Saved {
            if (format != 1 || volume == null) throw new IllegalArgumentException("视听设置格式无效");
            validate(volume);
        }
    }

    public static ClientMediaSettings getInstance() { return INSTANCE; }
    public double volume() { return volume; }
    public synchronized boolean isWritable() { return !readOnly; }

    public synchronized void load(Path path) throws IOException {
        file = path.toAbsolutePath().normalize();
        readOnly = false;
        dirty = false;
        try {
            if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) { volume = 1; return; }
            if (Files.isSymbolicLink(file) || !Files.isRegularFile(file) || Files.size(file) > 8192)
                throw new IOException("视听设置文件不可读取");
            volume = Objects.requireNonNull(new Gson().fromJson(Files.readString(file), Saved.class)).volume();
        } catch (IOException | RuntimeException error) {
            readOnly = true;
            throw new IOException("视听设置损坏，原文件已保留", error);
        }
    }

    /** Live feedback while dragging. Disk writes wait for release, keyboard change or closing O. */
    public synchronized void setVolume(double next) {
        validate(next);
        if (readOnly) throw new IllegalStateException("视听设置文件不可写，原文件已保留，请查看客户端日志");
        if (next != volume) { volume = next; dirty = true; }
    }

    public synchronized void save() throws IOException {
        if (!dirty) return;
        if (readOnly || file == null) throw new IOException("视听音量尚未保存到本地设置");
        if (Files.isSymbolicLink(file)) throw new IOException("视听设置路径不可为符号链接");
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "reality-media-", ".tmp");
        try {
            String json = new GsonBuilder().setPrettyPrinting().create().toJson(new Saved(1, volume));
            Files.writeString(temporary, json, StandardCharsets.UTF_8);
            try { Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException ignored) { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING); }
            dirty = false;
        } finally { Files.deleteIfExists(temporary); }
    }

    private static void validate(double value) {
        if (!Double.isFinite(value) || value < 0 || value > 1)
            throw new IllegalArgumentException("视听音量必须在 0～100% 之间");
    }
}
