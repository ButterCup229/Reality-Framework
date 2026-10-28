package com.reality.neoforge.creator.effect;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasEventSubjects;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.event.*;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.holder.NativeStatusEffects;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ExternalNativeStatusGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    static CanvasEventProgram.Effect status(String id,int level,int ticks,boolean enabled,StudioDataInput.Role role){return new CanvasEventProgram.Effect("status",VariableDomain.PLAYER,null,0,0,null,null,role,null,new CanvasEventProgram.NativeStatus(id,ticks,level,enabled));}
    static List<CanvasEffectEngine.Write> plan(LivingEntity entity,CanvasEventProgram.Effect... effects){
        var holder=RealityMod.getInstance().getHolderBridge().ofEntity(entity);var event=EventContext.builder(EventType.ON_POTION_HIT,"native-status-test").withTarget(holder).build();
        return new CanvasEffectEngine().planEffectsForSubjects(List.of(effects),CanvasEventSubjects.holders(event,Map.of()),id->{throw new IllegalStateException("native effect queried a variable");});
    }
    static JsonObject document(boolean clear){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"native-status","name":"原生状态测试","values":{},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
        {"id":"use","type":"function","ability":"use_air","parentId":"root","params":{}},
        {"id":"weak","type":"effect","effect":"status","target":"actor","value":1,"text":"minecraft:strength","duration":100,"enabled":true},
        {"id":"strong","type":"effect","effect":"status","target":"actor","value":3,"text":"minecraft:strength","duration":20,"enabled":true}],
        "edges":[{"from":"root","to":"use","port":"next","mount":true},{"from":"use","to":"weak","port":"next"},{"from":"use","to":"strong","port":"next"}]}]}}}}
        """.replace("\"enabled\":true","\"enabled\":"+!clear)).getAsJsonObject();}
    public static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    static JsonObject sustainedDocument(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"sustainqa:san","domain":"player","initial":50}],"canvas":{"boards":[{"id":"sustain-qa","name":"持续状态测试","scope":"all","nodes":[
        {"id":"root","type":"object","kind":"player","props":{}},{"id":"trigger","type":"trigger","event":"sustain"},
        {"id":"check","type":"check","mode":"all","priority":1,"conditions":[{"source":"actor","ref":"sustainqa:san","op":"<","right":"number","value":20}]},
        {"id":"status","type":"effect","effect":"status","target":"actor","value":2,"text":"minecraft:strength","duration":20,"enabled":true}],
        "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"check","port":"next"},{"from":"check","to":"status","port":"yes"}]}]}}}}
        """).getAsJsonObject();}
    @GameTest(template="empty",batch="external_sustained_status",timeoutTicks=100)
    public static void sustained_conditions_stop_renewing_without_clearing(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);
        var unregister=ExternalEditorGameTests.onlineForTest(server,a,b);var isolated=data.resolve("sustain-"+UUID.randomUUID());ExternalRuleService.start(server,isolated);
        Runnable cleanup=()->{a.discard();b.discard();unregister.run();ExternalRuleService.start(server,data);};
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());var id=com.reality.core.id.VariableId.parse("sustainqa:san");var doc=sustainedDocument();var rule=ExternalRuleService.publish(a,doc,"sustain-qa").get("id").getAsString();var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);ah.set(id,10);bh.set(id,50);
            // FakePlayer does not advance normal effects itself; drive the real native method per server tick.
            h.onEachTick(()->{a.stepNativeEffects();b.stepNativeEffects();});
            h.runAfterDelay(4,()->{check(a.hasEffect(MobEffects.DAMAGE_BOOST)&&!b.hasEffect(MobEffects.DAMAGE_BOOST),"sustained selection is isolated by player");});
            h.runAfterDelay(26,()->{check(a.hasEffect(MobEffects.DAMAGE_BOOST),"sustained renewal outlives initial 20 ticks");ah.set(id,50);});
            h.runAfterDelay(28,()->check(a.hasEffect(MobEffects.DAMAGE_BOOST),"condition failure does not immediately clear remaining native duration"));
            h.runAfterDelay(48,()->{check(!a.hasEffect(MobEffects.DAMAGE_BOOST),"status expires normally after renewal stops");ah.set(id,10);});
            h.runAfterDelay(52,()->{check(a.hasEffect(MobEffects.DAMAGE_BOOST),"regained condition starts again");try{ExternalRuleService.setEnabled("external:"+rule,false);}catch(Exception e){throw new GameTestAssertException(e.toString());}});
            h.runAfterDelay(54,()->check(!a.hasEffect(MobEffects.DAMAGE_BOOST),"explicit disabling revokes this source immediately, unlike condition failure"));
            h.runAfterDelay(76,()->{try{check(!a.hasEffect(MobEffects.DAMAGE_BOOST),"disabled rule never renews");RealityMod.LOGGER.info("EXTERNAL_SUSTAINED_STATUS_PASS real server schedule, personal isolation, continued renewal, no premature clear, actual native expiry, regain and disable");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }

    @GameTest(template="empty",batch="external_native_status_engine",timeoutTicks=100)
    public static void native_merge_clear_hidden_nbt_expiry_and_rollback(GameTestHelper h){
        var pig=h.spawn(EntityType.PIG,new net.minecraft.core.BlockPos(1,2,1));pig.setNoAi(true);var engine=new CanvasEffectEngine();var target=StudioDataInput.Role.TARGET;
        pig.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST,100,0));pig.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,100,0));
        var writes=plan(pig,status("minecraft:strength",3,20,true,target));engine.apply(writes);
        check(pig.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier()==2,"higher one-based level wins through real native merge");
        var saved=(net.minecraft.nbt.CompoundTag)pig.getEffect(MobEffects.DAMAGE_BOOST).save();check(saved.contains("hidden_effect"),"weaker longer effect is preserved in native hidden chain");
        var shortLow=plan(pig,status("minecraft:strength",1,5,true,target));engine.apply(shortLow);check(pig.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier()==2,"lower short effect never replaces stronger");
        var clear=plan(pig,status("minecraft:strength",1,1,false,target));engine.apply(clear);check(!pig.hasEffect(MobEffects.DAMAGE_BOOST)&&pig.hasEffect(MobEffects.MOVEMENT_SPEED),"clear removes whole selected type, not unrelated effects");
        engine.restore(clear);check(saved.equals(pig.getEffect(MobEffects.DAMAGE_BOOST).save()),"same-tick recovery preserves exact hidden NBT chain");
        var tag=new net.minecraft.nbt.CompoundTag();check(pig.save(tag),"native entity save");var copy=(LivingEntity)EntityType.loadEntityRecursive(tag,h.getLevel(),e->e);check(copy!=null&&saved.equals(copy.getEffect(MobEffects.DAMAGE_BOOST).save()),"native save/load preserves active and hidden effects");copy.discard();
        var veto=(java.util.function.Consumer<net.neoforged.neoforge.event.entity.living.MobEffectEvent.Remove>)(e->{if(e.getEntity()==pig)e.setCanceled(true);});
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(veto);
        try{engine.apply(plan(pig,status("minecraft:strength",1,1,false,target)));check(pig.hasEffect(MobEffects.DAMAGE_BOOST),"native removal veto is respected");}finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(veto);}
        var zombie=EntityType.ZOMBIE.create(h.getLevel());engine.apply(plan(zombie,status("minecraft:poison",1,20,true,target)));check(!zombie.hasEffect(MobEffects.POISON),"native undead immunity is preserved");zombie.discard();
        // Pigs have only 10 max health: begin below max so healing is observable.
        pig.setHealth(4);engine.apply(plan(pig,status("minecraft:instant_health",1,1,true,target)));
        h.runAfterDelay(3,()->check(pig.getHealth()==8&&!pig.hasEffect(MobEffects.HEAL),"instant effect executes once on native tick: health="+pig.getHealth()+", effect="+pig.getEffect(MobEffects.HEAL)));
        h.runAfterDelay(10,()->check(pig.getHealth()==8,"instant effect does not keep healing for an authored duration"));
        h.runAfterDelay(22,()->{check(pig.hasEffect(MobEffects.DAMAGE_BOOST)&&pig.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier()==0,"actual native ticks restore the still-running weaker effect");engine.apply(plan(pig,status("minecraft:strength",1,1,false,target)));});
        h.runAfterDelay(30,()->{try{check(!pig.hasEffect(MobEffects.DAMAGE_BOOST),"cleared hidden effect never returns");RealityMod.LOGGER.info("EXTERNAL_NATIVE_STATUS_ENGINE_PASS native merge, hidden NBT, full type clear, veto/immunity, rollback and real expiry");h.succeed();}finally{pig.discard();}});
    }

    @GameTest(template="empty",batch="external_native_status_use",timeoutTicks=60)
    public static void actual_use_publish_validation_and_native_clear(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var a=new ExternalEditorGameTests.Actor(level);a.admin=true;
        var cleanup=ExternalEditorGameTests.onlineForTest(server,a);CreatorWorkbenchService.start(server,data.resolve("native-status-"+UUID.randomUUID()));mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
        Runnable finish=()->{a.discard();cleanup.run();CreatorWorkbenchService.start(server,data);};
        try{
            var doc=document(false);ExternalContentDelivery.give(a,doc,"native-status");a.getMainHandItem().use(level,a,InteractionHand.MAIN_HAND);
            check(a.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier()==2,"external published item native use applies strength III without variable binding");
            a.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST,200,0));a.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,100,0));
            // Two uses must be different real ticks; same-stack/same-tick packets are intentionally deduplicated.
            h.runAfterDelay(2,()->{try{
            ExternalContentDelivery.give(a,document(true),"native-status");a.getMainHandItem().use(level,a,InteractionHand.MAIN_HAND);check(!a.hasEffect(MobEffects.DAMAGE_BOOST)&&a.hasEffect(MobEffects.MOVEMENT_SPEED),"another card clears all strength sources only");
            var before=a.getMainHandItem();board(doc).getAsJsonArray("nodes").get(2).getAsJsonObject().addProperty("text","missing:effect");boolean rejected=false;try{ExternalContentDelivery.give(a,doc,"native-status");}catch(IllegalArgumentException expected){rejected=true;}check(rejected&&a.getMainHandItem()==before,"unknown registry ID rejected before give");
            rejected=false;try{NativeStatusEffects.validate(new CanvasEventProgram.NativeStatus("minecraft:instant_health",20,1,true));}catch(IllegalArgumentException expected){rejected=true;}check(rejected,"instant effect never silently repeats for requested long duration");NativeStatusEffects.validate(new CanvasEventProgram.NativeStatus("minecraft:instant_health",1,1,true));
            RealityMod.LOGGER.info("EXTERNAL_NATIVE_STATUS_USE_PASS publish, real use, registry validation and clear all matching sources");h.succeed();
            }finally{finish.run();}});
        }catch(Throwable error){finish.run();throw error;}
    }

    @GameTest(template="empty",batch="external_native_status_potion",timeoutTicks=60)
    public static void real_splash_targets_a_living_entity_not_thrower(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var cleanup=ExternalEditorGameTests.onlineForTest(server,a);CreatorWorkbenchService.start(server,data.resolve("native-splash-"+UUID.randomUUID()));mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());var pig=h.spawn(EntityType.PIG,new net.minecraft.core.BlockPos(1,2,1));pig.setNoAi(true);
        try{
            var doc=document(false);var nodes=board(doc).getAsJsonArray("nodes");nodes.get(1).getAsJsonObject().addProperty("ability","potion");nodes.get(1).getAsJsonObject().add("params",JsonParser.parseString("{\"delivery\":\"splash\",\"radius\":4,\"duration\":30,\"pulseTicks\":5}"));for(int i=2;i<4;i++)nodes.get(i).getAsJsonObject().addProperty("target","target");
            ExternalContentDelivery.give(a,doc,"native-status");a.setPos(pig.position().add(10,0,0));var before=new HashSet<UUID>();for(var e:level.getAllEntities())if(e instanceof ThrownPotion)before.add(e.getUUID());a.getMainHandItem().use(level,a,InteractionHand.MAIN_HAND);
            ThrownPotion projectile=null;for(var e:level.getAllEntities())if(e instanceof ThrownPotion p&&!before.contains(p.getUUID()))projectile=p;check(projectile!=null,"actual use creates native projectile");
            var pos=pig.position();projectile.setPos(pos);var onHit=ThrownPotion.class.getDeclaredMethod("onHit",HitResult.class);onHit.setAccessible(true);onHit.invoke(projectile,new BlockHitResult(pos,net.minecraft.core.Direction.UP,net.minecraft.core.BlockPos.containing(pos),false));
            check(pig.hasEffect(MobEffects.DAMAGE_BOOST)&&pig.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier()==2&&!a.hasEffect(MobEffects.DAMAGE_BOOST),"native splash target role accepts pig without borrowing player or variable domain");
            RealityMod.LOGGER.info("EXTERNAL_NATIVE_STATUS_POTION_PASS actual throw, native impact, creature target and actor isolation");h.succeed();
        }finally{pig.discard();a.discard();cleanup.run();CreatorWorkbenchService.start(server,data);}
    }
}
