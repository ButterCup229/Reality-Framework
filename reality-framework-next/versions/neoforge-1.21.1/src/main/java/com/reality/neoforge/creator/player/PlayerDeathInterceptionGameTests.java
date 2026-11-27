package com.reality.neoforge.creator.player;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.UUID;

@GameTestHolder("reality_death_intercept_qa") @PrefixGameTestTemplate(false)
public final class PlayerDeathInterceptionGameTests {
    // FakePlayer overrides die() with an empty body; exercise the real death pipeline and its packets.
    private static ServerPlayer player(ServerLevel level, String name, int[] deathScreens) {
        var server = level.getServer();
        var player = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), name), ClientInformation.createDefault());
        player.connection = new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override public boolean hasChannel(net.minecraft.resources.ResourceLocation id) { return false; }
            @Override public void send(Packet<?> packet, PacketSendListener listener) {
                if (packet instanceof ClientboundPlayerCombatKillPacket) deathScreens[0]++;
            }
        };
        return player;
    }

    private static void lethal(ServerPlayer player) {
        player.invulnerableTime = 0;
        player.hurt(player.damageSources().genericKill(), Float.MAX_VALUE);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void rescued_player_switches_in_place_and_ordinary_death_still_runs(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var server = level.getServer();
        var mod = RealityMod.getInstance();
        var data = mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var admin = new ExternalEditorGameTests.Actor(level);
        admin.admin = true;
        int[] screensA = {0}, screensB = {0};
        var a = player(level, "RescueA", screensA);
        var b = player(level, "RescueB", screensB);
        var leave = ExternalEditorGameTests.onlineForTest(server, admin, a, b);
        try {
            var isolated = data.resolve("death-intercept-" + UUID.randomUUID());
            CreatorWorkbenchService.start(server, isolated);
            for (var player : java.util.List.of(a,b)) mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
            var doc = JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[
                {"id":"rescue:eligible","domain":"player","initial":0},{"id":"rescue:sub","domain":"player","initial":0},
                {"id":"rescue:ship","domain":"player","initial":0},{"id":"rescue:deaths","domain":"player","initial":0}],
                "canvas":{"boards":[{"id":"survival","name":"死亡切换","nodes":[
                {"id":"root","type":"object","kind":"player","props":{}},
                {"id":"eligible","type":"check","mode":"all","priority":10,"conditions":[{"source":"actor","ref":"rescue:eligible","op":"has","right":"number","value":1}]},
                {"id":"prevent","type":"effect","effect":"behavior","target":"actor","behaviorAction":"death","behaviorDecision":"deny"},
                {"id":"rescued","type":"trigger","event":"death_intercepted"},
                {"id":"which","type":"check","mode":"all","priority":10,"conditions":[{"source":"actor","ref":"rescue:sub","op":"has","right":"number","value":1}]},
                {"id":"enter","type":"effect","effect":"grant","target":"actor","ref":"rescue:sub","value":1},
                {"id":"exit","type":"effect","effect":"remove","target":"actor","ref":"rescue:sub","value":1},
                {"id":"leaveShip","type":"effect","effect":"remove","target":"actor","ref":"rescue:ship","value":1},
                {"id":"returnShip","type":"effect","effect":"grant","target":"actor","ref":"rescue:ship","value":1},
                {"id":"returnHeal","type":"effect","effect":"native_value","target":"actor","nativeOperation":"heal","value":6},
                {"id":"die","type":"trigger","event":"die"},
                {"id":"count","type":"effect","effect":"add","target":"actor","ref":"rescue:deaths","value":1}],
                "edges":[{"from":"root","to":"eligible","port":"next"},{"from":"eligible","to":"prevent","port":"yes"},
                {"from":"root","to":"rescued","port":"next"},{"from":"rescued","to":"which","port":"next"},
                {"from":"which","to":"exit","port":"yes"},{"from":"which","to":"returnShip","port":"yes"},
                {"from":"which","to":"returnHeal","port":"yes"},
                {"from":"which","to":"enter","port":"no"},{"from":"which","to":"leaveShip","port":"no"},
                {"from":"root","to":"die","port":"next"},{"from":"die","to":"count","port":"next"}]}]}}}}
                """).getAsJsonObject();
            var receipt = ExternalRuleService.uploadAsync(admin,doc,"survival",()->true).join();
            var id = "external:" + receipt.get("id").getAsString();
            var eligible = VariableId.parse("rescue:eligible");
            var sub = VariableId.parse("rescue:sub");
            var ship = VariableId.parse("rescue:ship");
            var deaths = VariableId.parse("rescue:deaths");
            var ah = mod.getHolderBridge().ofPlayer(a);
            var bh = mod.getHolderBridge().ofPlayer(b);
            ah.set(eligible,1); ah.set(ship,1); ah.set(deaths,0); bh.set(ship,1); bh.set(deaths,0);
            CreatorWorkbenchService.setRuleEnabled(server,id,true,CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong());
            CreatorWorkbenchService.start(server,isolated);
            var pos = a.position();
            a.getInventory().setItem(0,new ItemStack(Items.DIAMOND,3));
            a.giveExperiencePoints(42);
            int xpLevel = a.experienceLevel;
            float xpProgress = a.experienceProgress;
            // Skip only the test player's first 60 ticks of login protection so vanilla can consume a real totem.
            var grace = ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");
            grace.setAccessible(true);
            grace.setInt(a,0);
            a.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,new ItemStack(Items.TOTEM_OF_UNDYING));
            a.hurt(a.damageSources().generic(),100);
            check(a.isAlive() && a.getOffhandItem().isEmpty() && !ah.has(sub) && ah.has(ship) && ah.get(deaths)==0,
                    "vanilla totem wins before interception and cannot switch the player");
            lethal(a);
            check(a.isAlive() && a.getHealth()==1.0F && a.position().equals(pos),"unmodified interception leaves one health in place");
            check(ah.has(sub) && !ah.has(ship) && bh.has(ship) && !bh.has(sub),"only dying player enters subspace");
            check(ah.get(deaths)==0 && screensA[0]==0 && a.getInventory().getItem(0).getCount()==3,"no death signal, screen or inventory loss");
            lethal(a);
            check(a.isAlive() && a.getHealth()==7.0F && ah.has(ship) && !ah.has(sub) && screensA[0]==0,
                    "return branch applies only its authored six-point heal");
            check(a.totalExperience==42 && a.experienceLevel==xpLevel && a.experienceProgress==xpProgress &&
                    a.getInventory().getItem(0).is(Items.DIAMOND) && a.getInventory().getItem(0).getCount()==3,
                    "inventory and experience are untouched on both branches");
            a.setHealth(3.5F);
            a.die(a.damageSources().generic());
            check(a.getHealth()==3.5F && ah.has(sub) && !ah.has(ship) && screensA[0]==0,
                    "a death callback at positive health preserves the existing value");
            lethal(b);
            check(!b.isAlive() && screensB[0]==1 && bh.get(deaths)==1 && !bh.has(sub),"unmatched player follows normal death");
            CreatorWorkbenchService.setRuleEnabled(server,id,false,CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong());
            var bare = JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"bare","name":"仅拦截","nodes":[
                {"id":"root","type":"object","kind":"player","props":{}},
                {"id":"prevent","type":"effect","effect":"behavior","target":"actor","behaviorAction":"death","behaviorDecision":"deny"}],
                "edges":[{"from":"root","to":"prevent","port":"next"}]}]}}}}
                """).getAsJsonObject();
            var bareReceipt = ExternalRuleService.uploadAsync(admin,bare,"bare",()->true).join();
            String bareId = "external:" + bareReceipt.get("id").getAsString();
            CreatorWorkbenchService.setRuleEnabled(server,bareId,true,CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong());
            lethal(a);
            check(a.isAlive() && a.getHealth()==1 && screensA[0]==0 && ah.has(sub) && !ah.has(ship),
                    "standalone interception works without an event listener or follow-up actions");
            CreatorWorkbenchService.setRuleEnabled(server,bareId,false,CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong());
            lethal(a);
            check(!a.isAlive() && screensA[0]==1 && !ah.has(ship) && ah.has(sub),"disabling the board restores ordinary death");
            h.succeed();
        } finally {
            leave.run();
            CreatorWorkbenchService.start(server,data);
            admin.discard(); a.discard(); b.discard();
        }
    }
}
