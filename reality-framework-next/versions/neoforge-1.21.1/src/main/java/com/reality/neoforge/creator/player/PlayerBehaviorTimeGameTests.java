package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.common.creator.rule.ExternalRulePublication;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** One disposable real-food path, with runtime switches and overlapping restrictions. */
@GameTestHolder("reality_behavior_time_qa") @PrefixGameTestTemplate(false)
public final class PlayerBehaviorTimeGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    @GameTest(template="empty",timeoutTicks=140)
    public static void upload_hot_switch_eat_and_behavior_expiry(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var isolated=data.resolve("behavior-time-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);a.getFoodData().setFoodLevel(10);
        var b=new ExternalEditorGameTests.Actor(level);var offline=ExternalEditorGameTests.onlineForTest(server,a,b);
        CreatorWorkbenchService.start(server,isolated);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
        Runnable cleanup=()->{offline.run();CreatorWorkbenchService.start(server,data);a.discard();b.discard();};
        try{
            var d=JsonParser.parseString("""
              {"privateContent":{"studio":{"variables":[{"id":"behavior_time:meal","domain":"player","initial":0}],"canvas":{"boards":[{"id":"meal","name":"食用与行为时间","kind":"player","enabled":true,"nodes":[
              {"id":"root","type":"object","kind":"player","props":{}},
              {"id":"eat","type":"trigger","event":"eat"},
              {"id":"add","type":"effect","effect":"add","target":"target","ref":"behavior_time:meal","value":1},
              {"id":"wait","type":"effect","effect":"behavior","target":"actor","behaviorAction":"eat_item","behaviorDecision":"deny","behaviorMode":"timed","behaviorTicks":20},
              {"id":"check","type":"check","priority":5,"mode":"all","conditions":[{"source":"target","ref":"behavior_time:meal","op":">=","right":"number","value":2}]},
              {"id":"live","type":"effect","effect":"behavior","target":"actor","behaviorAction":"eat_item","behaviorDecision":"deny"}],
              "edges":[{"from":"root","to":"eat","port":"next"},{"from":"eat","to":"add","port":"next"},{"from":"eat","to":"wait","port":"next"},{"from":"root","to":"check","port":"next"},{"from":"check","to":"live","port":"yes"}]}]}}}}
              """).getAsJsonObject();
            var original=d.deepCopy();var receipt=ExternalRuleService.uploadAsync(a,d,"meal",()->true).join();String id="external:"+receipt.get("id").getAsString();var value=VariableId.parse("behavior_time:meal");var holder=mod.getHolderBridge().ofPlayer(a);holder.set(value,0);
            check(!receipt.get("enabled").getAsBoolean(),"first upload defaults off, even with old enabled draft");
            ExternalRuleService.dispatch("eat",a,level.dimension().location().toString());check(holder.get(value)==0,"uploaded off rule is inactive");
            long revision=CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong();CreatorWorkbenchService.setRuleEnabled(server,id,true,revision);
            var board=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();board.addProperty("enabled",false);
            var updated=ExternalRuleService.uploadAsync(a,d,"meal",()->true).join();check(updated.get("enabled").getAsBoolean(),"upload preserves hot enabled state instead of draft flag");
            board.addProperty("enabled",true);check(original.equals(d),"upload never changes authored graph or values");
            var status=CreatorWorkbenchService.ruleStatus(server);ExternalRulePublication.attachBoardIds(status,d);check(status.getAsJsonArray("rules").get(0).getAsJsonObject().get("boardId").getAsString().equals("meal"),"UI maps stable board identity");
            CreatorWorkbenchService.start(server,isolated);check(ExternalRuleService.rows().get(0).getAsJsonObject().get("enabled").getAsBoolean(),"hot switch survives reload");
            a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.APPLE));check(Items.APPLE.use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction(),"real vanilla apple use starts");
            h.onEachTick(()->{if(a.isUsingItem())a.stepUse();});
            h.runAfterDelay(40,()->{try{
                check(a.getMainHandItem().isEmpty(),"the last actual apple was consumed");check(mod.getHolderBridge().ofPlayer(a).get(value)==1,"actual eat adds exactly one to rule player");
                check(!PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.EAT_ITEM),"timed eating restriction active");check(PlayerBehaviorEvents.allows(b,CanvasPlayerBehavior.Action.EAT_ITEM),"no restriction leaks to another player");
                mod.getHolderBridge().ofPlayer(a).set(value,2);
            }catch(Throwable error){cleanup.run();throw new RuntimeException(error);}});
            h.runAfterDelay(70,()->{try{
                check(!PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.EAT_ITEM),"expiry cannot lift another conditional restriction");
                mod.getHolderBridge().ofPlayer(a).set(value,0);check(PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.EAT_ITEM),"expired timed source plus false live condition restores normal use");
                long current=CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong();CreatorWorkbenchService.setRuleEnabled(server,id,false,current);
                ExternalRuleService.dispatch("eat",a,level.dimension().location().toString());check(mod.getHolderBridge().ofPlayer(a).get(value)==0,"hot close stops effects immediately without upload");
                RealityMod.LOGGER.info("BEHAVIOR_TIME_HOT_SWITCH_EAT_PASS first upload off, hot start/stop, retained switch on upload/reload, real last apple +1, per-player expiry, conditional control survives");h.succeed();
            }catch(Throwable error){throw new RuntimeException(error);}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    private PlayerBehaviorTimeGameTests(){}
}
