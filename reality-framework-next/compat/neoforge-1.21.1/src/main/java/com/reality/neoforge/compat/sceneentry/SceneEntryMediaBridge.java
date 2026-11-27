package com.reality.neoforge.compat.sceneentry;

import java.lang.reflect.Method;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

/** Optional SceneEntry v1 API, based on the interface supplied by the SceneEntry project.
 * Resolve only when installed. All calls belong to the server thread after effect commit. */
public final class SceneEntryMediaBridge {
    private static final CustomPacketPayload.Type<CustomPacketPayload> CHANNEL =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("sceneentry", "animation_v1"));
    private record Api(Method play, Method stop) {}
    private static Api api;
    private static boolean resolved;

    private static Api api() {
        if (!resolved) {
            resolved = true;
            try {
                var type = Class.forName("dev.sceneentry.neoforge.api.AnimationApi");
                api = new Api(type.getMethod("play", ServerPlayer.class, UUID.class, String.class),
                        type.getMethod("stop", ServerPlayer.class, UUID.class));
            } catch (ReflectiveOperationException | LinkageError error) {
                com.mojang.logging.LogUtils.getLogger().warn("SceneEntry 动画接口 v1 不可用", error);
            }
        }
        return api;
    }

    public static boolean available(ServerPlayer viewer) {
        return viewer != null && viewer.getServer() != null && viewer.getServer().isSameThread()
                && viewer.getServer().getPlayerList().getPlayer(viewer.getUUID()) == viewer
                && ModList.get().isLoaded("sceneentry") && viewer.connection.hasChannel(CHANNEL) && api() != null;
    }

    public static boolean play(ServerPlayer viewer, UUID playback, String animation) {
        return invoke(true, viewer, playback, animation);
    }

    public static boolean stop(ServerPlayer viewer, UUID playback) {
        return invoke(false, viewer, playback, null);
    }

    private static boolean invoke(boolean play, ServerPlayer viewer, UUID playback, String animation) {
        if (!available(viewer)) return false;
        try {
            return Boolean.TRUE.equals(play ? api.play().invoke(null, viewer, playback, animation)
                    : api.stop().invoke(null, viewer, playback));
        } catch (ReflectiveOperationException | LinkageError error) {
            com.mojang.logging.LogUtils.getLogger().warn("SceneEntry 动画请求失败", error);
            return false;
        }
    }

    private SceneEntryMediaBridge() {}
}
