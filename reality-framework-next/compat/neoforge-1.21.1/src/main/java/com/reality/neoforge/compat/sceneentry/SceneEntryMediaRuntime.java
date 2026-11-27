package com.reality.neoforge.compat.sceneentry;

import com.reality.core.creator.media.CanvasMediaAction;
import net.minecraft.server.level.ServerPlayer;
import java.util.UUID;

/** Committed media outbox adapter. Source cleanup is shared with ordinary media and voice. */
public final class SceneEntryMediaRuntime {
    private static final SceneEntrySessions<ServerPlayer> sessions = new SceneEntrySessions<>(new SceneEntrySessions.Sender<>() {
        public boolean play(ServerPlayer viewer, UUID playback, String animation) {
            return SceneEntryMediaBridge.play(viewer, playback, animation);
        }
        public boolean stop(ServerPlayer viewer, UUID playback) { return SceneEntryMediaBridge.stop(viewer, playback); }
    });

    public static void validate(ServerPlayer viewer, CanvasMediaAction action) {
        if (!action.control() && !SceneEntryMediaBridge.available(viewer))
            throw new IllegalArgumentException("场景演出需要服务器与目标客户端安装支持动画接口 v1 的 SceneEntry");
    }

    public static void apply(ServerPlayer viewer, String source, CanvasMediaAction action) {
        if (action.mode().equals("stop")) sessions.stop(viewer.getUUID(), source);
        else if (!sessions.play(viewer.getUUID(), viewer, source, UUID.randomUUID(), action.scene()))
            viewer.displayClientMessage(net.minecraft.network.chat.Component.literal("SceneEntry 演出请求未发送，请检查双方模组版本与连接"), false);
    }

    public static void stopSource(String source) { sessions.stopSource(source); }
    public static void logout(UUID viewer) { sessions.logout(viewer); }
    public static void clear() { sessions.clear(); }
    private SceneEntryMediaRuntime() {}
}
