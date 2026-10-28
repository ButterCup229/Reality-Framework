package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_global_functions_qa") @PrefixGameTestTemplate(false)
public final class ExternalGlobalFunctionGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"functionqa:count","domain":"world","initial":0},{"id":"functionqa:late","domain":"world","initial":0},{"id":"functionqa:gate","domain":"world","initial":10}],"canvas":{"boards":[{"id":"functions","name":"全局功能测试","scope":"all","nodes":[
        {"id":"root","type":"object","kind":"world","props":{}},
        {"id":"clock","type":"function","ability":"tick","parentId":"root","enabled":true,"params":{"timerMode":"once","delay":5}},
        {"id":"wait","type":"trigger","event":"tick","mounts":{"timer":{"enabled":true,"mode":"delay","ticks":3,"unit":"tick","exit":"continue"}}},
        {"id":"early","type":"effect","effect":"add","target":"world","ref":"functionqa:count","value":1},
        {"id":"late","type":"effect","effect":"add","target":"world","ref":"functionqa:late","value":1},
        {"id":"guard","type":"check","mode":"all","priority":5,"conditions":[{"source":"world","ref":"functionqa:gate","op":"<=","right":"number","value":20}]},
        {"id":"sustain","type":"trigger","event":"sustain"},
        {"id":"status","type":"effect","effect":"status","target":"actor","text":"minecraft:strength","value":1,"duration":10,"enabled":true}],
        "edges":[{"from":"root","to":"clock","port":"next","mount":true},{"from":"clock","to":"early","port":"next"},{"from":"clock","to":"wait","port":"next"},{"from":"wait","to":"late","port":"next"},{"from":"root","to":"guard","port":"next"},{"from":"guard","to":"sustain","port":"yes"},{"from":"sustain","to":"status","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    @GameTest(template="empty",batch="global_functions",timeoutTicks=40)
    public static void source_once_fanout_reload_and_sustained_sibling(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("global-functions-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var closed=new boolean[1];
        Runnable cleanup=()->{if(closed[0])return;closed[0]=true;leave.run();a.discard();b.discard();ExternalRuleService.start(server,data);};
        java.util.function.Consumer<Runnable> guarded=body->{try{body.run();}catch(Throwable failure){cleanup.run();throw failure;}};
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());ExternalRuleService.start(server,workspace);ExternalRuleService.publish(a,document(),"functions");
            var world=mod.getHolderBridge().ofLevel(level);var count=VariableId.parse("functionqa:count");var late=VariableId.parse("functionqa:late");var gate=VariableId.parse("functionqa:gate");world.set(count,0);world.set(late,0);world.set(gate,10);
            check(world.get(count)==0,"publication starts a clock but emits no pulse");
            // PlayerList-only FakePlayers are not level-ticked. Advance the native effect
            // lifecycle explicitly, as the other status GameTests do, without touching renewal.
            h.onEachTick(()->{if(!closed[0]){a.stepNativeEffects();b.stepNativeEffects();}});
            h.runAfterDelay(2,()->guarded.accept(()->ExternalRuleService.start(server,workspace)));
            h.runAfterDelay(7,()->guarded.accept(()->{check(world.get(count)==1&&world.get(late)==0,"source due once after reload; immediate branch is not delayed");for(var p:List.of(a,b))check(p.hasEffect(MobEffects.DAMAGE_BOOST),"sustained sibling renews native effect for each player");}));
            h.runAfterDelay(11,()->guarded.accept(()->{check(world.get(late)==1,"shared source produces one world delayed result, not one per recipient");world.set(gate,50);}));
            h.runAfterDelay(14,()->guarded.accept(()->ExternalRuleService.start(server,workspace)));
            h.runAfterDelay(25,()->guarded.accept(()->{try{check(world.get(count)==1&&world.get(late)==1,"once clock and consumed wait cannot replay");for(var p:List.of(a,b))check(!p.hasEffect(MobEffects.DAMAGE_BOOST),"lost condition stops renewal; prior effect expires naturally");RealityMod.LOGGER.info("GLOBAL_FUNCTIONS_NATIVE_PASS source clock survives reload, shared fanout/recipients, middle output delay and sustained native sibling expires naturally");h.succeed();}finally{cleanup.run();}}));
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
    private ExternalGlobalFunctionGameTests(){}
}
