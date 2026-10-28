package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** The reported player -> 60-second interval -> numeric -1 path on real server ticks. */
@GameTestHolder("reality_reported_timer_qa") @PrefixGameTestTemplate(false)
public final class ReportedPlayerTimerGameTests {
    private static Runnable cleanup=()->{};
    @AfterBatch(batch="reported_player_timer") public static void cleanup(net.minecraft.server.level.ServerLevel level){cleanup.run();}
    @AfterBatch(batch="reported_player_timer_branches") public static void cleanupBranches(net.minecraft.server.level.ServerLevel level){cleanup.run();}
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="reported_player_timer",timeoutTicks=5100)
    public static void sixty_second_player_clock_repeats_for_two_players_survives_reload_and_stops(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var mod=RealityMod.getInstance();var original=mod.getPathProvider().resolveWorldPaths(server).dataDir();var data=original.resolve("reported-timer-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(h.getLevel());var b=new ExternalEditorGameTests.Actor(h.getLevel());a.admin=true;
        var offline=ExternalEditorGameTests.onlineForTest(server,a,b);
        cleanup=()->{cleanup=()->{};offline.run();a.discard();b.discard();CreatorWorkbenchService.start(server,original);};
        try{
            CreatorWorkbenchService.start(server,data);
            var doc=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[{"id":"reported:timer","name":"计时数值","domain":"player","initial":5,"min":0,"max":100}],
                "canvas":{"boards":[{"id":"reported-timer","name":"60 秒玩家数值回归","enabled":true,"nodes":[
                {"id":"root","type":"object","kind":"player","props":{}},
                {"id":"clock","type":"trigger","event":"tick","mounts":{"timer":{"enabled":true,"mode":"interval","unit":"second","ticks":60,"exit":"cancel"}}},
                {"id":"out","type":"effect","effect":"add","target":"actor","ref":"reported:timer","value":-1}],
                "edges":[{"from":"root","to":"clock","port":"next"},{"from":"clock","to":"out","port":"next"}]}]}}}}
                """).getAsJsonObject();
            String rule=ExternalRuleService.publish(a,doc,"reported-timer").get("id").getAsString();var variable=VariableId.parse("reported:timer");
            for(var p:List.of(a,b)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());mod.getHolderBridge().ofPlayer(p).set(variable,p==a?5:9);}
            long first=1200-server.overworld().getGameTime()%1200;
            h.runAfterDelay(first+1,()->{
                check(mod.getHolderBridge().ofPlayer(a).get(variable)==4&&mod.getHolderBridge().ofPlayer(b).get(variable)==8,"first actual minute pulse reaches both players exactly once");
                CreatorWorkbenchService.start(server,data);
            });
            h.runAfterDelay(first+1201,()->{
                check(mod.getHolderBridge().ofPlayer(a).get(variable)==3&&mod.getHolderBridge().ofPlayer(b).get(variable)==7,"second actual minute pulse survives service reload without loss or duplication");
                try{ExternalRuleService.setEnabled("external:"+rule,false);}catch(Exception e){throw new RuntimeException(e);}
            });
            h.runAfterDelay(first+2401,()->{
                check(mod.getHolderBridge().ofPlayer(a).get(variable)==3&&mod.getHolderBridge().ofPlayer(b).get(variable)==7,"disabled timer does not continue firing");
                try{ExternalRuleService.setEnabled("external:"+rule,true);}catch(Exception e){throw new RuntimeException(e);}
            });
            h.runAfterDelay(first+3601,()->{
                check(mod.getHolderBridge().ofPlayer(a).get(variable)==2&&mod.getHolderBridge().ofPlayer(b).get(variable)==6,"reenabled timer resumes at its next source pulse");
                RealityMod.LOGGER.info("REPORTED_PLAYER_TIMER_PASS actual 60-second/1200-tick interval, two players, repeated pulse, service reload, stop and resume");
                cleanup.run();h.succeed();
            });
        }catch(Throwable error){RealityMod.LOGGER.error("Reported timer fixture/implementation failure",error);cleanup.run();throw error;}
    }

    @GameTest(template="empty",batch="reported_player_timer_branches",timeoutTicks=110)
    public static void timer_eat_and_change_branches_keep_players_and_clamped_outputs_separate(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var mod=RealityMod.getInstance();var original=mod.getPathProvider().resolveWorldPaths(server).dataDir();var data=original.resolve("reported-timer-branches-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(h.getLevel());var b=new ExternalEditorGameTests.Actor(h.getLevel());a.admin=true;
        var offline=ExternalEditorGameTests.onlineForTest(server,a,b);
        cleanup=()->{cleanup=()->{};offline.run();a.discard();b.discard();CreatorWorkbenchService.start(server,original);};
        try{
            CreatorWorkbenchService.start(server,data);
            var doc=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[
                {"id":"reported:branch","domain":"player","initial":0,"min":0,"max":100},
                {"id":"reported:pulses","domain":"player","initial":0}],
                "canvas":{"boards":[{"id":"timer-branches","name":"定时与吃完数值连锁","enabled":true,"nodes":[
                {"id":"root","type":"object","kind":"player","props":{}},
                {"id":"clock","type":"trigger","event":"tick","mounts":{"timer":{"enabled":true,"mode":"interval","unit":"tick","ticks":7,"exit":"cancel"}}},
                {"id":"minus","type":"effect","effect":"add","target":"actor","ref":"reported:branch","value":-1},
                {"id":"pulse","type":"effect","effect":"add","target":"actor","ref":"reported:pulses","value":1},
                {"id":"eat","type":"trigger","event":"eat"},
                {"id":"plus","type":"effect","effect":"add","target":"actor","ref":"reported:branch","value":1},
                {"id":"change","type":"trigger","event":"change","watchMode":"selected","watches":[{"source":"actor","ref":"reported:branch"}]},
                {"id":"check","type":"check","mode":"all","priority":0,"conditions":[{"source":"actor","ref":"reported:branch","op":">=","right":"number","value":2}]},
                {"id":"consume","type":"effect","effect":"add","target":"actor","ref":"reported:branch","value":-2}],
                "edges":[{"from":"root","to":"clock","port":"next"},{"from":"clock","to":"minus","port":"next"},
                {"from":"clock","to":"pulse","port":"next"},{"from":"root","to":"eat","port":"next"},
                {"from":"eat","to":"plus","port":"next"},{"from":"root","to":"change","port":"next"},
                {"from":"change","to":"check","port":"next"},{"from":"check","to":"consume","port":"yes"}]}]}}}}
                """).getAsJsonObject();
            ExternalRuleService.publish(a,doc,"timer-branches");
            var value=VariableId.parse("reported:branch");var pulses=VariableId.parse("reported:pulses");
            for(var p:List.of(a,b)){
                mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
                mod.getHolderBridge().ofPlayer(p).set(value,0);mod.getHolderBridge().ofPlayer(p).set(pulses,0);
            }
            long first=7-server.overworld().getGameTime()%7;
            h.runAfterDelay(first+1,()->{
                check(mod.getHolderBridge().ofPlayer(a).get(pulses)==1&&mod.getHolderBridge().ofPlayer(b).get(pulses)==1,"clock fires for both players even when subtraction is clamped at zero");
                ExternalRuleService.nativePlayerEvent(com.reality.core.event.EventType.ON_EAT_COMPLETE,a,"timer-qa-eat-1");
                check(mod.getHolderBridge().ofPlayer(a).get(value)==1&&mod.getHolderBridge().ofPlayer(b).get(value)==0,"accepted eating input changes only its actor");
                ExternalRuleService.nativePlayerEvent(com.reality.core.event.EventType.ON_EAT_COMPLETE,a,"timer-qa-eat-2");
            });
            h.runAfterDelay(first+4,()->{
                check(mod.getHolderBridge().ofPlayer(a).get(value)==0,"change branch consumes the second point without creating a timer failure");
                CreatorWorkbenchService.start(server,data);
            });
            h.runAfterDelay(first+64,()->{
                check(mod.getHolderBridge().ofPlayer(a).get(pulses)==10&&mod.getHolderBridge().ofPlayer(b).get(pulses)==10,"ten independent clock pulses survive adjacent eating/change inputs and reload");
                check(mod.getHolderBridge().ofPlayer(a).get(value)==0&&mod.getHolderBridge().ofPlayer(b).get(value)==0,"lower bound remains intact; no invented negative value");
                RealityMod.LOGGER.info("REPORTED_TIMER_BRANCHES_PASS ten pulses per player, clamped no-op separated from firing, accepted eating input, change consumption and reload");
                cleanup.run();h.succeed();
            });
        }catch(Throwable error){cleanup.run();throw error;}
    }
}
