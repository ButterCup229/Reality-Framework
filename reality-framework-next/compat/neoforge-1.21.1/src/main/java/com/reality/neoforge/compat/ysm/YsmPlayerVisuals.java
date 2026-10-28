package com.reality.neoforge.compat.ysm;

import com.reality.core.creator.appearance.YsmSkin;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.peek.PeekPlayerScope;
import com.reality.neoforge.client.state.ClientPlayerViewCache;
import com.reality.neoforge.client.state.PlayerViewSelection;
import java.util.*;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** The original YSM choice is the baseline; Reality overrides only this observer's resolved view. */
@EventBusSubscriber(modid = "reality", value = Dist.CLIENT)
public final class YsmPlayerVisuals {
    private static final class State {
        final YsmSkin skin; final Object value;
        int lastSeen;
        State(YsmSkin skin,Object value){this.skin=skin;this.value=value;lastSeen=ticks;}
    }
    private static final Map<Player, State> STATES = new LinkedHashMap<>(16, .75f, true);
    private static ClientLevel level;
    private static YsmBridge bridge;
    private static boolean failed;
    private static int ticks;
    private static long renderReads;
    public static long renderReads(){return renderReads;}
    public static Optional<?> render(Player player,Supplier<Optional<?>> original){renderReads++;return select(player,original);}

    public static Optional<?> select(Player player, Supplier<Optional<?>> original) {
        if(YsmPreviewScope.contains(player))return YsmPreviewScope.selection();
        syncLevel();
        if (failed || player.isRemoved() || player.level() != level) return original.get();
        // Like native skins, YSM entries have already passed server-side check/range cards.
        // Display-level camera/sight filters apply to glow/value, not to skin entries.
        var entries = PeekPlayerScope.active(player) ? PeekPlayerScope.entries(player)
                : PlayerViewSelection.select(ClientPlayerViewCache.get(player), ignored -> true);
        var entry = entries.get("skin");
        if (entry == null || !entry.enabled()) { remove(player); return original.get(); }
        // A native/random/custom skin is an explicit Reality override too; let vanilla render it.
        if (entry.ysm() == null) { remove(player); return Optional.empty(); }
        try {
            if (bridge == null) bridge = YsmBridge.installed();
            var state = STATES.get(player);
            if (state == null || !state.skin.equals(entry.ysm())) {
                remove(player);
                state = new State(entry.ysm(), bridge.create(player, entry.ysm()));
                STATES.put(player, state);
                while (STATES.size() > 256) remove(STATES.keySet().iterator().next());
            }
            // Keep the player's personal appearance while the official model loader is pending.
            state.lastSeen=ticks;
            return bridge.ready(state.value) ? Optional.of(state.value) : original.get();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            failed = true;
            RealityMod.LOGGER.error("YSM observer adapter disabled; personal appearance preserved", error);
            clear();
            return original.get();
        }
    }

    private static void remove(Player player) {
        var state = STATES.remove(player);
        if (state != null && bridge != null) try { bridge.dispose(state.value); }
        catch (ReflectiveOperationException | RuntimeException error) {
            if (!failed) RealityMod.LOGGER.warn("Could not release YSM observer render state", error);
            failed = true;
        }
    }
    private static void clear() { for (var player : List.copyOf(STATES.keySet())) remove(player); }
    private static void syncLevel() {
        var current = Minecraft.getInstance().level;
        if (level != current) { clear(); level = current; }
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { clear(); level = null; }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        syncLevel();
        if (++ticks % 20 != 0 || STATES.isEmpty()) return;
        for (var player : List.copyOf(STATES.keySet())) {
            if (player.isRemoved() || player.level() != level || ticks-STATES.get(player).lastSeen>100) remove(player);
        }
    }
    private YsmPlayerVisuals() {}
}
