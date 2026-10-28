package com.reality.neoforge.client.state;

import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A world-instance-scoped cache: UUID reuse or returning to the same dimension cannot resurrect old grants. */
public final class ClientPlayerViewCache {
    private static final Map<UUID, List<ClientboundPlayerViewPayload.Entry>> VIEWS = new LinkedHashMap<>();
    private static ClientLevel level;
    private static long revision;
    private ClientPlayerViewCache() {}

    public static void accept(ClientboundPlayerViewPayload payload) {
        syncLevel();
        if (level == null || !level.dimension().location().equals(payload.dimension())) return;
        if (payload.removed() || payload.entries().isEmpty()) remove(payload.target());
        else { VIEWS.put(payload.target(), payload.entries()); ClientPlayerSkins.accept(payload.target(), payload.entries()); }
        while (VIEWS.size() > 4096) remove(VIEWS.keySet().iterator().next());
        revision++;
    }

    public static List<ClientboundPlayerViewPayload.Entry> get(Entity target) {
        syncLevel();
        if (!(target instanceof Player) || target.isRemoved() || target.level() != level) return List.of();
        return VIEWS.getOrDefault(target.getUUID(), List.of());
    }

    public static long revision() { syncLevel(); return revision; }
    public static void remove(UUID target) { ClientPlayerSkins.remove(target); if (VIEWS.remove(target) != null) revision++; }
    public static void clear() { VIEWS.clear(); ClientPlayerSkins.clear(); level = null; revision++; }
    public static void syncLevel() {
        var current = Minecraft.getInstance().level;
        if (level != current) { VIEWS.clear(); ClientPlayerSkins.clear(); level = current; revision++; }
    }
}
