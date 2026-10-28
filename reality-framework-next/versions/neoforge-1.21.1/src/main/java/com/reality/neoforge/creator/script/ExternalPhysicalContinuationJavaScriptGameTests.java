package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.effect.ExternalPotionFlowGameTests;
import com.reality.neoforge.creator.effect.ExternalPotionGameTests;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** A bounded phase check: real shared-source hits, and live cloud continuations. */
@GameTestHolder("reality_js_continuation_qa") @PrefixGameTestTemplate(false)
public final class ExternalPhysicalContinuationJavaScriptGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;
    private static final List<Entity> entities=new ArrayList<>();
    private static Runnable extra=()->{};
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    @AfterBatch(batch="js_continuation") public static void cleanup(net.minecraft.server.level.ServerLevel level){entities.forEach(Entity::discard);entities.clear();extra.run();extra=()->{};if(active!=null)active.close();active=null;}
    private static JsonObject board(JsonObject doc){return ExternalPotionFlowGameTests.board(doc);}
    private static JsonObject doc(String automatic){
        var d=ExternalPhysicalJavaScriptGameTests.document("world.add('physical:world', -1); self.add('physical:charge', -1); target.add('physical:score', -1);");
        var b=board(d);var trigger=b.getAsJsonArray("nodes").get(1).getAsJsonObject();trigger.addProperty("type","trigger");trigger.remove("ability");trigger.remove("params");trigger.remove("parentId");trigger.addProperty("event","potion_pulse");trigger.addProperty("eventMode","all");trigger.add("events",JsonParser.parseString("[\"potion_pulse\",\""+automatic+"\"]"));trigger.addProperty("ticks",10);
        if(automatic.equals("change")){trigger.addProperty("watchMode","selected");trigger.add("watches",JsonParser.parseString("[{\"source\":\"world\",\"ref\":\"physical:world\"}]"));}
        b.getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"brew\",\"type\":\"function\",\"ability\":\"potion\",\"parentId\":\"root\",\"params\":{\"delivery\":\"lingering\",\"radius\":4,\"duration\":20000,\"pulseTicks\":10000}}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"brew\",\"port\":\"next\",\"mount\":true}"));
        b.getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("permissions").add("target",JsonParser.parseString("{\"read\":[\"physical:score\"],\"write\":[\"physical:score\"]}"));return d;
    }
    @GameTest(template="empty",batch="js_continuation",timeoutTicks=200000)
    public static void cloud_clock_and_change_code_retain_two_real_targets_and_causality(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;f.a.setGameMode(GameType.SURVIVAL);
        var c=new ExternalEditorGameTests.Actor(h.getLevel());var stranger=new ExternalEditorGameTests.Actor(h.getLevel());entities.add(c);entities.add(stranger);
        var leave=ExternalEditorGameTests.onlineForTest(f.a.getServer(),c,stranger);extra=leave;
        for(var p:List.of(c,stranger)){f.mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());h.getLevel().addNewPlayer(p);}
        h.getLevel().addNewPlayer(f.b);var score=VariableId.parse("physical:score");var center=h.absoluteVec(new Vec3(1,2,1));
        Runnable position=()->{f.a.setPos(center.add(10,0,0));f.b.setPos(center);c.setPos(center.add(1,0,0));stranger.setPos(center.add(12,0,0));};
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,doc("tick"),"physical-code",true,()->true),()->{
            f.reset();position.run();f.mod.getHolderBridge().ofPlayer(c).set(score,10);f.mod.getHolderBridge().ofPlayer(stranger).set(score,10);
            var cloud=throwCloud(f,center);check(f.pending()==0&&f.world()==20,"actual first pulse only opens two target lanes");
            stranger.setPos(center.add(2,0,0));c.setPos(center.add(8,0,0));
            // The saved source carries target progress; a service reload must not invent another hit.
            CreatorWorkbenchService.start(f.a.getServer(),f.data);
            f.until(()->f.world()==18&&f.pending()==0,()->{
                check(f.score(f.a)==12&&f.score(f.b)==9&&f.mod.getHolderBridge().ofPlayer(c).get(score)==9&&f.mod.getHolderBridge().ofPlayer(stranger).get(score)==10,"clock settles both original targets, no new visitor");
                check(f.mod.getHolderBridge().ofItemStack(BlueprintPotionRuntime.payloadStack(cloud)).get(VariableId.parse("physical:charge"))==3,"shared source paid twice without stale-snapshot loss");cloud.discard();
                f.await(ExternalContentDelivery.publishAsync(f.a,doc("change"),"physical-code",true,()->true),()->{
                    f.reset();position.run();f.mod.getHolderBridge().ofPlayer(c).set(score,10);
                    var changed=throwCloud(f,center);f.mod.getHolderBridge().ofLevel(h.getLevel()).set(VariableId.parse("physical:world"),30);
                    f.until(()->f.world()==28&&f.pending()==0,()->{
                        check(f.score(f.a)==12&&f.score(f.b)==9&&f.mod.getHolderBridge().ofPlayer(c).get(score)==9,"change keeps both targets in the original causal chain");
                        f.later(8,()->{check(f.world()==28&&f.pending()==0,"code changing its watched world value does not loop");changed.discard();RealityMod.LOGGER.info("JS_POTION_CONTINUATION_PASS actual cloud, two saved hit targets, clock/change code, per-target shared values, no stranger hit, reload and no causal loop");cleanup(h.getLevel());h.succeed();});
                    });
                });
            });
        }));
    }
    private static AreaEffectCloud throwCloud(ExternalPhysicalJavaScriptGameTests.Fixture f,Vec3 center)throws Exception{
        ExternalPotionGameTests.hit(ExternalPotionGameTests.throwPotion(f.h.getLevel(),f.a),center);
        for(var e:f.h.getLevel().getAllEntities())if(e instanceof AreaEffectCloud c&&!c.isRemoved()&&!entities.contains(c)&&!BlueprintPotionRuntime.payloadStack(c).isEmpty()){entities.add(c);return c;}
        throw new GameTestAssertException("actual cloud missing");
    }
    @GameTest(template="empty",batch="js_multi_hit",timeoutTicks=200000)
    public static void one_recorded_attack_settles_multiple_native_damage_targets_in_order(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        var d=ExternalPhysicalJavaScriptGameTests.document("world.add('physical:world', 1); self.add('physical:charge', -1); target.add('physical:enemy', -1);");
        var studio=d.getAsJsonObject("privateContent").getAsJsonObject("studio");studio.getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"physical:enemy\",\"domain\":\"entity\",\"initial\":10}"));
        var b=board(d);var t=b.getAsJsonArray("nodes").get(1).getAsJsonObject();t.addProperty("type","trigger");t.addProperty("event","attack");t.remove("ability");t.remove("params");t.remove("parentId");b.getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");b.getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("permissions").add("target",JsonParser.parseString("{\"read\":[\"physical:enemy\"],\"write\":[\"physical:enemy\"]}"));
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,d,"physical-code",true,()->true),()->{
            f.reset();var targets=new ArrayList<Zombie>();var enemy=VariableId.parse("physical:enemy");
            for(int i=0;i<2;i++){var z=new Zombie(h.getLevel());z.setNoAi(true);z.setPos(f.a.getX()+i+2,f.a.getY(),f.a.getZ());h.getLevel().addFreshEntity(z);entities.add(z);targets.add(z);f.mod.getHolderBridge().ofEntity(z).set(enemy,10);}
            BlueprintEventTransaction.nativeAction(()->{for(var z:targets)check(z.hurt(h.getLevel().damageSources().playerAttack(f.a),1),"actual damage accepted");});
            f.until(()->f.pending()==0,()->{
                check(f.world()==22&&f.self()==3&&f.score(f.a)==12,"each accepted hit commits shared self/world once");for(var z:targets)check(f.mod.getHolderBridge().ofEntity(z).get(enemy)==9,"both targets receive independent code");
                RealityMod.LOGGER.info("JS_MULTI_HIT_PASS one native action, two actual damage targets, sequential shared values and no stale target loss");cleanup(h.getLevel());h.succeed();
            });
        }));
    }
    @AfterBatch(batch="js_multi_hit") public static void cleanupHits(net.minecraft.server.level.ServerLevel level){cleanup(level);}
    private ExternalPhysicalContinuationJavaScriptGameTests(){}
}
