package com.reality.neoforge.creator.player;

import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.CanvasPlayerInventory;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.neoforge.creator.media.PlayerMediaEvents;
import net.minecraft.server.MinecraftServer;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Player-feature lifecycle boundary used by the rule coordinator on the server thread. */
public final class PlayerRuleRuntime {
    private PlayerRuleRuntime() {}

    public static void start(MinecraftServer server, Path data) throws Exception {
        PlayerDisplayEvents.start(server, data);
        PlayerBehaviorTimedEvents.start(server, data);
    }

    public static void stop() {
        PlayerDisplayEvents.stop();
        PlayerMediaEvents.stop();
        PlayerBehaviorTimedEvents.stop();
        PlayerBehaviorEvents.clear();
        PlayerObjectRuntime.clear();
    }

    public static void refreshInventories(List<CanvasPlayerInventory> profiles) { PlayerInventoryRules.refresh(profiles); }
    public static void refreshRuleEffects(Map<UUID, ExternalRule> rules) {
        PlayerDisplayEvents.refresh(rules);
        PlayerMediaEvents.refresh(rules);
        PlayerBehaviorTimedEvents.refresh(rules);
    }
    public static void refreshObjects(List<ExternalRule> rules) { PlayerObjectRuntime.refresh(rules); }
    public static void refreshBehaviors(List<CanvasPlayerBehavior> behaviors) { PlayerBehaviorEvents.refresh(behaviors); }
    public static boolean behaviorsReady() { return PlayerBehaviorTimedEvents.ready(); }
    public static boolean displaysReady() { return PlayerDisplayEvents.ready(); }
    public static void tick(long now) {
        PlayerDisplayEvents.tick(now);
        PlayerBehaviorTimedEvents.tick(now);
    }
}
