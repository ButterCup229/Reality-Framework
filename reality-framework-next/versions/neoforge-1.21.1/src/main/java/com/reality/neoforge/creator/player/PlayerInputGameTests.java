package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_player_input_qa") @PrefixGameTestTemplate(false)
public final class PlayerInputGameTests {
    private static void check(boolean v,String message){if(!v)throw new GameTestAssertException(message);}
    private static void food(net.minecraft.server.level.ServerPlayer p,int n,String message){check(p.getFoodData().getFoodLevel()==n,message+" actual="+p.getFoodData().getFoodLevel());}
    public static JsonObject document(String kind,String event){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"input-EVENT","name":"输入 EVENT","enabled":true,"scope":"event","nodes":[
        {"id":"root","type":"object","kind":"KIND","props":PROPS},
        {"id":"trigger","type":"trigger","event":"EVENT","keyCode":71},
        {"id":"out","type":"effect","effect":"native_value","nativeOperation":"food_add","target":"actor","value":-1}],
        "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"out","port":"next"}]}]}}}}
        """.replace("EVENT",event).replace("KIND",kind).replace("PROPS",kind.equals("item")?"{\"appearance\":\"minecraft:paper\"}":"{}")).getAsJsonObject();}
    public static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    static void tick(net.minecraft.server.level.ServerPlayer p){PlayerInputEvents.tick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p));}
    @GameTest(template="empty",batch="player_input",timeoutTicks=100)
    public static void actual_sender_quota_release_and_movement_edges(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var data=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);var b=new ExternalEditorGameTests.Actor(level);a.admin=true;b.admin=true;
        a.setGameMode(GameType.SURVIVAL);b.setGameMode(GameType.SURVIVAL);var online=ExternalEditorGameTests.onlineForTest(server,a,b);
        ExternalRuleService.start(server,data.resolve("player-input-"+UUID.randomUUID()));
        try{
            for(var p:List.of(a,b)){RealityMod.getInstance().getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());p.getFoodData().setFoodLevel(20);}
            var doc=document("player","key_press");board(doc).getAsJsonArray("nodes").get(1).getAsJsonObject().add("mounts",JsonParser.parseString("{\"once\":{\"enabled\":true,\"scope\":\"player\",\"minimum\":0,\"capacity\":1,\"initial\":1,\"reset\":\"keep\"}}"));
            var published=ExternalRuleService.publish(a,doc,"input-key_press");String id="external:"+published.get("id").getAsString();
            tick(a);tick(b);PlayerInputEvents.key(a,72,true);PlayerInputEvents.key(a,71,false);food(a,20,"wrong key and release without press ignored");
            PlayerInputEvents.key(a,71,true);food(a,19,"A key applies real native effect");food(b,20,"B untouched");
            PlayerInputEvents.key(a,71,true);PlayerInputEvents.key(a,71,false);PlayerInputEvents.key(a,71,true);food(a,19,"repeat and second tap honor quota");
            PlayerInputEvents.key(b,71,true);food(b,19,"B independent quota");ExternalRuleService.setEnabled(id,false);
            ExternalRuleService.publish(a,document("player","key_release"),"input-key_release");
            PlayerInputEvents.key(a,-1,false);PlayerInputEvents.key(a,71,false);food(a,19,"reset never fabricates release");
            PlayerInputEvents.key(a,71,true);food(a,19,"release-only rule ignores press");PlayerInputEvents.key(a,71,false);food(a,18,"actual matching release");
            PlayerInputEvents.key(a,71,false);food(a,18,"release dedup");
            for(String event:List.of("sneak_start","sneak_end","sprint_start","sprint_end"))ExternalRuleService.publish(a,document("player",event),"input-"+event);
            a.setShiftKeyDown(true);tick(a);food(a,17,"sneak start");tick(a);food(a,17,"held sneak not repeating");a.setShiftKeyDown(false);tick(a);food(a,16,"sneak end");
            a.setSprinting(true);tick(a);food(a,15,"sprint start");tick(a);food(a,15,"held sprint not repeating");a.setSprinting(false);tick(a);food(a,14,"sprint end");food(b,19,"movement sender isolation");
            RealityMod.LOGGER.info("PLAYER_INPUT_RULES_PASS sender isolation, specific key, repeat suppression, release, reset, per-player quota, sneak/sprint edges");h.succeed();
        }finally{online.run();a.discard();b.discard();ExternalRuleService.start(server,data);}
    }
    @GameTest(template="empty",batch="player_input_item",timeoutTicks=100)
    public static void held_item_key_and_accepted_vanilla_jump_packet(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var data=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.SURVIVAL);var online=ExternalEditorGameTests.onlineForTest(server,a);
        CreatorWorkbenchService.start(server,data.resolve("player-input-item-"+UUID.randomUUID()));ExternalRuleService.start(server,data.resolve("player-input-jump-"+UUID.randomUUID()));
        try{
            RealityMod.getInstance().getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());a.getFoodData().setFoodLevel(20);
            var doc=document("item","key_press");var board=board(doc);board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"key2\",\"type\":\"trigger\",\"event\":\"key_press\",\"keyCode\":72}"));
            board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"out2\",\"type\":\"effect\",\"effect\":\"native_value\",\"nativeOperation\":\"food_add\",\"target\":\"actor\",\"value\":-3}"));
            board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"key2\",\"port\":\"next\"}"));board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"key2\",\"to\":\"out2\",\"port\":\"next\"}"));
            ExternalContentDelivery.give(a,doc,"input-key_press");var stack=a.getMainHandItem();
            tick(a);PlayerInputEvents.key(a,71,true);food(a,19,"main-hand authored item runs key effect");
            PlayerInputEvents.key(a,72,true);food(a,16,"second key only executes its own branch");
            a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);PlayerInputEvents.key(a,71,false);PlayerInputEvents.key(a,71,true);food(a,16,"removed main-hand item cannot fire");
            a.setItemInHand(InteractionHand.OFF_HAND,stack);tick(a);PlayerInputEvents.key(a,71,false);PlayerInputEvents.key(a,71,true);food(a,16,"offhand does not borrow main-hand input");
            ExternalRuleService.publish(a,document("player","jump"),"input-jump");
            var at=h.absoluteVec(new Vec3(1.5,3,1.5));a.setPos(at);a.setOnGround(true);a.setDeltaMovement(Vec3.ZERO);level.addNewPlayer(a);
            var packets=new net.minecraft.server.network.ServerGamePacketListenerImpl(server,a.connection.getConnection(),a,net.minecraft.server.network.CommonListenerCookie.createInitial(a.getGameProfile(),false)){
                @Override public void send(net.minecraft.network.protocol.Packet<?> packet){}
            };
            packets.handleMovePlayer(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.PosRot(at.x,at.y+.42,at.z,0,0,false));
            food(a,15,"accepted vanilla movement packet emits jump");
            packets.handleMovePlayer(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.PosRot(at.x,at.y+.65,at.z,0,0,false));food(a,15,"continued airborne movement is not another jump");
            RealityMod.LOGGER.info("PLAYER_INPUT_ITEM_JUMP_PASS real held-item dispatch, swap/offhand exclusion, accepted vanilla jump packet, no airborne repeat");h.succeed();
        }finally{online.run();a.discard();CreatorWorkbenchService.start(server,data);ExternalRuleService.start(server,data);}
    }
}
