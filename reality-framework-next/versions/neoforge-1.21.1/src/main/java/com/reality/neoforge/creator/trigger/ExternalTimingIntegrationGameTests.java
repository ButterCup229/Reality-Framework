package com.reality.neoforge.creator.trigger;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.content.ExternalEntityEventGameTests;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.player.ExternalPlayerViewGameTests;
import com.reality.neoforge.creator.player.PlayerViewTracker;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** A dedicated namespace keeps this batch independent of the old container/full regression. */
@GameTestHolder("reality_timing_qa") @PrefixGameTestTemplate(false)
public final class ExternalTimingIntegrationGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    static JsonObject blockDocument(){return JsonParser.parseString("""
      {"privateContent":{"studio":{"variables":[{"id":"timingqa:world","domain":"world","initial":0}],"canvas":{"boards":[{"id":"timing-block","name":"储量测试","nodes":[
      {"id":"root","type":"object","kind":"block","props":{"appearance":"minecraft:stone"}},
      {"id":"use","type":"trigger","event":"interact","players":{"mode":"range","region":{"subject":"target","shape":"sphere","origin":"self","dimension":"*","radius":5}},"mounts":{"budget":{"enabled":true,"id":"timingqa:charge","name":"储量","value":{"mode":"pause_ready","scope":"shared","unit":"tick","interval":10,"increment":1,"threshold":1,"capacity":2,"cost":0.5,"initial":1}}}},
      {"id":"out","type":"effect","effect":"add","target":"world","ref":"timingqa:world","value":1}],
      "edges":[{"from":"root","to":"use","port":"next"},{"from":"use","to":"out","port":"next"}]}]}}}}
      """).getAsJsonObject();}
    static JsonObject itemDocument(){return JsonParser.parseString("""
      {"privateContent":{"studio":{"variables":[{"id":"timingqa:enabled","domain":"item","initial":1},{"id":"timingqa:own","domain":"item","initial":0},{"id":"timingqa:ambient","domain":"world","initial":0}],"canvas":{"boards":[
      {"id":"timing-item","ownerId":"timing-owner","name":"持续测试","values":{"timingqa:enabled":1,"timingqa:own":0},"nodes":[
      {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},
      {"id":"check","type":"check","mode":"all","priority":1,"conditions":[{"source":"self","ref":"timingqa:enabled","op":">","right":"number","value":0}]},
      {"id":"sustain","type":"trigger","event":"sustain"},{"id":"out","type":"effect","effect":"status","target":"actor","text":"minecraft:strength","value":2,"duration":12,"enabled":true}],
      "edges":[{"from":"root","to":"check","port":"next"},{"from":"check","to":"sustain","port":"yes"},{"from":"sustain","to":"out","port":"next"}]},
      {"id":"timing-ground","ownerId":"timing-owner","form":"ground","name":"地面持续测试","nodes":[
      {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:diamond"}},
      {"id":"sustain","type":"trigger","event":"sustain"},{"id":"own","type":"effect","effect":"buff","target":"self","ref":"timingqa:own","text":"timingqa:ground","value":2,"duration":12,"enabled":true},
      {"id":"world","type":"effect","effect":"buff","target":"world","ref":"timingqa:ambient","text":"timingqa:ground","value":3,"duration":12,"enabled":true}],
      "edges":[{"from":"root","to":"sustain","port":"next"},{"from":"sustain","to":"own","port":"next"},{"from":"sustain","to":"world","port":"next"}]}]}}}}
      """).getAsJsonObject();}
    @GameTest(template="empty",batch="timing_integration",timeoutTicks=150)
    public static void actual_sources_credit_cohort_and_held_ground_sustain(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var paths=mod.getPathProvider().resolveWorldPaths(server);var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;
        var online=ExternalEditorGameTests.onlineForTest(server,a,b);var data=paths.dataDir();CreatorWorkbenchService.start(server,data.resolve("timing-integration-"+UUID.randomUUID()));
        for(var player:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
        var pos=h.absolutePos(new BlockPos(2,2,2));var ground=new ItemEntity[1];var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;if(ground[0]!=null)ground[0].discard();level.removeBlock(pos,false);online.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            ExternalContentDelivery.give(a,blockDocument(),"timing-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+3,pos.getY(),pos.getZ());
            var hit=new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false);check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,hit)).consumesAction(),"placed budget source");
            var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"physical block exists");var world=mod.getHolderBridge().ofLevel(level);var total=VariableId.parse("timingqa:world");world.set(total,0);
            check(BlueprintBlockRuntime.interact(block,a),"real A accepted");check(world.get(total)==2,"one input reaches both range recipients");
            var self=new StudioDataInput.Subject(VariableDomain.BLOCK,null);check(BlueprintBlockRuntime.timerValue(block,self,VariableId.parse("timingqa:charge"),null,null).orElseThrow()==.5,"audience spends only once, not once per player");
            check(!BlueprintBlockRuntime.interact(block,b),"B's insufficient click is not accepted");check(world.get(total)==2,"insufficient credit does not execute");
            check(!block.getUpdateTag(level.registryAccess()).contains("timeBudgets"),"private balance and pending players are absent from chunk packet");
            var saved=block.saveWithFullMetadata(level.registryAccess());check(saved.getCompound("timeBudgets").getCompound("rows").size()==1,"clock and pending cohort persist on physical source");
            BlueprintBlockRuntime.remove(block);BlueprintBlockRuntime.observe(block); // restores the same saved activation, not a fresh bonus
            h.runAfterDelay(12,()->{check(world.get(total)==2,"refill and reload never replay an insufficient click");check(BlueprintBlockRuntime.interact(block,b),"fresh funded B input accepted");check(world.get(total)==4,"fresh input executes once for both recipients");});
            h.runAfterDelay(15,()->{
                try{ExternalContentDelivery.give(a,itemDocument(),"timing-item");world.set(VariableId.parse("timingqa:ambient"),0);}
                catch(Exception e){throw new GameTestAssertException(e.toString());}
            });
            h.onEachTick(()->{if(done[0])return;for(var p:List.of(a,b)){p.stepNativeEffects();for(var stack:p.getInventory().items)if(!stack.isEmpty())BlueprintFunctionRuntime.tick(level,p,stack);}});
            h.runAfterDelay(20,()->check(a.hasEffect(MobEffects.DAMAGE_BOOST)&&!b.hasEffect(MobEffects.DAMAGE_BOOST),"only current holder gets native status"));
            h.runAfterDelay(32,()->{check(a.hasEffect(MobEffects.DAMAGE_BOOST),"actual renewal lasts beyond original duration");mod.getHolderBridge().ofItemStack(a.getMainHandItem()).set(VariableId.parse("timingqa:enabled"),0);});
            h.runAfterDelay(33,()->check(a.hasEffect(MobEffects.DAMAGE_BOOST),"false condition does not prematurely clear remaining effect"));
            h.runAfterDelay(47,()->{check(!a.hasEffect(MobEffects.DAMAGE_BOOST),"false condition allows natural expiry");var stack=a.getMainHandItem();mod.getHolderBridge().ofItemStack(stack).set(VariableId.parse("timingqa:enabled"),1);a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);b.setItemInHand(InteractionHand.MAIN_HAND,stack);});
            h.runAfterDelay(50,()->{check(!a.hasEffect(MobEffects.DAMAGE_BOOST)&&b.hasEffect(MobEffects.DAMAGE_BOOST),"transfer renews for B, not historical A");var stack=b.getMainHandItem();b.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ground[0]=new ItemEntity(level,pos.getX(),pos.getY()+1,pos.getZ(),stack);ground[0].setNoGravity(true);ground[0].setPickUpDelay(32767);check(level.addFreshEntity(ground[0]),"real ground carrier created");});
            h.runAfterDelay(67,()->{check(!b.hasEffect(MobEffects.DAMAGE_BOOST),"ground never renews old holder");check(mod.getHolderBridge().ofItemStack(ground[0].getItem()).get(VariableId.parse("timingqa:own"))==2&&world.get(VariableId.parse("timingqa:ambient"))==3,"ground independently renews its own and world temporary states");var stack=ground[0].getItem();ground[0].discard();b.setItemInHand(InteractionHand.MAIN_HAND,stack);});
            h.runAfterDelay(83,()->{try{check(b.hasEffect(MobEffects.DAMAGE_BOOST),"return to held form resumes B's rule");check(mod.getHolderBridge().ofItemStack(b.getMainHandItem()).get(VariableId.parse("timingqa:own"))==0&&world.get(VariableId.parse("timingqa:ambient"))==0,"ground-specific status stops renewing and expires after pickup");RealityMod.LOGGER.info("TIMING_NATIVE_INTEGRATION_PASS budget cohort, private save/reload, held renewal, natural expiry, transfer, ground own/world and return");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="timing_entity_budget",timeoutTicks=50)
    public static void entity_personal_decimal_clocks_and_actions_stay_separate(GameTestHelper h)throws Exception{
        var level=h.getLevel();var mod=RealityMod.getInstance();var server=level.getServer();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var offline=ExternalEditorGameTests.onlineForTest(server,a,b);
        var pig=new net.minecraft.world.entity.animal.Pig(net.minecraft.world.entity.EntityType.PIG,level);var finished=new boolean[1];
        Runnable close=()->{if(finished[0])return;finished[0]=true;pig.discard();offline.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,data.resolve("timing-entity-"+UUID.randomUUID()));
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=ExternalEntityEventGameTests.document();
            ExternalEntityEventGameTests.event(doc,"use","interact","{\"mode\":\"user\"}","target","entityevent:player",1);
            ExternalEntityEventGameTests.output(doc,"use","world","world","entityevent:world",1);
            var trigger=ExternalEntityEventGameTests.node(doc,"use");trigger.add("events",JsonParser.parseString("[\"interact\",\"hurt\"]"));trigger.addProperty("eventMode","all");
            trigger.add("mounts",JsonParser.parseString("""
                {"budget":{"enabled":true,"id":"timingqa:personal","name":"个人小数储量","value":{"mode":"fixed","scope":"player","unit":"tick","interval":5,"increment":0.25,"threshold":0.5,"capacity":1,"cost":0.25,"initial":0}}}
                """));
            ExternalContentDelivery.give(a,doc,"entity-events");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            pig.getPersistentData().putUUID(com.reality.neoforge.entity.BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(doc,"entity-events").entity().id());pig.moveTo(h.absolutePos(new BlockPos(1,2,1)).getCenter());pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"entity source loaded");
            a.setPos(pig.getX()+1,pig.getY(),pig.getZ());b.setPos(pig.getX()+2,pig.getY(),pig.getZ());
            var playerValue=VariableId.parse("entityevent:player");var worldValue=VariableId.parse("entityevent:world");var world=mod.getHolderBridge().ofLevel(level);world.set(worldValue,0);
            for(var p:List.of(a,b))mod.getHolderBridge().ofPlayer(p).set(playerValue,0);
            a.interactOn(pig,InteractionHand.MAIN_HAND);check(pig.hurt(level.damageSources().playerAttack(b),1),"real B damage");check(world.get(worldValue)==0,"A click and B damage cannot combine");
            h.runAfterDelay(2,()->{pig.invulnerableTime=0;check(pig.hurt(level.damageSources().playerAttack(a),1),"real A damage before credit");check(world.get(worldValue)==0,"insufficient inputs do not create waiting actions");});
            h.runAfterDelay(3,()->b.interactOn(pig,InteractionHand.MAIN_HAND));
            h.runAfterDelay(4,()->com.reality.neoforge.entity.BlueprintEntityEvents.clear());
            h.runAfterDelay(12,()->{try{
                check(world.get(worldValue)==0,"entity reload and refill never replay early actions");
                a.interactOn(pig,InteractionHand.MAIN_HAND);pig.invulnerableTime=0;check(pig.hurt(level.damageSources().playerAttack(b),1),"fresh funded B damage");check(world.get(worldValue)==0,"fresh A/B steps remain separate");
                pig.invulnerableTime=0;check(pig.hurt(level.damageSources().playerAttack(a),1),"fresh funded A completion");b.interactOn(pig,InteractionHand.MAIN_HAND);
                check(mod.getHolderBridge().ofPlayer(a).get(playerValue)==1&&mod.getHolderBridge().ofPlayer(b).get(playerValue)==1&&world.get(worldValue)==2,"restored independent actions complete for A and B, not twice for either");
                var subject=new StudioDataInput.Subject(VariableDomain.PLAYER,null);var id=VariableId.parse("timingqa:personal");
                for(var p:List.of(a,b))check(com.reality.neoforge.entity.BlueprintEntityEvents.timerValue(pig,subject,id,p,p).orElseThrow()==.25,"same physical entity has separate remaining balances");
                var before=pig.getPersistentData().copy();for(int i=0;i<200;i++)com.reality.neoforge.entity.BlueprintEntityRuntime.view(pig,a);check(before.equals(pig.getPersistentData()),"view reads do not save balances or repeat actions");
                RealityMod.LOGGER.info("TIMING_ENTITY_NATIVE_PASS personal fractions, actual interact/damage, participant isolation, reload and pure view");h.succeed();
            }finally{close.run();}});
        }catch(Throwable error){close.run();throw error;}
    }
    @GameTest(template="empty",batch="timing_player_view",timeoutTicks=30)
    public static void player_display_windows_expire_without_rewalking_every_tick(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();long day=level.getDayTime();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var offline=ExternalEditorGameTests.onlineForTest(server,a,b);
        try{
            CreatorWorkbenchService.start(server,data.resolve("timing-view-"+UUID.randomUUID()));for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=ExternalPlayerViewGameTests.document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"clock\",\"type\":\"trigger\",\"event\":\"sustain\",\"mounts\":{\"window\":{\"enabled\":true,\"startTick\":23000,\"endTick\":1000}}}"));
            board.getAsJsonArray("edges").get(0).getAsJsonObject().addProperty("from","clock");board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"clock\",\"port\":\"next\"}"));
            ExternalRuleService.publish(a,doc,"player-view-qa");mod.getHolderBridge().ofPlayer(a).set(VariableId.parse("playerviewqa:sight"),1);mod.getHolderBridge().ofPlayer(b).set(VariableId.parse("playerviewqa:san"),20);
            level.setDayTime(23000);check(PlayerViewTracker.project(a,b).size()==2,"open window publishes only authored glow/value");long checks=PlayerViewTracker.evaluations();
            level.setDayTime(23999);check(PlayerViewTracker.project(a,b).size()==2&&PlayerViewTracker.evaluations()==checks,"clock movement inside same window reuses view");
            level.setDayTime(1001);check(PlayerViewTracker.project(a,b).isEmpty()&&PlayerViewTracker.evaluations()==checks+1,"window close invalidates memo without value change");
            level.setDayTime(6000);check(PlayerViewTracker.project(a,b).isEmpty()&&PlayerViewTracker.evaluations()==checks+1,"closed window remains cached");
            level.setDayTime(24000);check(PlayerViewTracker.project(a,b).size()==2&&PlayerViewTracker.evaluations()==checks+2,"midnight reopens at unchanged input");
            check(PlayerViewTracker.project(b,a).isEmpty(),"window does not grant observer permission");
            RealityMod.LOGGER.info("PLAYER_VIEW_WINDOW_NATIVE_PASS publication, daily gate, midnight, memo reuse and observer privacy");h.succeed();
        }finally{level.setDayTime(day);offline.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);}
    }
    private ExternalTimingIntegrationGameTests(){}
}
