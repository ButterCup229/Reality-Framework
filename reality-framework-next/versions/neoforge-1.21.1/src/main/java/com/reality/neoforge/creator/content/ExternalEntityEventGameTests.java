package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.creator.trigger.ExternalChangeGameTests;
import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.bus.api.EventPriority;
import java.util.*;

@GameTestHolder("reality") @PrefixGameTestTemplate(false)
public final class ExternalEntityEventGameTests{
    private static final VariableId OWN=VariableId.parse("entityevent:own"),PLAYER=VariableId.parse("entityevent:player"),WORLD=VariableId.parse("entityevent:world");
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    public static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"entityevent:own","domain":"entity","initial":0},{"id":"entityevent:player","domain":"player","initial":0},{"id":"entityevent:world","domain":"world","initial":0}],"canvas":{"boards":[{"id":"entity-events","name":"生物事件接入","values":{"entityevent:own":0},"nodes":[{"id":"root","type":"object","kind":"entity","props":{"appearance":"minecraft:pig"}}],"edges":[]}]}}}}
        """).getAsJsonObject();}
    public static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    public static void edge(JsonObject b,String from,String to){var e=new JsonObject();e.addProperty("from",from);e.addProperty("to",to);e.addProperty("port","next");b.getAsJsonArray("edges").add(e);}
    public static void event(JsonObject doc,String id,String event,String players,String target,String variable,int amount){
        var b=board(doc);var n=new JsonObject();n.addProperty("id",id);n.addProperty("type","trigger");n.addProperty("event",event);n.add("players",JsonParser.parseString(players));b.getAsJsonArray("nodes").add(n);edge(b,"root",id);output(doc,id,id+"-out",target,variable,amount);
    }
    public static void output(JsonObject doc,String from,String id,String target,String variable,int amount){
        var b=board(doc);var n=new JsonObject();n.addProperty("id",id);n.addProperty("type","effect");n.addProperty("effect","add");n.addProperty("target",target);n.addProperty("ref",variable);n.addProperty("value",amount);b.getAsJsonArray("nodes").add(n);edge(b,from,id);
    }
    public static JsonObject node(JsonObject doc,String id){return board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals(id)).findFirst().orElseThrow();}
    private static final String RANGE="{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":5}}";
    private static final class Fixture implements AutoCloseable{
        final net.minecraft.server.level.ServerLevel level;final RealityMod mod=RealityMod.getInstance();final java.nio.file.Path data,workspace;
        final ExternalEditorGameTests.Actor a,b,c;final Runnable offline;final Pig pig;
        Fixture(GameTestHelper h,JsonObject doc)throws Exception{
            level=h.getLevel();data=mod.getPathProvider().resolveWorldPaths(level.getServer()).dataDir();a=new ExternalEditorGameTests.Actor(level);a.admin=true;b=new ExternalEditorGameTests.Actor(level);b.damageable=true;c=new ExternalEditorGameTests.Actor(level);
            offline=ExternalEditorGameTests.onlineForTest(level.getServer(),a,b,c);workspace=data.resolve("entity-events-"+UUID.randomUUID());CreatorWorkbenchService.start(level.getServer(),workspace);
            for(var p:List.of(a,b,c))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            ExternalContentDelivery.give(a,doc,"entity-events");var d=ExternalContentCompiler.compile(doc,"entity-events").entity();pig=new Pig(EntityType.PIG,level);pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,d.id());pig.moveTo(h.absolutePos(new BlockPos(1,2,1)).getCenter());pig.setNoAi(true);pig.setNoGravity(true);level.addFreshEntity(pig);
            a.setPos(pig.getX()+1,pig.getY(),pig.getZ());b.setPos(pig.getX()+2,pig.getY(),pig.getZ());c.setPos(pig.getX()+12,pig.getY(),pig.getZ());
            for(var p:List.of(a,b,c))mod.getHolderBridge().ofPlayer(p).set(PLAYER,0);mod.getHolderBridge().ofLevel(level).set(WORLD,0);
            var field=net.minecraft.server.level.ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");field.setAccessible(true);field.setInt(b,0);
        }
        double own(){return mod.getHolderBridge().ofEntity(pig).get(OWN);}double player(net.minecraft.server.level.ServerPlayer p){return mod.getHolderBridge().ofPlayer(p).get(PLAYER);}double world(){return mod.getHolderBridge().ofLevel(level).get(WORLD);}
        @FunctionalInterface interface Step{void run()throws Exception;}
        void later(GameTestHelper h,int ticks,Step action){h.runAfterDelay(ticks,()->{try{action.run();}catch(Exception error){close();throw new RuntimeException(error);}catch(Error error){close();throw error;}});}
        public void close(){pig.discard();offline.run();a.discard();b.discard();c.discard();CreatorWorkbenchService.start(level.getServer(),data);}
    }
    @GameTest(template="empty",batch="external_entity_actions",timeoutTicks=80)
    public static void actual_interaction_damage_death_and_final_cancellation(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"use","interact","{\"mode\":\"user\"}","target",PLAYER.toString(),1);output(doc,"use","use-self","self",OWN.toString(),1);
        event(doc,"hurt","hurt","{\"mode\":\"user\"}","actor",PLAYER.toString(),10);output(doc,"hurt","hurt-self","self",OWN.toString(),10);
        event(doc,"hit","attack","{\"mode\":\"target\"}","target",PLAYER.toString(),100);output(doc,"hit","hit-self","self",OWN.toString(),100);
        event(doc,"death","die","{\"mode\":\"none\"}","world",WORLD.toString(),1000);output(doc,"death","death-self","self",OWN.toString(),1000);
        try(var f=new Fixture(h,doc)){
            boolean[] cancel={true};
            java.util.function.Consumer<net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract> interaction=e->{if(e.getTarget()==f.pig&&cancel[0])e.setCanceled(true);};
            java.util.function.Consumer<net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent> damage=e->{if(e.getEntity()==f.pig&&cancel[0])e.setCanceled(true);};
            java.util.function.Consumer<net.neoforged.neoforge.event.entity.living.LivingDeathEvent> death=e->{if(e.getEntity()==f.pig&&cancel[0])e.setCanceled(true);};
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,interaction);NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,damage);NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,death);
            try{
                var before=f.pig.getPersistentData().copy();for(int i=0;i<10_000;i++)BlueprintEntityRuntime.view(f.pig,f.a);check(before.equals(f.pig.getPersistentData())&&f.own()==0,"10000 rendering reads never run events");
                f.a.interactOn(f.pig,InteractionHand.MAIN_HAND);check(f.player(f.a)==0&&f.own()==0,"final late interaction cancellation suppresses output");
                check(!f.pig.hurt(f.level.damageSources().playerAttack(f.a),1)&&f.own()==0,"cancelled damage has no hurt output");
                cancel[0]=false;f.a.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);f.a.interactOn(f.pig,InteractionHand.MAIN_HAND);check(f.player(f.a)==1&&f.player(f.b)==0&&f.own()==1,"actual user only");
                check(f.pig.hurt(f.level.damageSources().playerAttack(f.a),1)&&f.player(f.a)==11&&f.own()==11,"committed hurt uses actual attacker");
                check(f.b.hurt(f.level.damageSources().mobAttack(f.pig),1)&&f.player(f.b)==100&&f.player(f.a)==11&&f.own()==111,"entity attack chooses actual hit player, not previous user");
                cancel[0]=true;f.pig.setHealth(0);f.pig.die(f.level.damageSources().generic());check(f.world()==0,"late death veto has no reward");
                cancel[0]=false;f.pig.die(f.level.damageSources().generic());f.pig.die(f.level.damageSources().generic());check(f.world()==1000&&f.own()==111,"one actual death, skip dead source output, no duplicate death reward");
                RealityMod.LOGGER.info("EXTERNAL_ENTITY_ACTIONS_PASS actual user, actual victim, final interaction/damage/death cancellation, pure reads and one death settlement");h.succeed();
            }finally{NeoForge.EVENT_BUS.unregister(interaction);NeoForge.EVENT_BUS.unregister(damage);NeoForge.EVENT_BUS.unregister(death);}
        }
    }
    @GameTest(template="empty",batch="external_entity_timer",timeoutTicks=100)
    public static void range_timers_persist_and_never_borrow_previous_actor(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"clock","tick",RANGE,"target",PLAYER.toString(),1);node(doc,"clock").addProperty("ticks",5);output(doc,"clock","self","self",OWN.toString(),1);output(doc,"clock","world","world",WORLD.toString(),1);
        var f=new Fixture(h,doc);
        try{
            BlueprintEntityEvents.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(f.pig));
            long captures=BlueprintEntityEvents.captures();var saved=f.pig.getPersistentData().copy();for(int i=0;i<10_000;i++)BlueprintEntityEvents.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(f.pig));
            check(captures==BlueprintEntityEvents.captures()&&saved.equals(f.pig.getPersistentData()),"10000 repeated idle polls capture no inputs and rewrite no NBT");
            h.runAfterDelay(12,()->{check(f.player(f.a)==2&&f.player(f.b)==2&&f.player(f.c)==0&&f.own()==4&&f.world()==4,"two real timer periods select A/B, not outside C, self/world per recipient");BlueprintEntityEvents.clear();});
            h.runAfterDelay(18,()->{try{check(f.player(f.a)==3&&f.player(f.b)==3&&f.own()==6&&f.world()==6,"runtime reload preserves physical entity clock rather than restarting interval");RealityMod.LOGGER.info("EXTERNAL_ENTITY_TIMER_PASS native ticks, all range players, per-recipient self/world, 10000 idle samples and durable cadence");h.succeed();}finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }
    private ExternalEntityEventGameTests(){}
    private static void delay(JsonObject doc,String trigger,int ticks,boolean cancel){node(doc,trigger).add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":"+ticks+",\"exit\":\""+(cancel?"cancel":"continue")+"\"}}"));}
    @GameTest(template="empty",batch="external_entity_range_combo",timeoutTicks=60)
    public static void range_combination_separates_actor_from_recipient(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"combo","interact",RANGE,"target",PLAYER.toString(),1);output(doc,"combo","world","world",WORLD.toString(),1);node(doc,"combo").add("events",JsonParser.parseString("[\"interact\",\"interact\"]"));node(doc,"combo").addProperty("eventMode","ordered");
        var f=new Fixture(h,doc);
        f.later(h,2,()->BlueprintEntityEvents.interact(f.pig,f.a));
        f.later(h,4,()->{f.b.setPos(f.pig.getX()+12,f.pig.getY(),f.pig.getZ());f.c.setPos(f.pig.getX()+2,f.pig.getY(),f.pig.getZ());BlueprintEntityEvents.interact(f.pig,f.c);check(f.world()==0,"C cannot finish A steps for any recipient");});
        f.later(h,6,()->{BlueprintEntityEvents.interact(f.pig,f.a);check(f.player(f.a)==1&&f.player(f.b)==0&&f.player(f.c)==0&&f.world()==1,"A completes A; new recipient C lacks first step");f.b.setPos(f.pig.getX()+3,f.pig.getY(),f.pig.getZ());});
        f.later(h,8,()->{try{BlueprintEntityEvents.interact(f.pig,f.a);check(f.player(f.a)==1&&f.player(f.b)==1&&f.player(f.c)==1&&f.world()==3,"B retained A step, C completed its separate A step");RealityMod.LOGGER.info("EXTERNAL_ENTITY_RANGE_COMBO_PASS actual participant isolation, recipient isolation, late join and reentry");h.succeed();}finally{f.close();}});
    }
    @GameTest(template="empty",batch="external_entity_spatial",timeoutTicks=75)
    public static void spatial_entity_observes_real_crossing_and_original_departing_player(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"leave","leave_range",RANGE,"target",PLAYER.toString(),1);output(doc,"leave","world","world",WORLD.toString(),1);
        node(doc,"leave").add("mounts",JsonParser.parseString("{\"range\":{\"enabled\":true,\"mode\":\"leave\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":5}},\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"continue\"}}"));
        // Immediate and delayed entries coexist. Two immediate regions converge on one card.
        var immediate=node(doc,"leave").deepCopy();immediate.addProperty("id","immediate");immediate.getAsJsonObject("mounts").remove("timer");immediate.getAsJsonObject("mounts").getAsJsonObject("range").getAsJsonObject("region").addProperty("radius",6);board(doc).getAsJsonArray("nodes").add(immediate);edge(board(doc),"root","immediate");output(doc,"immediate","own","self",OWN.toString(),1);
        var parallel=immediate.deepCopy();parallel.addProperty("id","parallel");parallel.getAsJsonObject("mounts").getAsJsonObject("range").getAsJsonObject("region").addProperty("radius",7);board(doc).getAsJsonArray("nodes").add(parallel);edge(board(doc),"root","parallel");edge(board(doc),"parallel","own");
        var f=new Fixture(h,doc);
        f.later(h,3,()->{check(f.world()==0,"first observation is not crossing");long captures=BlueprintEntityEvents.captures();for(int i=0;i<1000;i++)BlueprintEntityEvents.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(f.pig));check(captures==BlueprintEntityEvents.captures(),"same tick spatial polling doesn't allocate event snapshots");f.b.setPos(f.pig.getX()+12,f.pig.getY(),f.pig.getZ());});
        f.later(h,10,()->{check(f.player(f.a)==0&&f.player(f.b)==1&&f.player(f.c)==0&&f.world()==1&&f.own()==1,"leave delay belongs to departed B; parallel immediate regions execute their shared card once");f.b.setPos(f.pig.getX()+2,f.pig.getY(),f.pig.getZ());});
        f.later(h,13,()->{check(f.player(f.b)==1,"return doesn't emit another leave");f.b.setPos(f.pig.getX()+12,f.pig.getY(),f.pig.getZ());});
        f.later(h,20,()->{try{check(f.player(f.b)==2&&f.world()==2&&f.own()==2,"second real departure executes each shared card once");RealityMod.LOGGER.info("EXTERNAL_ENTITY_SPATIAL_PASS continuous target crossing, original departing recipient, delay, shared parallel output and 1000 idle polls");h.succeed();}finally{f.close();}});
    }
    @GameTest(template="empty",batch="external_entity_sustained",timeoutTicks=110)
    public static void sustained_entity_audience_renews_and_leaves_native_expiry(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"sustain","sustain",RANGE,"target",PLAYER.toString(),1);
        var reward=node(doc,"sustain-out");reward.addProperty("effect","status");reward.addProperty("text","minecraft:strength");reward.addProperty("duration",20);reward.addProperty("enabled",true);
        output(doc,"sustain","own","self",OWN.toString(),10);output(doc,"sustain","world","world",WORLD.toString(),5);
        for(String id:List.of("own","world")){var n=node(doc,id);n.addProperty("effect","buff");n.addProperty("text","entityevent:field");n.addProperty("duration",20);n.addProperty("enabled",true);}
        var b=board(doc);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"condition\",\"type\":\"check\",\"mode\":\"all\",\"priority\":2,\"conditions\":[{\"source\":\"target\",\"ref\":\"entityevent:player\",\"op\":\"<\",\"right\":\"number\",\"value\":20}]}"));
        for(var raw:b.getAsJsonArray("edges"))if(raw.getAsJsonObject().get("from").getAsString().equals("sustain"))raw.getAsJsonObject().addProperty("from","condition");edge(b,"sustain","condition");
        for(var raw:b.getAsJsonArray("edges"))if(raw.getAsJsonObject().get("from").getAsString().equals("condition"))raw.getAsJsonObject().addProperty("port","yes");
        var f=new Fixture(h,doc);var ah=f.mod.getHolderBridge().ofPlayer(f.a);var bh=f.mod.getHolderBridge().ofPlayer(f.b);ah.set(PLAYER,10);bh.set(PLAYER,50);
        try{
            var invalid=doc.deepCopy();node(invalid,"sustain-out").addProperty("text","minecraft:instant_health");node(invalid,"sustain-out").addProperty("duration",1);boolean rejected=false;try{ExternalContentDelivery.give(f.a,invalid,"entity-events");}catch(IllegalArgumentException expected){rejected=true;}check(rejected,"instant healing cannot silently become continuous renewal");
            h.onEachTick(()->{f.a.stepNativeEffects();f.b.stepNativeEffects();});
            f.later(h,4,()->check(f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&!f.b.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&f.own()==10&&f.world()==5,"only selected matching A renews; self/world use temporary, not base writes"));
            f.later(h,26,()->{check(f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&f.own()==10,"renewal outlives original duration without stacking");ah.set(PLAYER,50);});
            f.later(h,28,()->check(f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&f.own()==10,"lost condition does not clear existing state"));
            f.later(h,48,()->{check(!f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&f.own()==0&&f.world()==0,"player/self/world expire naturally");ah.set(PLAYER,10);});
            f.later(h,52,()->{check(f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"regained condition starts renewal again");f.a.setPos(f.pig.position().add(20,0,0));bh.set(PLAYER,10);});
            f.later(h,56,()->{check(f.b.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"B has separate selected state");f.b.setPos(f.pig.position().add(20,0,0));});
            h.runAfterDelay(80,()->{try{check(!f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&!f.b.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&f.own()==0&&f.world()==0,"leaving range stops every renewal without inverse writes");RealityMod.LOGGER.info("EXTERNAL_ENTITY_SUSTAIN_PASS selected audience, state-only player/entity/world, renewal cadence, condition loss, natural expiry and range exit");h.succeed();}finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }
    @GameTest(template="empty",batch="external_entity_delay",timeoutTicks=110)
    public static void delayed_range_keeps_original_people_and_waits_for_exact_unloaded_body(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"use","interact",RANGE,"target",PLAYER.toString(),1);output(doc,"use","actor","actor",PLAYER.toString(),10);output(doc,"use","own","self",OWN.toString(),1);output(doc,"use","world","world",WORLD.toString(),1);delay(doc,"use",6,false);
        var parallel=node(doc,"use").deepCopy();parallel.addProperty("id","parallel");board(doc).getAsJsonArray("nodes").add(parallel);edge(board(doc),"root","parallel");for(String output:List.of("use-out","actor","own","world"))edge(board(doc),"parallel",output);
        var f=new Fixture(h,doc);var bodies=new ArrayList<Pig>();bodies.add(f.pig);Runnable cleanup=()->{bodies.forEach(Entity::discard);f.close();};
        try{
            f.a.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);f.a.interactOn(f.pig,InteractionHand.MAIN_HAND);f.a.interactOn(f.pig,InteractionHand.OFF_HAND);
            check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==4&&f.world()==0,"A retains each parallel branch for its original range recipients without duplicate off-hand waits or immediate output");check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().stream().map(com.reality.common.creator.trigger.CanvasDeferredStore.Task::group).distinct().count()==2,"A's parallel branches share one durable pulse group per original target");
            f.b.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);f.b.interactOn(f.pig,InteractionHand.MAIN_HAND);f.b.interactOn(f.pig,InteractionHand.OFF_HAND);
            check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==8&&f.player(f.a)==0&&f.player(f.b)==0&&f.world()==0,"B participates independently without duplicate off-hand waits or immediate output");check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().stream().map(com.reality.common.creator.trigger.CanvasDeferredStore.Task::group).distinct().count()==4,"A and B each retain a separate durable pulse group per original target");
            var saved=f.pig.saveWithoutId(new net.minecraft.nbt.CompoundTag());f.pig.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);f.a.setPos(f.pig.position().add(20,0,0));f.c.setPos(f.pig.position().add(1,0,0));
            // Native load retains NeoForgeData by reference; independent disk reads have independent tags.
            var impostor=new Pig(EntityType.PIG,f.level);impostor.load(saved.copy());impostor.setUUID(UUID.randomUUID());check(f.level.addFreshEntity(impostor),"same-template replacement body");bodies.add(impostor);
            f.later(h,9,()->{check(f.world()==0&&com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==8,"both participants wait for the unloaded original rather than borrowing another matching body");CreatorWorkbenchService.start(f.level.getServer(),f.workspace);check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==8,"restart preserves both participants' waits");});
            f.later(h,13,()->{var restored=new Pig(EntityType.PIG,f.level);restored.load(saved.copy());check(f.level.addFreshEntity(restored),"original UUID returned");bodies.add(restored);});
            h.runAfterDelay(36,()->{try{
                check(f.player(f.a)==22&&f.player(f.b)==22&&f.player(f.c)==0&&f.world()==4,"independent A/B actors and original A/B recipients survive movement, reload and late C");
                check(f.mod.getHolderBridge().ofEntity(bodies.getLast()).get(OWN)==4&&f.mod.getHolderBridge().ofEntity(impostor).get(OWN)==0,"both participants' self outputs follow the exact original entity");
                check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().isEmpty(),"groups removed exactly once");RealityMod.LOGGER.info("EXTERNAL_ENTITY_DELAY_PASS independent A/B participants, main/off-hand dedup, locked A/B audience, exact UUID, unload retry, replacement isolation, durable pulse reload and shared-output dedup");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_entity_combo_delay",timeoutTicks=100)
    public static void combination_delay_cancels_and_destroyed_self_never_uses_replacement(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"combo","interact","{\"mode\":\"user\"}","target",PLAYER.toString(),1);output(doc,"combo","own","self",OWN.toString(),1);output(doc,"combo","world","world",WORLD.toString(),1);delay(doc,"combo",8,true);
        var trigger=node(doc,"combo");trigger.add("events",JsonParser.parseString("[\"interact\",\"interact\"]"));trigger.addProperty("eventMode","ordered");trigger.getAsJsonObject("mounts").add("range",JsonParser.parseString("{\"enabled\":true,\"mode\":\"inside\",\"region\":{\"subject\":\"actor\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":5}}"));
        var f=new Fixture(h,doc);var replacements=new ArrayList<Pig>();Runnable cleanup=()->{replacements.forEach(Entity::discard);f.close();};
        try{
            f.a.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);f.a.interactOn(f.pig,InteractionHand.MAIN_HAND);
            f.later(h,2,()->f.a.interactOn(f.pig,InteractionHand.MAIN_HAND));
            f.later(h,3,()->{check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==1,"combination completes into one wait");f.a.interactOn(f.pig,InteractionHand.MAIN_HAND);});
            f.later(h,4,()->f.a.setPos(f.pig.position().add(20,0,0)));
            f.later(h,7,()->{check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().isEmpty()&&f.player(f.a)==0,"explicit cancel range ends wait without reward");f.a.setPos(f.pig.position().add(1,0,0));});
            f.later(h,9,()->{f.a.interactOn(f.pig,InteractionHand.MAIN_HAND);check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().isEmpty(),"pending-time click did not accumulate next round");});
            f.later(h,11,()->{f.a.interactOn(f.pig,InteractionHand.MAIN_HAND);var copy=new Pig(EntityType.PIG,f.level);copy.getPersistentData().merge(f.pig.getPersistentData().copy());copy.setPos(f.pig.position());copy.setNoAi(true);copy.setNoGravity(true);f.pig.discard();check(f.level.addFreshEntity(copy),"replacement after confirmed removal");replacements.add(copy);CreatorWorkbenchService.start(f.level.getServer(),f.workspace);});
            h.runAfterDelay(23,()->{try{check(f.player(f.a)==1&&f.world()==1&&f.mod.getHolderBridge().ofEntity(replacements.getFirst()).get(OWN)==0,"confirmed missing self skipped, original player/world continue after reload");check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().isEmpty(),"completed once");RealityMod.LOGGER.info("EXTERNAL_ENTITY_COMBO_DELAY_PASS two-step wait, no accumulation while pending, range cancel, durable destroyed source and no replacement self");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_entity_delay_branches",timeoutTicks=60)
    public static void delayed_shared_card_keeps_branch_cancellation_conditions_and_distinct_due(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"use","interact","{\"mode\":\"user\"}","target",PLAYER.toString(),1);output(doc,"use","world","world",WORLD.toString(),1);delay(doc,"use",8,false);
        for(String id:List.of("cancel","conditioned","late")){var copy=node(doc,"use").deepCopy();copy.addProperty("id",id);board(doc).getAsJsonArray("nodes").add(copy);edge(board(doc),"root",id);}
        var cancel=node(doc,"cancel").getAsJsonObject("mounts");cancel.getAsJsonObject("timer").addProperty("exit","cancel");cancel.add("range",JsonParser.parseString("{\"enabled\":true,\"mode\":\"inside\",\"region\":{\"subject\":\"actor\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":5}}"));
        for(String id:List.of("cancel","late"))for(String out:List.of("use-out","world"))edge(board(doc),id,out);
        node(doc,"late").getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",12);
        board(doc).getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"after\",\"type\":\"check\",\"mode\":\"all\",\"priority\":0,\"conditions\":[{\"source\":\"target\",\"ref\":\"entityevent:player\",\"op\":\"<\",\"right\":\"number\",\"value\":0}]}"));edge(board(doc),"conditioned","after");
        for(String out:List.of("use-out","world")){var edge=new JsonObject();edge.addProperty("from","after");edge.addProperty("to",out);edge.addProperty("port","yes");board(doc).getAsJsonArray("edges").add(edge);}
        var f=new Fixture(h,doc);
        try{
            f.a.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);BlueprintEntityEvents.interact(f.pig,f.a);
            check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==4,"all authored waits survive acceptance, including a later condition and distinct deadline");
            check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().stream().map(com.reality.common.creator.trigger.CanvasDeferredStore.Task::pulse).distinct().count()==1,"native event token becomes one durable pulse");
            f.later(h,2,()->f.a.setPos(f.pig.position().add(20,0,0)));
            f.later(h,5,()->{check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==3&&f.world()==0,"range cancellation removes only its own branch, not shared siblings");CreatorWorkbenchService.start(f.level.getServer(),f.workspace);});
            f.later(h,10,()->{check(f.player(f.a)==1&&f.world()==1&&f.player(f.b)==0,"false post-delay condition does not suppress the surviving sibling or borrow another player");check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==1,"same-deadline group commits together, later deadline remains pending");});
            f.later(h,16,()->{try{check(f.player(f.a)==2&&f.world()==2&&com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().isEmpty(),"different authored deadline remains an independent later output");RealityMod.LOGGER.info("EXTERNAL_ENTITY_DELAY_BRANCHES_PASS shared pulse, branch-local range cancel, post-wait condition, durable reload and distinct due boundaries");h.succeed();}finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }
    @GameTest(template="empty",batch="external_entity_combinations",timeoutTicks=100)
    public static void participant_progress_survives_reload_but_not_copy_and_failed_output(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"combo","interact","{\"mode\":\"user\"}","target",PLAYER.toString(),1);output(doc,"combo","own","self",OWN.toString(),1);
        var trigger=node(doc,"combo");trigger.add("events",JsonParser.parseString("[\"interact\",\"interact\"]"));trigger.addProperty("eventMode","ordered");
        var f=new Fixture(h,doc);var bodies=new ArrayList<Pig>();bodies.add(f.pig);Runnable cleanup=()->{bodies.forEach(Entity::discard);f.close();};
        try{
            f.a.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);f.a.interactOn(f.pig,InteractionHand.MAIN_HAND);f.a.interactOn(f.pig,InteractionHand.OFF_HAND);f.b.interactOn(f.pig,InteractionHand.MAIN_HAND);
            check(f.player(f.a)==0&&f.player(f.b)==0,"A/B cannot combine first steps; offhand is not step two");var before=f.pig.getPersistentData().copy();for(int i=0;i<10_000;i++)BlueprintEntityRuntime.view(f.pig,f.a);check(before.equals(f.pig.getPersistentData()),"pure views do not advance combination");
            var saved=f.pig.saveWithoutId(new net.minecraft.nbt.CompoundTag());f.pig.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            var restored=new Pig(EntityType.PIG,f.level);restored.load(saved.copy());check(f.level.addFreshEntity(restored),"same UUID native reload");bodies.add(restored);
            var copied=new Pig(EntityType.PIG,f.level);copied.load(saved.copy());copied.setUUID(UUID.randomUUID());copied.moveTo(restored.position().add(1,0,0));check(f.level.addFreshEntity(copied),"copied body added with new UUID");bodies.add(copied);
            f.mod.getHolderBridge().ofPlayer(f.a).removeExplicit(PLAYER);f.a.interactOn(restored,InteractionHand.MAIN_HAND);check(f.mod.getHolderBridge().ofEntity(restored).get(OWN)==0,"failed completion cannot write entity self");
            f.mod.getHolderBridge().ofPlayer(f.a).set(PLAYER,0);
            f.later(h,2,()->{try{f.a.interactOn(restored,InteractionHand.MAIN_HAND);check(f.player(f.a)==1,"failed completion kept accepted first step across reload");f.b.interactOn(restored,InteractionHand.MAIN_HAND);check(f.player(f.b)==1,"B retained independent first step");f.a.interactOn(copied,InteractionHand.MAIN_HAND);check(f.player(f.a)==1,"copied entity starts a new group");}catch(Throwable error){cleanup.run();throw error;}});
            f.later(h,4,()->{try{f.a.interactOn(copied,InteractionHand.MAIN_HAND);check(f.player(f.a)==2,"copied entity completes its own new group");trigger.add("events",JsonParser.parseString("[\"interact\",\"interact\",\"interact\"]"));ExternalContentDelivery.give(f.a,doc,"entity-events");f.a.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);f.a.interactOn(restored,InteractionHand.MAIN_HAND);check(f.player(f.a)==2,"changed configuration starts fresh");}catch(Exception error){cleanup.run();throw error;}});
            h.runAfterDelay(6,()->{try{f.a.interactOn(restored,InteractionHand.MAIN_HAND);check(f.player(f.a)==2,"new three-step definition needs all three");}catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(8,()->{try{f.a.interactOn(restored,InteractionHand.MAIN_HAND);check(f.player(f.a)==3,"third new step completes once");RealityMod.LOGGER.info("EXTERNAL_ENTITY_COMBINATIONS_PASS actual per-player interaction, offhand dedup, pure reads, native NBT reload, copied-body isolation, failed output retry and edited generation");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_entity_unordered",timeoutTicks=80)
    public static void unordered_native_hurt_and_interaction_never_mix_players(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"combo","interact","{\"mode\":\"user\"}","target",PLAYER.toString(),1);var trigger=node(doc,"combo");trigger.add("events",JsonParser.parseString("[\"interact\",\"hurt\"]"));trigger.addProperty("eventMode","all");
        var f=new Fixture(h,doc);
        try{
            f.a.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);f.a.interactOn(f.pig,InteractionHand.MAIN_HAND);
            check(f.pig.hurt(f.level.damageSources().playerAttack(f.b),1),"actual B damage");check(f.player(f.a)==0&&f.player(f.b)==0,"A interaction and B damage cannot form one group");
            f.b.interactOn(f.pig,InteractionHand.MAIN_HAND);check(f.player(f.b)==1,"B hurt then interaction finishes unordered group");
            f.pig.invulnerableTime=0;check(f.pig.hurt(f.level.damageSources().playerAttack(f.a),1),"actual A damage");check(f.player(f.a)==1&&f.player(f.b)==1,"A interaction then hurt independently finishes reverse order");
            RealityMod.LOGGER.info("EXTERNAL_ENTITY_UNORDERED_PASS real damage and interactions, both event orders and per-player isolation");h.succeed();
        }finally{f.close();}
    }
    @GameTest(template="empty",batch="external_entity_click_paths",timeoutTicks=80)
    public static void precise_and_hand_fallback_packets_settle_one_click(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"use","interact","{\"mode\":\"user\"}","target",PLAYER.toString(),1);
        var f=new Fixture(h,doc);boolean[] consume={false},veto={true};int[] calls={0};
        var precise=new Pig(EntityType.PIG,f.level){@Override public net.minecraft.world.InteractionResult interactAt(net.minecraft.world.entity.player.Player p,net.minecraft.world.phys.Vec3 hit,InteractionHand hand){calls[0]++;return consume[0]?net.minecraft.world.InteractionResult.SUCCESS:net.minecraft.world.InteractionResult.PASS;}};
        precise.getPersistentData().merge(f.pig.getPersistentData().copy());precise.moveTo(f.pig.position());precise.setNoAi(true);precise.setNoGravity(true);f.pig.discard();check(f.level.addFreshEntity(precise),"precise test entity added");
        var connection=new net.minecraft.server.network.ServerGamePacketListenerImpl(f.level.getServer(),f.a.connection.getConnection(),f.a,net.minecraft.server.network.CommonListenerCookie.createInitial(f.a.getGameProfile(),false)){
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet){}
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet,net.minecraft.network.PacketSendListener listener){}
        };
        java.util.function.Consumer<net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteractSpecific> protect=e->{if(e.getTarget()==precise&&veto[0])e.setCanceled(true);};
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,protect);
        Runnable cleanup=()->{NeoForge.EVENT_BUS.unregister(protect);precise.discard();f.close();};
        Runnable packet=()->connection.handleInteract(net.minecraft.network.protocol.game.ServerboundInteractPacket.createInteractionPacket(precise,false,InteractionHand.MAIN_HAND,net.minecraft.world.phys.Vec3.ZERO));
        try{
            f.a.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);packet.run();check(calls[0]==0&&f.player(f.a)==0,"final specific cancellation blocks native method and effects");
            veto[0]=false;packet.run();check(calls[0]==1&&f.player(f.a)==0,"precise PASS does not preempt generic fallback veto");
            consume[0]=true;packet.run();check(calls[0]==2&&f.player(f.a)==1,"accepted native precise-only interaction runs once");
            f.a.interactOn(precise,InteractionHand.MAIN_HAND);f.a.interactOn(precise,InteractionHand.OFF_HAND);packet.run();check(f.player(f.a)==1,"precise/generic/main/offhand fallback cannot multiply one click");
            f.b.interactOn(precise,InteractionHand.MAIN_HAND);check(f.player(f.b)==1,"B has an independent click budget");
            h.runAfterDelay(2,()->{try{packet.run();check(f.player(f.a)==2,"next tick click can execute again");RealityMod.LOGGER.info("EXTERNAL_ENTITY_CLICK_PATHS_PASS native packet dispatch, final precise cancellation, PASS fallback, both hands, per-player dedup and next click");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_entity_changes",timeoutTicks=100)
    public static void committed_changes_share_causal_queue_and_skip_unbound_recipient(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"changed","change",RANGE,"target",PLAYER.toString(),1);var trigger=node(doc,"changed");trigger.addProperty("watchMode","selected");trigger.add("watches",JsonParser.parseString("[{\"source\":\"world\",\"ref\":\"entityevent:world\"},{\"source\":\"self\",\"ref\":\"entityevent:own\"}]"));output(doc,"changed","own","self",OWN.toString(),1);output(doc,"changed","world","world",WORLD.toString(),1);
        var parallel=trigger.deepCopy();parallel.addProperty("id","parallel");board(doc).getAsJsonArray("nodes").add(parallel);edge(board(doc),"root","parallel");for(var out:List.of("changed-out","own","world"))edge(board(doc),"parallel",out);
        var f=new Fixture(h,doc);
        try{
            BlueprintEntityEvents.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(f.pig));
            var world=f.mod.getHolderBridge().ofLevel(f.level);var own=f.mod.getHolderBridge().ofEntity(f.pig);long captured=BlueprintEntityEvents.captures();
            for(int i=0;i<10_000;i++)BlueprintEntityEvents.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(f.pig));check(captured==BlueprintEntityEvents.captures(),"changes do not poll the graph while idle");
            world.add(WORLD,1);
            f.later(h,6,()->{
                check(f.player(f.a)==1&&f.player(f.b)==1&&f.player(f.c)==0&&f.own()==2&&f.world()==3,"self/world feedback shares one causal chain per real target");
                world.set(WORLD,3);try(var ignored=com.reality.core.holder.VariableChangeJournal.batch()){own.set(OWN,90);own.set(OWN,2);}
            });
            f.later(h,10,()->{check(f.own()==2&&f.world()==3&&f.player(f.a)==1,"same value and rollback do not create roots");f.mod.getHolderBridge().ofPlayer(f.a).removeExplicit(PLAYER);world.add(WORLD,1);});
            h.runAfterDelay(16,()->{try{
                check(!f.mod.getHolderBridge().ofPlayer(f.a).has(PLAYER)&&f.player(f.b)==2&&f.own()==3&&f.world()==5,"A missing binding does not abort B or partially mutate A's self/world outputs");
                f.pig.discard();check(!BlueprintEntityChanges.active(),"unload removes reverse subscriptions");RealityMod.LOGGER.info("EXTERNAL_ENTITY_CHANGES_PASS explicit subscriptions, per-target causal limit, same-value/rollback silence, independent missing-binding failure and unload");h.succeed();
            }finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }

    @GameTest(template="empty",batch="external_entity_change_expiry",timeoutTicks=100)
    public static void selected_player_and_expiry_share_global_causal_chain(GameTestHelper h)throws Exception{
        var doc=document();event(doc,"changed","change",RANGE,"world",WORLD.toString(),1);var trigger=node(doc,"changed");trigger.addProperty("watchMode","selected");trigger.add("watches",JsonParser.parseString("[{\"source\":\"target\",\"ref\":\"entityevent:player\"},{\"source\":\"self\",\"ref\":\"entityevent:own\"}]"));
        var f=new Fixture(h,doc);
        try{
            var global=ExternalChangeGameTests.document("entity-global","world",WORLD.toString(),PLAYER.toString(),1);
            global.getAsJsonObject("privateContent").getAsJsonObject("studio").add("variables",doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").deepCopy());
            String id=ExternalRuleService.publish(f.a,global,"entity-global").get("id").getAsString();ExternalRuleService.setEnabled("external:"+id,true);
            BlueprintEntityEvents.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(f.pig));var own=f.mod.getHolderBridge().ofEntity(f.pig);
            f.mod.getHolderBridge().ofPlayer(f.a).add(PLAYER,1);
            f.later(h,5,()->{
                check(f.world()==2&&f.player(f.a)==2&&f.player(f.b)==1&&f.player(f.c)==1,"selected A change starts once; global fan-out reaches B once and cannot loop entity/global forever");
                ExternalRuleService.setEnabled("external:"+id,false);f.mod.getHolderBridge().ofPlayer(f.c).add(PLAYER,1);
            });
            f.later(h,9,()->{check(f.world()==2,"outside C does not run entity range output");own.modifiers(List.of(new com.reality.core.holder.TemporaryModifier("entityevent:temp",OWN.toString(),10,own.gameTime()+10)));});
            f.later(h,13,()->{check(f.world()==4&&own.get(OWN)==10,"entity modifier addition fans out to A/B once");own.modifiers(List.of(new com.reality.core.holder.TemporaryModifier("entityevent:temp",OWN.toString(),10,own.gameTime()+10)));});
            f.later(h,17,()->check(f.world()==4,"refreshing same effective modifier emits no change"));
            f.later(h,28,()->{try{check(f.world()==6&&own.get(OWN)==0,"native entity lifecycle expiry emits exactly one change for each selected player");RealityMod.LOGGER.info("EXTERNAL_ENTITY_CHANGE_EXPIRY_PASS selected-player scope, cross-system causal chain, out-of-range exclusion, native modifier expiry and refresh silence");h.succeed();}finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }
}
