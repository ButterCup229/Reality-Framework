package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalContentDelivery;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.neoforge.gametest.*;

/** Actual damage supplies one physical target; rendering/nearby entities supply none. */
@GameTestHolder("reality_js_target_qa") @PrefixGameTestTemplate(false)
public final class ExternalTargetJavaScriptGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;private static Zombie target;
    @AfterBatch(batch="js_target") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(target!=null)target.discard();target=null;if(active!=null)active.close();active=null;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject document(){
        var d=ExternalPhysicalJavaScriptGameTests.document("actor.add('physical:score', 2); world.add('physical:world', 3); self.add('physical:charge', -1); target.add('physical:enemy', -2); target.status('minecraft:glowing', 1, 80);");
        var studio=d.getAsJsonObject("privateContent").getAsJsonObject("studio");studio.getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"physical:enemy\",\"domain\":\"entity\",\"initial\":10}"));
        var b=studio.getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var t=b.getAsJsonArray("nodes").get(1).getAsJsonObject();t.addProperty("type","trigger");t.addProperty("event","attack");t.remove("ability");t.remove("parentId");t.remove("params");b.getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");
        b.getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("permissions").add("target",JsonParser.parseString("{\"read\":[\"physical:enemy\"],\"write\":[\"physical:enemy\"],\"nativeStatuses\":[\"minecraft:glowing\"]}"));return d;
    }
    @GameTest(template="empty",batch="js_target",timeoutTicks=200000)
    public static void real_damage_target_is_not_the_actor_and_removal_cancels_pending_outputs(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,document(),"physical-code",true,()->true),()->{
            f.reset();target=new Zombie(h.getLevel());target.setNoAi(true);target.setInvulnerable(false);target.setPos(f.a.getX()+2,f.a.getY(),f.a.getZ());h.getLevel().addFreshEntity(target);
            var enemy=VariableId.parse("physical:enemy");var holder=f.mod.getHolderBridge().ofEntity(target);holder.set(enemy,10);
            check(target.hurt(h.getLevel().damageSources().playerAttack(f.a),1)&&f.pending()>0,"real native damage dispatches target code");
            f.until(()->f.pending()==0,()->{
                check(f.score(f.a)==13&&f.score(f.b)==10&&f.world()==23&&f.self()==4&&holder.get(enemy)==8&&target.hasEffect(MobEffects.GLOWING),"actor/world/self and actual entity target settle atomically");
                f.reset();target.invulnerableTime=0;target.removeEffect(MobEffects.GLOWING);
                check(target.hurt(h.getLevel().damageSources().playerAttack(f.a),1)&&f.pending()>0,"second real hit accepted");target.discard();
                f.until(()->f.pending()==0,()->{
                    check(f.score(f.a)==10&&f.world()==20&&f.self()==4&&holder.get(enemy)==8,"removed immediate target cancels old batch; no nearby replacement or half-output");
                    RealityMod.LOGGER.info("JS_TARGET_PASS native damage, independent actor and actual entity target, native status captured server-side, removed-target rejection");cleanup(h.getLevel());h.succeed();
                });
            });
        }));
    }
    private ExternalTargetJavaScriptGameTests(){}
}
