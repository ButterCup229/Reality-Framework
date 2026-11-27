package com.reality.neoforge.compat.sceneentry;

import com.google.gson.JsonObject;
import com.reality.common.creator.authoring.ExternalMediaActions;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.media.PlayerMediaEvents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.List;
import java.util.Map;

@GameTestHolder("reality_scene_media_qa")
@PrefixGameTestTemplate(false)
public final class SceneEntryMediaGameTests {
    @GameTest(template="empty", timeoutTicks=50)
    public static void missing_channel_rejects_play_and_outbox_stop_is_reversible(GameTestHelper helper) throws Exception {
        var actor = new ExternalEditorGameTests.Actor(helper.getLevel());
        var unregister = ExternalEditorGameTests.onlineForTest(helper.getLevel().getServer(), actor);
        try {
            var node = new JsonObject();
            node.addProperty("effect", "scene_entry");
            node.addProperty("sceneAnimation", "clip/test");
            var action = ExternalMediaActions.action(node);
            boolean rejected = false;
            try { SceneEntryMediaRuntime.validate(actor, action); }
            catch (IllegalArgumentException expected) { rejected = true; }
            check(rejected, "fake player without optional SceneEntry channel is rejected");

            node.addProperty("sceneMode", "stop");
            var effect = new CanvasEventProgram.Effect("media", VariableDomain.PLAYER, null, 0, 0,
                    null, "scene-test", StudioDataInput.Role.TARGET, null, null, null, null, null, null,
                    ExternalMediaActions.action(node));
            var field = PlayerMediaEvents.class.getDeclaredField("pending");
            field.setAccessible(true);
            var outbox = (Map<?, ?>) field.get(null);
            int before = outbox.size();
            var change = PlayerMediaEvents.plan(actor, List.of(effect), null);
            check(outbox.size() == before, "planning does not submit playback");
            change.apply();
            check(outbox.size() == before + 1, "committed effect enters actual media outbox");
            change.restore();
            check(outbox.size() == before, "rollback removes request before server dispatch");
            helper.succeed();
        } finally {
            SceneEntryMediaRuntime.logout(actor.getUUID());
            unregister.run();
            actor.discard();
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }
    private SceneEntryMediaGameTests() {}
}
