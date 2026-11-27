package com.reality.neoforge.creator.content;

import com.reality.common.creator.trigger.CanvasTimeBudgetStore;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_global_flow_qa") @PrefixGameTestTemplate(false)
public final class ExternalRuleFlowGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"flowqa:gate","name":"条件","domain":"world","initial":10},{"id":"flowqa:early","domain":"world","initial":0},{"id":"flowqa:count","domain":"world","initial":0},{"id":"flowqa:player","domain":"player","initial":0}],"canvas":{"boards":[{"id":"flow","name":"全局连续测试","scope":"event","nodes":[
        {"id":"root","type":"object","kind":"world","props":{}},
        {"id":"use","type":"trigger","event":"interact","mounts":{"budget":{"enabled":true,"id":"flowqa:first","name":"首次","value":{"mode":"pause_ready","scope":"player","unit":"tick","interval":1000,"increment":1,"threshold":1,"capacity":1,"cost":1,"initial":1}},"timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":3,"exit":"continue"}}},
        {"id":"check","type":"check","priority":5,"mode":"all","conditions":[{"source":"world","ref":"flowqa:gate","op":"<=","right":"number","value":20}]},
        {"id":"attack","type":"trigger","event":"attack","mounts":{"budget":{"enabled":true,"id":"flowqa:last","name":"末次","value":{"mode":"pause_ready","scope":"player","unit":"tick","interval":1000,"increment":1,"threshold":1,"capacity":1,"cost":1,"initial":1}},"timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":5,"exit":"continue"}}},
        {"id":"out","type":"effect","effect":"add","target":"world","ref":"flowqa:count","value":1},
        {"id":"personal","type":"effect","effect":"add","target":"actor","ref":"flowqa:player","value":1},
        {"id":"early","type":"effect","effect":"add","target":"world","ref":"flowqa:early","value":1}],
        "edges":[{"from":"root","to":"use","port":"next"},{"from":"use","to":"check","port":"next"},{"from":"check","to":"attack","port":"yes"},{"from":"attack","to":"out","port":"next"},{"from":"attack","to":"personal","port":"next"},{"from":"use","to":"early","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    private static JsonObject clocks(String scope,long interval,boolean delay){
        var d=document();var studio=d.getAsJsonObject("privateContent").getAsJsonObject("studio");String id="flowqa:auto_"+scope;
        studio.add("variables",JsonParser.parseString("[{\"id\":\""+id+"\",\"domain\":\"world\",\"initial\":0}]"));
        var board=studio.getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();board.addProperty("id",scope);board.addProperty("scope",scope);board.addProperty("name","自动并行"+scope);
        board.add("nodes",JsonParser.parseString("[{\"id\":\"root\",\"type\":\"object\",\"kind\":\"world\",\"props\":{}},{\"id\":\"a\",\"type\":\"trigger\",\"event\":\"tick\"},{\"id\":\"b\",\"type\":\"trigger\",\"event\":\"tick\"},{\"id\":\"out\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"world\",\"ref\":\""+id+"\",\"value\":1}]"));
        board.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"a\",\"port\":\"next\"},{\"from\":\"root\",\"to\":\"b\",\"port\":\"next\"},{\"from\":\"a\",\"to\":\"out\",\"port\":\"next\"},{\"from\":\"b\",\"to\":\"out\",\"port\":\"next\"}]"));
        for(int index:List.of(1,2)){var n=board.getAsJsonArray("nodes").get(index).getAsJsonObject();n.addProperty("ticks",interval);if(delay)n.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"continue\"}}"));}
        return d;
    }
    @GameTest(template="empty",batch="global_flow",timeoutTicks=38)
    public static void publish_personal_flow_paid_steps_reload_and_disable(GameTestHelper h)throws Exception{
        exercisePaidFlow(h, false);
    }

    @GameTest(template="empty",batch="global_flow_closed",timeoutTicks=38)
    public static void closing_condition_cancels_paid_waits_for_both_players(GameTestHelper h)throws Exception{
        exercisePaidFlow(h, true);
    }

    private static void exercisePaidFlow(GameTestHelper h, boolean closeGate) throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("global-flow-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var closed=new boolean[1];
        Runnable cleanup=()->{if(closed[0])return;closed[0]=true;leave.run();a.discard();b.discard();ExternalRuleService.start(server,data);};
        java.util.function.Consumer<Runnable> guarded=body->{try{body.run();}catch(Throwable failure){cleanup.run();throw failure;}};
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());ExternalRuleService.start(server,workspace);
            var receipt=ExternalRuleService.publish(a,document(),"flow");check(ExternalRuleService.rows().size()==1,"one authored rule, one switch");
            var ruleId = UUID.fromString(receipt.get("id").getAsString());
            var flow = new com.reality.common.creator.rule.ExternalRuleStore(workspace).catalog().rules().stream()
                    .filter(rule -> rule.id().equals(ruleId)).findFirst().orElseThrow();
            var progress = new com.reality.common.creator.rule.ExternalRuleProgressStore(workspace);
            int expectedCompletions = closeGate ? 0 : 2;
            var world=mod.getHolderBridge().ofLevel(level);var personal=VariableId.parse("flowqa:player");for(var p:List.of(a,b))mod.getHolderBridge().ofPlayer(p).set(personal,0);
            var count=VariableId.parse("flowqa:count");var early=VariableId.parse("flowqa:early");var gate=VariableId.parse("flowqa:gate");world.set(count,0);world.set(early,0);world.set(gate,10);
            long sample=level.getGameTime();check(sample>30,"isolation world has a usable absolute clock");
            ExternalRuleService.publish(a,clocks("world",sample,false),"world");ExternalRuleService.publish(a,clocks("all",sample,true),"all");
            var worldClock=VariableId.parse("flowqa:auto_world");var allClock=VariableId.parse("flowqa:auto_all");world.set(worldClock,0);world.set(allClock,0);
            ExternalRuleService.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,server));
            ExternalRuleService.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,server));
            check(world.get(worldClock)==1&&world.get(allClock)==0,"parallel due inputs share one output and duplicate clock samples are ignored");
            ExternalRuleService.dispatch("interact",a,"minecraft:overworld");ExternalRuleService.dispatch("attack",b,"minecraft:overworld");ExternalRuleService.dispatch("attack",a,"minecraft:overworld");
            check(world.get(count)==0,"middle wait does not retain premature attack");
            h.runAfterDelay(2,()->guarded.accept(()->ExternalRuleService.start(server,workspace)));
            h.runAfterDelay(5,()->guarded.accept(()->{
                check(world.get(worldClock)==1&&world.get(allClock)==1,"all-player delayed batch merges shared world output after reload");
                check(world.get(early)==1&&world.get(count)==0,"first branch wait and shared debit survived restart");ExternalRuleService.dispatch("attack",a,"minecraft:overworld");ExternalRuleService.dispatch("attack",a,"minecraft:overworld");ExternalRuleService.dispatch("interact",b,"minecraft:overworld");
            }));
            h.runAfterDelay(7,()->guarded.accept(()->ExternalRuleService.start(server,workspace)));
            h.runAfterDelay(9,()->guarded.accept(()->{
                check(world.get(early)==2,"B owns separate first step");
                ExternalRuleService.dispatch("attack",b,"minecraft:overworld");
                try {
                    for (var player : List.of(a,b)) {
                        var rows = progress.flowEntries(flow, player.getUUID());
                        check(rows.stream().anyMatch(row -> row.pending() != null),
                                "both accepted waits must exist on disk before changing the guard");
                    }
                } catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
                // Both runs change the value. Only crossing the authored <=20 threshold closes the guard.
                world.set(gate,closeGate ? 50 : 19);
                if (closeGate) ExternalRuleService.dispatch("attack",a,"minecraft:overworld");
            }));
            h.runAfterDelay(17,()->guarded.accept(()->{
                check(world.get(count)==expectedCompletions,"pending outputs follow the current guard");
                for(var player:List.of(a,b))check(mod.getHolderBridge().ofPlayer(player).get(personal)==(closeGate?0:1),"effects retain their original player");
                try{var credits=new CanvasTimeBudgetStore(workspace).catalog().entries();check(credits.size()==2,"one account per authored source, not per branch");check(credits.stream().flatMap(s->s.counters().stream()).allMatch(c->c.state().balance().signum()==0),"successful earlier consumption is not refunded");
                    ExternalRuleService.setEnabled("全局连续测试",false);ExternalRuleService.setEnabled("全局连续测试",true);
                }catch(Exception error){throw new IllegalStateException(error);}
                world.set(gate,10);ExternalRuleService.dispatch("interact",a,"minecraft:overworld");
            }));
            h.runAfterDelay(21,()->guarded.accept(()->{ExternalRuleService.dispatch("attack",a,"minecraft:overworld");try{ExternalRuleService.setEnabled("全局连续测试",false);}catch(Exception error){throw new IllegalStateException(error);}ExternalRuleService.start(server,workspace);}));
            h.runAfterDelay(30,()->guarded.accept(()->{try{check(world.get(count)==expectedCompletions,"disabled generation never replays paid waits");RealityMod.LOGGER.info("GLOBAL_FLOW_NATIVE_PASS one publication/switch, per-player current guards, source debit sharing, middle/final waits, private persistence, reload and generation invalidation");h.succeed();}finally{cleanup.run();}}));
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
}
