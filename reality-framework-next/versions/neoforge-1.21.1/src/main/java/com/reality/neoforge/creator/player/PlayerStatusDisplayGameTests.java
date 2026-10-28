package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Real compiler, source ownership, storage and per-player snapshot path; not a hand-built UI fixture. */
@GameTestHolder("reality_status_display_qa") @PrefixGameTestTemplate(false)
public final class PlayerStatusDisplayGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    public static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"statusdisplay:value","name":"状态测试数值","domain":"player","initial":10}],"canvas":{"boards":[{"id":"statusdisplay","name":"状态展示测试","kind":"player","enabled":true,"nodes":[
        {"id":"root","type":"object","kind":"player","props":{}},
        {"id":"eat","type":"trigger","event":"eat"},
        {"id":"buff","type":"effect","effect":"buff","target":"actor","ref":"statusdisplay:value","value":5,"text":"statusdisplay:shown","duration":20,"enabled":true,"presentation":{"visible":true,"name":"数值BUFF","description":"自定义描述","icon":"item:minecraft:apple"}},
        {"id":"hidden","type":"effect","effect":"buff","target":"actor","ref":"statusdisplay:value","value":2,"text":"statusdisplay:hidden","duration":20,"enabled":true,"presentation":{"visible":false,"name":"不可见BUFF","description":"不发送","icon":""}},
        {"id":"native","type":"effect","effect":"status","target":"actor","text":"minecraft:speed","value":1,"duration":20,"enabled":true,"presentation":{"visible":true,"name":"药水BUFF","description":"原生效果描述","icon":"texture:minecraft:textures/item/sugar.png"}},
        {"id":"timed","type":"effect","effect":"behavior","target":"actor","behaviorAction":"eat_item","behaviorDecision":"deny","behaviorMode":"timed","behaviorTicks":20,"presentation":{"visible":true,"name":"禁止食用","description":"等待20tick","icon":"item:minecraft:barrier"}},
        {"id":"check","type":"check","priority":5,"mode":"all","conditions":[{"source":"actor","ref":"statusdisplay:value","op":">","right":"number","value":0}]},
        {"id":"conditional","type":"effect","effect":"behavior","target":"actor","behaviorAction":"interact_block","behaviorDecision":"deny","presentation":{"visible":true,"name":"安静交互","description":"数值大于0时限制","icon":""}}],
        "edges":[{"from":"root","to":"eat","port":"next"},{"from":"eat","to":"buff","port":"next"},{"from":"eat","to":"hidden","port":"next"},{"from":"eat","to":"native","port":"next"},{"from":"eat","to":"timed","port":"next"},{"from":"root","to":"check","port":"next"},{"from":"check","to":"conditional","port":"yes"}]}]}}}}
        """).getAsJsonObject();}
    @GameTest(template="empty",timeoutTicks=50)
    public static void native_strong_then_weak_presentation_follows_hidden_chain(GameTestHelper helper){
        var actor=new ExternalEditorGameTests.Actor(helper.getLevel());
        var weak=new com.reality.core.creator.effect.CanvasStatusPresentation(true,"弱效果","长效果原描述","item:minecraft:sugar");
        var strong=new com.reality.core.creator.effect.CanvasStatusPresentation(true,"强效果","短效果描述","item:minecraft:diamond");
        var hidden=new com.reality.core.creator.effect.CanvasStatusPresentation(false,"隐藏强效果","不展示","item:minecraft:barrier");
        com.reality.neoforge.holder.NativeStatusEffects.plan(actor,List.of(new com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus("minecraft:speed",40,1,true,weak))).apply();
        var change=com.reality.neoforge.holder.NativeStatusEffects.plan(actor,List.of(new com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus("minecraft:speed",10,3,true,strong)));
        change.apply();check(com.reality.neoforge.holder.NativeRuleStatuses.displays(actor).getFirst().presentation().equals(strong),"strong effect shows strong metadata");
        change.restore();check(com.reality.neoforge.holder.NativeRuleStatuses.displays(actor).getFirst().presentation().equals(weak),"rollback restores exact weak presentation");
        com.reality.neoforge.holder.NativeStatusEffects.plan(actor,List.of(new com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus("minecraft:speed",10,3,true,strong))).apply();
        var saved=(net.minecraft.nbt.CompoundTag)actor.getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED).save();
        check(saved.contains("id")&&saved.contains("hidden_effect")&&!saved.getCompound("hidden_effect").contains("id"),"exercise real 1.21.1 native hidden Details without a duplicate type id");
        helper.onEachTick(actor::stepNativeEffects);
        helper.runAfterDelay(14,()->{
            check(actor.getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED).getAmplifier()==0,"native hidden chain restores weak effect");
            check(com.reality.neoforge.holder.NativeRuleStatuses.displays(actor).getFirst().presentation().equals(weak),"expired strong label does not stick to weak effect");
            com.reality.neoforge.holder.NativeStatusEffects.plan(actor,List.of(new com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus("minecraft:speed",5,4,true,hidden))).apply();
            check(com.reality.neoforge.holder.NativeRuleStatuses.displays(actor).isEmpty(),"hidden stronger status hides its label without removing native effect");
        });
        helper.runAfterDelay(23,()->{try{
            check(com.reality.neoforge.holder.NativeRuleStatuses.displays(actor).getFirst().presentation().equals(weak),"weak visible label returns after hidden stronger status expires");
            actor.removeEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED);check(com.reality.neoforge.holder.NativeRuleStatuses.displays(actor).isEmpty(),"explicit native cure removes all presentation history");
            RealityMod.LOGGER.info("PLAYER_NATIVE_STATUS_PRESENTATION_PASS stronger/hidden effect expiry restores weak label, rollback, cure");helper.succeed();
        }finally{actor.discard();}});
    }
    @GameTest(template="empty",timeoutTicks=80)
    public static void own_player_hidden_expiry_rule_close_and_conditional_control(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var unregister=ExternalEditorGameTests.onlineForTest(server,a,b);
        var isolated=data.resolve("status-display-"+UUID.randomUUID());CreatorWorkbenchService.start(server,isolated);
        Runnable cleanup=()->{unregister.run();CreatorWorkbenchService.start(server,data);a.discard();b.discard();};
        try{
            for(var player:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
            String id="external:"+ExternalRuleService.publish(a,document(),"statusdisplay").get("id").getAsString();ExternalRuleService.setEnabled(id,true);
            var value=VariableId.parse("statusdisplay:value");var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);ah.set(value,10);bh.set(value,0);
            ExternalRuleService.dispatch("eat",a,level.dimension().location().toString());
            var snapshot=PlayerStatusDisplays.snapshot(a);check(snapshot.entries().size()==4,"numeric, native, timed and conditional display rows: "+snapshot);
            check(snapshot.entries().stream().noneMatch(row->row.name().equals("不可见BUFF")),"hidden metadata is not sent");check(ah.get(value)==17,"hidden BUFF still contributes normally");
            check(PlayerStatusDisplays.snapshot(b).entries().isEmpty()&&bh.get(value)==0,"no presentation or effect leaks to another player");
            check(!PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.INTERACT_BLOCK),"display does not change actual interaction restrictions");
            // Keep an unrelated vanilla hidden chain while withdrawing our rule. Both
            // surviving details must decode with the parent type, without owning it.
            a.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED,80,1));
            a.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED,10,3));
            ExternalRuleService.setEnabled(id,false);check(PlayerStatusDisplays.snapshot(a).entries().isEmpty(),"rule close removes all owned presentation and effects");check(ah.get(value)==10,"close preserves numeric base");
            var nativeKept=(net.minecraft.nbt.CompoundTag)a.getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED).save();
            check(a.getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED).getAmplifier()==3&&nativeKept.getCompound("hidden_effect").getInt("amplifier")==1,"rule close restores an unrelated strong and hidden weak native chain");
            ExternalRuleService.setEnabled(id,true);ExternalRuleService.dispatch("eat",a,level.dimension().location().toString());
            helper.onEachTick(()->{a.stepNativeEffects();b.stepNativeEffects();});
            helper.runAfterDelay(24,()->{try{
                var remaining=PlayerStatusDisplays.snapshot(a).entries();check(remaining.size()==1&&remaining.getFirst().name().equals("安静交互"),"timed states expire while active conditional permission remains: "+remaining);
                check(a.getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED).getAmplifier()==1,"unrelated weaker native effect survives source removal and real ticking");
                ah.set(value,0);check(PlayerStatusDisplays.snapshot(a).entries().isEmpty(),"false condition removes permission presentation");check(PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.INTERACT_BLOCK),"condition stop restores original interaction");
                RealityMod.LOGGER.info("PLAYER_STATUS_DISPLAY_PASS own-player, hidden effect retained, native/custom status, timed/conditional behavior, hot close, expiry");helper.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}
