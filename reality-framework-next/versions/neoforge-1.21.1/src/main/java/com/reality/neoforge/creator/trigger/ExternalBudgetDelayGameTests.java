package com.reality.neoforge.creator.trigger;
import com.reality.neoforge.creator.rule.ExternalRuleBudgetGameTests;

import com.reality.common.creator.trigger.CanvasTimeBudgetStore;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_budget_delay_qa") @PrefixGameTestTemplate(false)
public final class ExternalBudgetDelayGameTests {
    private static void check(boolean value,String why){if(!value)throw new GameTestAssertException(why);}
    static JsonObject document(String scope){
        var doc=ExternalRuleBudgetGameTests.document(scope);
        var nodes=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes");
        var trigger=nodes.get(1).getAsJsonObject();trigger.remove("events");trigger.remove("eventMode");
        trigger.getAsJsonObject("mounts").add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":12,\"exit\":\"continue\"}"));
        var value=trigger.getAsJsonObject("mounts").getAsJsonObject("budget").getAsJsonObject("value");value.addProperty("interval",100);value.addProperty("initial",.5);
        return doc;
    }
    @GameTest(template="empty",batch="budget_delay",timeoutTicks=55)
    public static void paid_rule_waits_survive_reload_without_duplicate_or_cross_player_outputs(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var test=data.resolve("budget-delay-"+UUID.randomUUID());var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;
        var leave=ExternalEditorGameTests.onlineForTest(server,a,b);long originalDay=level.getDayTime();var closed=new boolean[1];
        Runnable cleanup=()->{if(closed[0])return;closed[0]=true;leave.run();a.discard();b.discard();level.setDayTime(originalDay);ExternalRuleService.start(server,data);};
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());level.setDayTime(0);ExternalRuleService.start(server,test);
            ExternalRuleService.publish(a,document("player"),"player-budget");ExternalRuleService.publish(a,document("shared"),"shared-budget");
            var world=mod.getHolderBridge().ofLevel(level);var personal=VariableId.parse("budgetqa:player_result");var shared=VariableId.parse("budgetqa:shared_result");world.set(personal,0);world.set(shared,0);
            ExternalRuleService.dispatch("interact",a,"minecraft:overworld");ExternalRuleService.dispatch("interact",a,"minecraft:overworld");ExternalRuleService.dispatch("interact",b,"minecraft:overworld");
            check(world.get(personal)==0&&world.get(shared)==0,"accepted credit does not bypass delay");
            var rows=new CanvasTimeBudgetStore(test).catalog().entries();check(rows.stream().mapToInt(r->r.pending().size()).sum()==3,"A/B personal waits plus one paid shared wait; insufficient B shared input not queued");
            check(rows.stream().allMatch(r->r.format()==3&&r.pending().stream().allMatch(p->p.due()!=null))&&rows.stream().flatMap(r->r.counters().stream()).allMatch(c->c.state().balance().signum()==0),"debit and wait durably committed together");
            h.runAfterDelay(4,()->{level.setDayTime(12000);ExternalRuleService.start(server,test);});
            h.runAfterDelay(9,()->{check(world.get(personal)==0&&world.get(shared)==0,"restart preserves original due time");});
            h.runAfterDelay(17,()->{
                check(world.get(personal)==2&&world.get(shared)==1,"due effects use original players and no second shared consumption");
                check(a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&b.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"native status targets original actors despite closed entry window");
                try{check(new CanvasTimeBudgetStore(test).catalog().entries().stream().allMatch(r->r.pending().isEmpty()),"completed waits removed");}catch(Exception error){throw new GameTestAssertException(error.toString());}
                ExternalRuleService.start(server,test);
            });
            h.runAfterDelay(24,()->{try{check(world.get(personal)==2&&world.get(shared)==1,"completed waits do not replay after reload");RealityMod.LOGGER.info("GLOBAL_BUDGET_DELAY_NATIVE_PASS atomic paid waits, personal/shared isolation, duplicate input blocked, insufficient input ignored, original due across restart, entry window closes, native actor effects and no replay");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}
