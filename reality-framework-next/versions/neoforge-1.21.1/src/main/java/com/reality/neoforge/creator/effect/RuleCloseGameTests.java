package com.reality.neoforge.creator.effect;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.player.PlayerBehaviorEvents;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.holder.NativeRuleStatuses;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.effect.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_rule_close_qa") @PrefixGameTestTemplate(false)
public final class RuleCloseGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static JsonObject document(String name,int level){
        var doc=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[{"id":"rule_close:p","domain":"player","initial":0},{"id":"rule_close:w","domain":"world","initial":0}],"canvas":{"boards":[{"id":"close-a","name":"Close A","kind":"player","nodes":[
          {"id":"root","type":"object","kind":"player","props":{}},{"id":"eat","type":"trigger","event":"eat"},
          {"id":"strength","type":"effect","effect":"status","target":"actor","text":"minecraft:strength","duration":200,"value":3,"enabled":true},
          {"id":"poison","type":"effect","effect":"status","target":"actor","text":"minecraft:poison","duration":200,"value":1,"enabled":true},
          {"id":"buff","type":"effect","effect":"buff","target":"actor","ref":"rule_close:p","value":10,"text":"rule_close:a","duration":200,"enabled":true},
          {"id":"world","type":"effect","effect":"buff","target":"world","ref":"rule_close:w","value":10,"text":"rule_close:a","duration":200,"enabled":true},
          {"id":"add","type":"effect","effect":"add","target":"actor","ref":"rule_close:p","value":1},
          {"id":"behavior","type":"effect","effect":"behavior","target":"actor","behaviorAction":"eat_item","behaviorDecision":"deny","behaviorMode":"timed","behaviorTicks":200}],
          "edges":[{"from":"root","to":"eat","port":"next"},{"from":"eat","to":"strength","port":"next"},{"from":"eat","to":"poison","port":"next"},{"from":"eat","to":"buff","port":"next"},{"from":"eat","to":"world","port":"next"},{"from":"eat","to":"add","port":"next"},{"from":"eat","to":"behavior","port":"next"}]}]}}}}
          """).getAsJsonObject();
        var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();board.addProperty("id",name);board.addProperty("name",name);
        for(var n:board.getAsJsonArray("nodes")){var node=n.getAsJsonObject();String id=node.get("id").getAsString();if(id.equals("strength")){node.addProperty("value",level);node.addProperty("duration",level==3?200:100);}if(id.equals("buff")||id.equals("world"))node.addProperty("text","rule_close:"+name);if(id.equals("poison")&&level==2)node.addProperty("text","minecraft:speed");}
        return doc;
    }
    @GameTest(template="empty",timeoutTicks=70)
    public static void close_revokes_own_statuses_and_preserves_other_sources(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var isolated=data.resolve("rule-close-"+UUID.randomUUID());var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);
        var unregister=ExternalEditorGameTests.onlineForTest(server,a);CreatorWorkbenchService.start(server,isolated);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
        Runnable cleanup=()->{unregister.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            String ra="external:"+ExternalRuleService.uploadAsync(a,document("close_a",3),"close_a",()->true).join().get("id").getAsString();
            String rb="external:"+ExternalRuleService.uploadAsync(a,document("close_b",2),"close_b",()->true).join().get("id").getAsString();
            ExternalRuleService.setEnabled(ra,true);ExternalRuleService.setEnabled(rb,true);
            var p=VariableId.parse("rule_close:p");var w=VariableId.parse("rule_close:w");var player=mod.getHolderBridge().ofPlayer(a);var world=mod.getHolderBridge().ofLevel(level);player.set(p,0);world.set(w,0);
            a.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST,500,0));a.addEffect(new MobEffectInstance(MobEffects.JUMP,500,0));
            ExternalRuleService.dispatch("eat",a,level.dimension().location().toString());
            check(a.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier()==2&&a.hasEffect(MobEffects.POISON),"both owned native effects were applied");
            check(player.get(p)==22&&world.get(w)==20,"both temporary sources plus completed permanent additions");
            check(!PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.EAT_ITEM),"timed behavior active before close");
            for(int tick=0;tick<7;tick++)a.stepNativeEffects();
            var ledger=NativeRuleStatuses.snapshot(a);var strength=(net.minecraft.nbt.CompoundTag)a.getEffect(MobEffects.DAMAGE_BOOST).save();
            NativeRuleStatuses.restore(b,ledger,()->b.forceAddEffect(MobEffectInstance.load(strength),null));
            // A real reload must retain source metadata; closing afterwards cannot leave offline residue.
            CreatorWorkbenchService.start(server,isolated);
            ExternalRuleService.setEnabled(ra,false);
            check(!a.hasEffect(MobEffects.POISON),"closing immediately clears its poison, not at expiry");
            check(a.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier()==1&&a.hasEffect(MobEffects.MOVEMENT_SPEED)&&a.hasEffect(MobEffects.JUMP),"other rule and vanilla sources survive stronger-source close");
            check(a.getEffect(MobEffects.DAMAGE_BOOST).getDuration()==93,"surviving source keeps remaining duration, not its original full duration");
            check(player.get(p)==12&&world.get(w)==10,"only closed rule's player/world temporary modifiers removed");
            check(!PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.EAT_ITEM),"other timed restriction remains");
            NativeRuleStatuses.retain(b);check(b.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier()==1,"offline native NBT pruned before resuming");
            ExternalRuleService.setEnabled(rb,false);
            check(a.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier()==0&&!a.hasEffect(MobEffects.MOVEMENT_SPEED)&&a.hasEffect(MobEffects.JUMP),"last rule close preserves unrelated vanilla potion and hidden fallback");
            check(player.get(p)==2&&world.get(w)==0,"completed add is never rolled back");check(PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.EAT_ITEM),"no timed restriction survives close");
            ExternalRuleService.setEnabled(ra,true);check(!a.hasEffect(MobEffects.POISON)&&player.get(p)==2,"restart never resurrects previous generation");
            ExternalRuleService.dispatch("eat",a,level.dimension().location().toString());
            a.removeEffect(MobEffects.DAMAGE_BOOST);ExternalRuleService.setEnabled(ra,false);check(!a.hasEffect(MobEffects.DAMAGE_BOOST),"explicit cure stays cleared after close; no baseline resurrection");
            ExternalRuleService.setEnabled(ra,true);ExternalRuleService.dispatch("eat",a,level.dimension().location().toString());double base=player.get(p)-10;
            ExternalRuleService.withdraw(a,"close_a");check(!ExternalRuleService.applied("close_a")&&!a.hasEffect(MobEffects.POISON)&&player.get(p)==base&&world.get(w)==0&&PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.EAT_ITEM),"withdraw unloads rule and effects while retaining completed numeric changes");
            CreatorWorkbenchService.start(server,isolated);check(!ExternalRuleService.applied("close_a"),"withdrawal persists on restart");
            RealityMod.LOGGER.info("RULE_CLOSE_REVOKE_PASS native/temporary/behavior cleanup, other rule and vanilla fallback retained, reload/offline safety, withdrawal, no replay and no base rollback");h.succeed();
        }finally{cleanup.run();}
    }
    private RuleCloseGameTests(){}
}
