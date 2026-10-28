package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.effect.ExternalPotionGameTests;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintPotionRuntime;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** No desktop client or real player save; only actual throw/impact/cloud entry points. */
@GameTestHolder("reality_js_thrown_qa") @PrefixGameTestTemplate(false)
public final class ExternalThrownJavaScriptGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;
    private static Runnable extra=()->{};
    private static final List<AreaEffectCloud> clouds=new ArrayList<>();
    private static final VariableId SCORE=VariableId.parse("physical:score"),SELF=VariableId.parse("physical:charge");
    @AfterBatch(batch="js_thrown") public static void cleanup(net.minecraft.server.level.ServerLevel level){clouds.forEach(AreaEffectCloud::discard);clouds.clear();extra.run();extra=()->{};if(active!=null)active.close();active=null;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject document(String delivery,boolean fail){
        var d=ExternalPhysicalJavaScriptGameTests.document(fail?"target.add('physical:score', -2); throw Error('thrown failure');":"target.add('physical:score', -2); actor.add('physical:score', 2); world.add('physical:world', -3); self.add('physical:charge', -1);");
        var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        var use=b.getAsJsonArray("nodes").get(1).getAsJsonObject();use.addProperty("ability","potion");var params=JsonParser.parseString("{\"radius\":4,\"duration\":20000,\"pulseTicks\":10000}").getAsJsonObject();params.addProperty("delivery",delivery);use.add("params",params);
        b.getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("permissions").add("target",JsonParser.parseString("{\"read\":[\"physical:score\"],\"write\":[\"physical:score\"]}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"target-out\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"target\",\"ref\":\"physical:score\",\"value\":-1}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"use\",\"to\":\"target-out\",\"port\":\"next\"}"));return d;
    }
    private static AreaEffectCloud cloud(ExternalPhysicalJavaScriptGameTests.Fixture f,Vec3 center)throws Exception{
        ExternalPotionGameTests.hit(ExternalPotionGameTests.throwPotion(f.h.getLevel(),f.a),center);
        for(var entity:f.h.getLevel().getAllEntities())if(entity instanceof AreaEffectCloud cloud&&!clouds.contains(cloud)&&!BlueprintPotionRuntime.payloadStack(cloud).isEmpty()){clouds.add(cloud);return cloud;}
        throw new GameTestAssertException("actual lingering cloud missing");
    }
    private static void pulse(AreaEffectCloud cloud){cloud.tickCount=10000;BlueprintPotionRuntime.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(cloud));}
    @GameTest(template="empty",batch="js_thrown_plain",timeoutTicks=100)
    public static void ordinary_potion_preserves_the_existing_three_target_contract(GameTestHelper h)throws Exception{
        ExternalPotionGameTests.splash_three_players_keeps_actor_target_and_self_distinct(h);
    }
    @AfterBatch(batch="js_thrown_delay") public static void cleanupDelay(net.minecraft.server.level.ServerLevel level){cleanup(level);}
    @GameTest(template="empty",batch="js_thrown_delay",timeoutTicks=200000)
    public static void same_source_delayed_recipients_wait_for_each_other_instead_of_losing_world_outputs(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;f.a.setGameMode(GameType.SURVIVAL);
        var center=h.absoluteVec(new Vec3(1,2,1));f.a.setPos(center);f.b.setPos(center.add(1,0,0));h.getLevel().addNewPlayer(f.a);h.getLevel().addNewPlayer(f.b);
        var doc=document("splash",false);var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"wait\",\"type\":\"trigger\",\"event\":\"potion_hit\",\"mounts\":{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}}"));
        for(var raw:board.getAsJsonArray("edges"))if(raw.getAsJsonObject().get("from").getAsString().equals("use"))raw.getAsJsonObject().addProperty("from","wait");
        board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"use\",\"to\":\"wait\",\"port\":\"next\"}"));
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,doc,"physical-code",true,()->true),()->{
            f.reset();ExternalPotionGameTests.hit(ExternalPotionGameTests.throwPotion(h.getLevel(),f.a),center);
            check(f.pending()==0&&f.world()==20,"explicit hit delays only accept tasks, no early code");
            f.until(()->f.world()==14&&f.pending()==0,()->{
                check(f.score(f.a)==13&&f.score(f.b)==7,"both delayed actual targets execute with per-hit world/actor, consumed self skipped");
                RealityMod.LOGGER.info("JS_THROWN_DELAY_PASS same-source recipient waits serialize, both world outputs retained, actor/target alias and consumed self preserved");cleanup(h.getLevel());h.succeed();
            });
        }));
    }
    @GameTest(template="empty",batch="js_thrown",timeoutTicks=200000)
    public static void thrown_code_settles_each_real_hit_without_shared_snapshot_conflicts(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;f.a.setGameMode(GameType.SURVIVAL);
        var c=new ExternalEditorGameTests.Actor(h.getLevel());var d=new ExternalEditorGameTests.Actor(h.getLevel());var offline=ExternalEditorGameTests.onlineForTest(f.a.getServer(),c,d);extra=()->{c.discard();d.discard();offline.run();};
        for(var p:List.of(c,d))f.mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
        var center=h.absoluteVec(new Vec3(1,2,1));f.a.setPos(center.add(10,0,0));int index=0;
        for(var p:List.of(f.b,c,d)){p.setPos(center.add(++index*0.5,0,0));h.getLevel().addNewPlayer(p);}
        Runnable reset=()->{f.reset();for(var p:List.of(c,d))f.mod.getHolderBridge().ofPlayer(p).set(SCORE,10);};
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,document("splash",false),"physical-code",true,()->true),()->{
            reset.run();var projectile=ExternalPotionGameTests.throwPotion(h.getLevel(),f.a);var original=BlueprintPotionRuntime.payloadStack(projectile);ExternalPotionGameTests.hit(projectile,center);
            check(projectile.isRemoved()&&f.a.getMainHandItem().isEmpty()&&f.pending()>0,"native impact consumes projectile but retains only its accepted batch");
            f.until(()->f.pending()==0,()->{
                check(f.score(f.a)==19&&f.world()==11&&f.mod.getHolderBridge().ofItemStack(original).get(SELF)==2,"three hits aggregate shared actor/world/self; actor="+f.score(f.a)+" world="+f.world());
                for(var target:List.of(f.b,c,d))check(f.mod.getHolderBridge().ofPlayer(target).get(SCORE)==7,"each actually hit target receives its independent ordinary+code outputs");
                f.await(ExternalContentDelivery.publishAsync(f.a,document("lingering",false),"physical-code",true,()->true),()->{
                    reset.run();var cloud=cloud(f,center);var payload=BlueprintPotionRuntime.payloadStack(cloud);pulse(cloud);pulse(cloud);
                    f.until(()->f.pending()==0,()->{
                        check(f.score(f.a)==19&&f.world()==11,"busy cloud skips rather than stacking new pulses");
                        f.b.setPos(center.add(10,0,0));cloud.tickCount=9999;pulse(cloud);
                        f.until(()->f.pending()==0,()->{
                            check(f.score(f.a)==25&&f.world()==5&&f.mod.getHolderBridge().ofItemStack(payload).get(SELF)==0,"next actual pulse includes only current two targets");
                            var saved=cloud.saveWithoutId(new net.minecraft.nbt.CompoundTag());cloud.remove(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK);
                            var reloaded=new AreaEffectCloud(net.minecraft.world.entity.EntityType.AREA_EFFECT_CLOUD,h.getLevel());reloaded.load(saved);clouds.add(reloaded);pulse(reloaded);
                            check(f.pending()==0&&f.world()==5,"reloaded pulse token does not replay accepted outputs");reloaded.discard();
                            f.await(ExternalContentDelivery.publishAsync(f.a,document("splash",true),"physical-code",true,()->true),()->{
                                reset.run();ExternalPotionGameTests.hit(ExternalPotionGameTests.throwPotion(h.getLevel(),f.a),center);
                                f.until(()->f.pending()==0,()->{
                                    check(f.score(f.a)==10&&f.world()==20&&f.mod.getHolderBridge().ofPlayer(c).get(SCORE)==10&&f.mod.getHolderBridge().ofPlayer(d).get(SCORE)==10,"first target failure cancels ordinary half and remaining hits");
                                    RealityMod.LOGGER.info("JS_THROWN_PASS three real targets, per-hit shared world/self, accepted removed projectile, busy pulse bounded, later area rescan, native NBT no replay, failure no half-hit");cleanup(h.getLevel());h.succeed();
                                });
                            });
                        });
                    });
                });
            });
        }));
    }
    private ExternalThrownJavaScriptGameTests(){}
}
