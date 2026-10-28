package com.reality.neoforge.creator.effect;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.player.PlayerInputGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_effect_recipients_qa") @PrefixGameTestTemplate(false)
public final class EffectRecipientsGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static void food(net.minecraft.server.level.ServerPlayer p,int expected,String message){check(p.getFoodData().getFoodLevel()==expected,message+" actual="+p.getFoodData().getFoodLevel());}
    static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"recipients","name":"多人效果","nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},
        {"id":"use","type":"function","parentId":"root","ability":"use_air","enabled":true,"params":{}},
        {"id":"trigger","type":"trigger","event":"use_air","mounts":{"once":{"enabled":true,"scope":"player","minimum":0,"capacity":1,"initial":1,"reset":"keep"}}},
        {"id":"all","type":"effect","effect":"native_value","nativeOperation":"food_add","target":"actor","value":-1,"recipients":{"mode":"all","excluded":["PlayerB"]}},
        {"id":"named","type":"effect","effect":"native_value","nativeOperation":"food_add","target":"actor","value":-3,"recipients":{"mode":"named","players":["PlayerB"]}},
        {"id":"offline","type":"effect","effect":"native_value","nativeOperation":"food_add","target":"actor","value":-10,"recipients":{"mode":"named","players":["Offline"]}}],
        "edges":[{"from":"root","to":"use","port":"next","mount":true},{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"all","port":"next"},{"from":"trigger","to":"named","port":"next"},{"from":"trigger","to":"offline","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    @GameTest(template="empty",batch="effect_recipients",timeoutTicks=100)
    public static void real_use_targets_players_and_preserves_quota_after_reload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("effect-recipients-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;
        var b=new net.neoforged.neoforge.common.util.FakePlayer(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"PlayerB"));
        var c=new net.neoforged.neoforge.common.util.FakePlayer(server.getLevel(net.minecraft.world.level.Level.NETHER),new com.mojang.authlib.GameProfile(UUID.randomUUID(),"PlayerC"));
        var online=ExternalEditorGameTests.onlineForTest(server,a,b,c);CreatorWorkbenchService.start(server,isolated);
        try{
            for(var p:List.of(a,b,c)){p.setGameMode(GameType.SURVIVAL);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());p.getFoodData().setFoodLevel(20);}
            var doc=document();var nodes=PlayerInputGameTests.board(doc).getAsJsonArray("nodes");nodes.get(4).getAsJsonObject().getAsJsonObject("recipients").getAsJsonArray("players").add(b.getStringUUID());
            ExternalContentDelivery.give(a,doc,"recipients");var stack=a.getMainHandItem();
            stack.getItem().use(level,a,InteractionHand.MAIN_HAND);
            food(a,19,"all includes actor once");food(b,17,"blacklist excludes all effect, named effect applies once despite aliases");food(c,19,"online player in other dimension receives effect");
            CreatorWorkbenchService.start(server,isolated);
            h.runAfterDelay(2,()->{
                try{
                    stack.getItem().use(level,a,InteractionHand.MAIN_HAND);
                    food(a,19,"quota stays spent after reload");food(b,17,"second input does not replay recipients");food(c,19,"other dimension quota does not replay");
                    RealityMod.LOGGER.info("EFFECT_RECIPIENTS_PASS actual item use, 3 players, cross dimension, blacklist, named alias dedup, offline skip, per-trigger quota, catalog reload");h.succeed();
                }finally{online.run();a.discard();b.discard();c.discard();CreatorWorkbenchService.start(server,data);}
            });
        }catch(Throwable e){online.run();a.discard();b.discard();c.discard();CreatorWorkbenchService.start(server,data);throw e;}
    }
    @GameTest(template="empty",batch="effect_recipients_sustained",timeoutTicks=100)
    public static void global_sustained_effect_reaches_other_player_and_unloads(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;
        var b=new net.neoforged.neoforge.common.util.FakePlayer(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"PlayerB"));
        var online=ExternalEditorGameTests.onlineForTest(server,a,b);ExternalRuleService.start(server,data.resolve("effect-recipients-sustain-"+UUID.randomUUID()));
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=PlayerInputGameTests.document("player","sustain");var board=PlayerInputGameTests.board(doc);board.addProperty("scope","all");
            var nodes=board.getAsJsonArray("nodes");nodes.get(0).getAsJsonObject().addProperty("playerId",a.getStringUUID());
            var out=nodes.get(2).getAsJsonObject();out.addProperty("effect","status");out.addProperty("text","minecraft:strength");out.addProperty("value",1);out.addProperty("duration",40);out.addProperty("enabled",true);out.add("recipients",JsonParser.parseString("{\"mode\":\"named\",\"players\":[\"PlayerB\"]}"));
            var published=ExternalRuleService.publish(a,doc,"input-sustain");String id="external:"+published.get("id").getAsString();
            ExternalRuleService.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,server));
            check(!a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"condition actor does not receive Bob's effect");
            check(b.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"sustained rule can resolve online recipient");
            ExternalRuleService.setEnabled(id,false);
            check(!b.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"rule disable removes its effect from other recipient");
            RealityMod.LOGGER.info("EFFECT_RECIPIENTS_SUSTAIN_PASS original actor identity, actual native buff on named player, disable removes recipient buff");h.succeed();
        }finally{online.run();a.discard();b.discard();ExternalRuleService.start(server,data);}
    }
}
