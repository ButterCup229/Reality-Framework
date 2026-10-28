package com.reality.neoforge.creator.rule;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.common.creator.trigger.CanvasTimeBudgetStore;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** New rule-clock behavior only, in an isolated data directory. */
@GameTestHolder("reality_rule_budget_qa") @PrefixGameTestTemplate(false)
public final class ExternalRuleBudgetGameTests {
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static long pendingPolls(){try{
        var field=ExternalRuleService.class.getDeclaredField("timeBudgets");field.setAccessible(true);
        return ((ExternalRuleTimeBudgets)field.get(null)).pendingPolls();
    }catch(ReflectiveOperationException error){throw new IllegalStateException(error);}}
    public static JsonObject document(String scope){return JsonParser.parseString("""
      {"privateContent":{"studio":{"variables":[{"id":"budgetqa:RESULT","domain":"world","initial":0}],"canvas":{"boards":[{"id":"BUDGET","name":"计时 SCOPENAME","scope":"event","nodes":[
      {"id":"root","type":"object","kind":"world","props":{}},
      {"id":"input","type":"trigger","event":"interact","events":["interact","attack"],"eventMode":"all","mounts":{"window":{"enabled":true,"startTick":0,"endTick":1000},"budget":{"enabled":true,"id":"budgetqa:charge","name":"储量","value":{"mode":"fixed","scope":"SCOPE","unit":"tick","interval":5,"increment":0.25,"threshold":0.5,"capacity":1,"cost":0.5,"initial":0}}}},
      {"id":"out","type":"effect","effect":"add","target":"world","ref":"budgetqa:RESULT","value":1},
      {"id":"status","type":"effect","effect":"status","target":"actor","text":"minecraft:strength","value":1,"duration":40,"enabled":true}],
      "edges":[{"from":"root","to":"input","port":"next"},{"from":"input","to":"out","port":"next"},{"from":"input","to":"status","port":"next"}]}]}}}}
      """.replace("RESULT",scope+"_result").replace("BUDGET",scope+"-budget").replace("SCOPENAME",scope).replace("SCOPE",scope)).getAsJsonObject();}
    @GameTest(template="empty",batch="rule_budget",timeoutTicks=70)
    public static void real_rules_require_funded_actions_and_never_replay_early_clicks(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var test=data.resolve("rule-budget-"+UUID.randomUUID());var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;
        var leave=ExternalEditorGameTests.onlineForTest(server,a,b);long day=level.getDayTime();var closed=new boolean[1];var quietPolls=new long[1];
        Runnable cleanup=()->{if(closed[0])return;closed[0]=true;leave.run();a.discard();b.discard();level.setDayTime(day);ExternalRuleService.start(server,data);};
        try{
            level.setDayTime(0);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            ExternalRuleService.start(server,test);ExternalRuleService.publish(a,document("player"),"player-budget");var shared=ExternalRuleService.publish(a,document("shared"),"shared-budget").get("id").getAsString();
            var world=mod.getHolderBridge().ofLevel(level);var personal=VariableId.parse("budgetqa:player_result");var common=VariableId.parse("budgetqa:shared_result");world.set(personal,0);world.set(common,0);
            ExternalRuleService.dispatch("interact",a,"minecraft:overworld");ExternalRuleService.dispatch("attack",b,"minecraft:overworld");
            check(world.get(personal)==0&&world.get(common)==0,"different players cannot pool actions");
            ExternalRuleService.dispatch("attack",a,"minecraft:overworld");ExternalRuleService.dispatch("interact",b,"minecraft:overworld");
            check(world.get(personal)==0&&world.get(common)==0,"insufficient actions do not execute or become a waiting event");
            h.runAfterDelay(6,()->{level.setDayTime(12000);ExternalRuleService.start(server,test);});
            h.runAfterDelay(14,()->{
                check(pendingPolls()==0,"idle restored rules are not polled every tick or on refill");
                check(world.get(personal)==0&&world.get(common)==0,"refill and restart cannot replay insufficient old clicks");level.setDayTime(0);
                ExternalRuleService.dispatch("attack",a,"minecraft:overworld");ExternalRuleService.dispatch("interact",b,"minecraft:overworld");
                check(world.get(personal)==0&&world.get(common)==0,"fresh steps neither borrow early clicks nor another player's action");
                ExternalRuleService.dispatch("interact",a,"minecraft:overworld");ExternalRuleService.dispatch("attack",b,"minecraft:overworld");
                check(world.get(personal)==2&&world.get(common)==1,"personal funds pay independently; shared insufficient completion is rejected");
                check(a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&b.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"original players receive native effects");
            });
            h.runAfterDelay(24,()->{
                check(world.get(personal)==2&&world.get(common)==1,"later refill does not execute B's rejected final action");
                ExternalRuleService.dispatch("attack",b,"minecraft:overworld");check(world.get(common)==2,"fresh action after refill completes B's funded shared combination");
                try{
                    var saved=new CanvasTimeBudgetStore(test);check(saved.catalog().entries().size()==2,"two world-private rule clocks");check(saved.catalog().entries().stream().allMatch(s->s.pending().isEmpty()),"all completions consumed");
                    try(var rows=java.nio.file.Files.list(test.resolve("creator-rule-budget-records"))){check(rows.count()==2,"each actual rule clock has its own private record");}
                    ExternalRuleService.setEnabled("external:"+shared,false);ExternalRuleService.setEnabled("external:"+shared,true);
                    quietPolls[0]=pendingPolls();
                }catch(Exception e){throw new GameTestAssertException(e.toString());}
            });
            h.runAfterDelay(38,()->{try{check(world.get(personal)==2&&world.get(common)==2,"toggle and refill do not fabricate another action");check(pendingPolls()==quietPolls[0],"settled/partial rules do not cause an idle whole-rule sweep");RealityMod.LOGGER.info("GLOBAL_TIME_BUDGET_GATE_NATIVE_PASS insufficient clicks ignored, refill and restart do not replay, personal/shared, player-isolated ALL, fresh funded input, native actor, toggle, private records and no idle budget sweeps");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}
